/**
 * 前端端到端测试（真实浏览器 + 真实后端 + 真实数据库）。
 *
 * 存在的理由：界面缺陷（表格被裁、抽屉不开、宽度偏好丢失、375px 溢出）只在真实排版下才出现，
 * 单元测试与类型检查都发现不了；这套用例断言的是用户能看到的结果，不是源码文本。
 *
 * 前置：后端（Spring Boot）与前端（Next.js）都已启动，数据库已写入演示数据。
 * 运行：
 *   BACKEND_URL=http://127.0.0.1:8088 WEB_URL=http://127.0.0.1:13000 npm run e2e
 * Chromium 用 puppeteer-core 启动，可用 CHROME_PATH 指定可执行文件。
 */
import test, { after, before } from "node:test";
import assert from "node:assert/strict";
import puppeteer from "puppeteer-core";
import { existsSync } from "node:fs";

const WEB = process.env.WEB_URL ?? "http://127.0.0.1:13000";
const ADMIN = { username: "admin", password: process.env.SEED_ADMIN_PASSWORD ?? "Admin@123456" };
const BUYER = { username: "zhangsan", password: process.env.SEED_USER_PASSWORD ?? "User@123456" };

const CHROME_CANDIDATES = [
  process.env.CHROME_PATH,
  `${process.env.HOME}/.omp/puppeteer/chrome/mac_arm-150.0.7871.24/chrome-mac-arm64/Google Chrome for Testing.app/Contents/MacOS/Google Chrome for Testing`,
  "/usr/bin/chromium",
  "/usr/bin/google-chrome",
].filter(Boolean);

function chromePath() {
  const hit = CHROME_CANDIDATES.find((p) => existsSync(p));
  if (!hit) throw new Error(`找不到 Chromium，请用 CHROME_PATH 指定。已尝试：\n${CHROME_CANDIDATES.join("\n")}`);
  return hit;
}

let browser;

before(async () => {
  browser = await puppeteer.launch({ executablePath: chromePath(), headless: true, args: ["--no-sandbox"] });
});

after(async () => {
  // 先关上下文再关浏览器：用例中途失败时 page.close() 不会执行，靠这里兜底回收。
  await Promise.all(contexts.map((c) => c.close().catch(() => {})));
  await browser?.close();
});

/** 本用例创建的浏览器上下文，after() 里统一关闭；异常路径也能回收，避免上下文泄漏把浏览器拖慢。 */
const contexts = [];

async function newPage(width = 1440, height = 900) {
  // 每个用例一个独立上下文：否则前一个用例登录留下的 Cookie 会让后续用例的会话状态互相影响。
  const context = await browser.createBrowserContext();
  contexts.push(context);
  const page = await context.newPage();
  await page.setViewport({ width, height });
  return page;
}

/**
 * 登录。两点必须写清楚，否则会踩坑：
 * 1) 水合判据用“行为”：React 接管前点提交会退化成原生表单 GET（地址变成 /login?username=...）。
 *    已登录会话里顶栏没有“登录”链接，不能拿它当信号。
 * 2) 后端按**用户名**做登录节流（连续失败达上限即锁定），所以这里绝不能盲目重试：
 *    每次错误尝试都会累加计数，重试几次就把 admin 锁死，后续用例全部失败（实际踩到过）。
 *    因此只在“确属水合问题”（地址变成 /login?username=…）时重试，其它失败立刻抛出真实原因。
 */
async function login(page, who) {
  await page.goto(`${WEB}/login`, { waitUntil: "load", timeout: 45000 });
  await page.waitForSelector("input[name=username]", { timeout: 20000 });
  for (let attempt = 0; attempt < 3; attempt++) {
    // 用键盘清空而不是直接改 value：直接赋值不触发 React 的 onChange，会把上一次的输入叠加进去。
    await page.click("input[name=username]", { clickCount: 3 });
    await page.keyboard.press("Backspace");
    await page.click("input[name=password]", { clickCount: 3 });
    await page.keyboard.press("Backspace");
    await page.type("input[name=username]", who.username);
    await page.type("input[name=password]", who.password);
    await page.click("button[type=submit]");
    await new Promise((r) => setTimeout(r, 800));

    // 水合未完成：浏览器执行了原生 GET。只在这种情况下重试，不会触发后端失败计数。
    if (page.url().includes("username=")) {
      await page.goto(`${WEB}/login`, { waitUntil: "load", timeout: 45000 });
      await page.waitForSelector("input[name=username]", { timeout: 20000 });
      continue;
    }

    const me = await page.evaluate(async () => {
      const r = await fetch("/api/auth/me", { credentials: "same-origin" });
      return r.ok ? await r.json() : null;
    });
    if (me && me.username === who.username) {
      await page.waitForFunction(() => !location.pathname.endsWith("/login"), { timeout: 20000 }).catch(() => {});
      return;
    }
    const alert = await page.evaluate(() => document.querySelector("[role=alert]")?.textContent?.trim() ?? "");
    throw new Error(`登录失败（${who.username}）：${alert || "无错误提示"}。若提示“次数过多”，说明账号被节流锁定，等锁定期过后再跑。`);
  }
  throw new Error(`登录失败（${who.username}）：多次遇到水合未完成，页面始终未接管表单。`);
}

async function openAdmin(page, path) {
  await page.goto(`${WEB}${path}`, { waitUntil: "load", timeout: 45000 });
  await page.waitForSelector("main", { visible: true, timeout: 15000 });
  // 数据是异步取的，等首屏骨架屏消失；同时等 URL 已经是目标页，
  // 否则 RSC 导航中的上下文会被销毁（Execution context was destroyed）。
  await page.waitForFunction(() => !document.querySelector(".animate-pulse"), { timeout: 15000 });
  await page.waitForFunction((p) => location.pathname === p, { timeout: 15000 }, path);
}

const scrollWidth = (page) => page.evaluate(() => ({
  doc: document.documentElement.scrollWidth,
  vw: window.innerWidth,
}));

test("375px：全站无横向溢出", async () => {
  const page = await newPage(375, 812);
  await login(page, ADMIN);
  const paths = [
    "/", "/my/orders", "/my/items", "/my/favorites", "/sell", "/admin",
    "/admin/users", "/admin/audit", "/admin/ledger", "/admin/categories",
    "/admin/items", "/admin/meetups", "/admin/announcements", "/admin/integration",
  ];
  for (const p of paths) {
    // 用 load 而不是 domcontentloaded：后者在资源还在拉取时就返回，紧接着的 waitForSelector 会与
    // 还在进行的导航竞争，偶发 30s 超时（服务端本身 ≤650ms，实测过）。
    await page.goto(`${WEB}${p}`, { waitUntil: "load", timeout: 45000 });
    await page.waitForSelector("main", { timeout: 15000 });
    // 等数据驱动的列表渲染完（骨架屏消失），否则量到的是骨架屏的宽度
    await page.waitForFunction(() => !document.querySelector(".animate-pulse"), { timeout: 15000 }).catch(() => {});
    const { doc, vw } = await scrollWidth(page);
    assert.equal(doc, vw, `${p} 在 375px 下横向溢出：scrollWidth=${doc} viewport=${vw}`);
  }
  await page.close();
});

test("375px：管理端表格折成卡片，不再裁切", async () => {
  const page = await newPage(375, 812);
  await login(page, ADMIN);
  await openAdmin(page, "/admin/users");
  const t = await page.evaluate(() => {
    const table = document.querySelector("table[data-stack]");
    const wrap = table.parentElement;
    return {
      stacked: getComputedStyle(table).display === "block",
      headerHidden: getComputedStyle(table.querySelector("thead")).display === "none",
      clipped: table.getBoundingClientRect().width > wrap.clientWidth + 1,
      labels: [...table.querySelectorAll("tbody tr:first-child td")]
        .map((td) => getComputedStyle(td, "::before").content)
        .filter((c) => c && c !== "none").length,
    };
  });
  assert.ok(t.stacked, "表格应折成卡片（display:block）");
  assert.ok(t.headerHidden, "折成卡片后表头应隐藏");
  assert.ok(!t.clipped, "表格不应超出容器");
  assert.ok(t.labels >= 5, `表头标题应来自 data-label，实际 ${t.labels} 个`);
  await page.close();
});

test("375px：管理端抽屉可开、可导航、导航后自动收起", async () => {
  const page = await newPage(375, 812);
  await login(page, ADMIN);
  await openAdmin(page, "/admin");
  assert.equal(await page.$eval("aside", (a) => getComputedStyle(a).display), "none", "窄屏不应显示固定侧栏");

  await page.click('button[aria-label="打开导航"]');
  await page.waitForSelector("div.fixed aside", { visible: true });
  const items = await page.$$eval("div.fixed aside a", (as) => as.map((a) => a.textContent.trim()));
  assert.ok(items.includes("担保账本"), `抽屉里应列出导航项，实际：${items.join("/")}`);

  await Promise.all([
    page.waitForNavigation({ waitUntil: "networkidle2" }),
    page.click('div.fixed aside a[href="/admin/ledger"]'),
  ]);
  await page.waitForSelector("h1");
  assert.match(page.url(), /\/admin\/ledger$/);
  assert.equal(await page.$("div.fixed.inset-0"), null, "导航后抽屉应收起");
  assert.equal(await page.$eval("h1", (h) => h.textContent.trim()), "担保账本");
  await page.close();
});

test("768–1023px 平板：侧栏收成抽屉，内容区不被挤压", async () => {
  const page = await newPage(900, 1000);
  await login(page, ADMIN);
  await openAdmin(page, "/admin/users");
  const m = await page.evaluate(() => {
    const table = document.querySelector("table");
    return {
      asideShown: getComputedStyle(document.querySelector("aside")).display !== "none",
      topbar: !!document.querySelector('button[aria-label="打开导航"]'),
      clipped: table.getBoundingClientRect().width > table.parentElement.clientWidth + 1,
    };
  });
  assert.equal(m.asideShown, false, "768–1023px 不应显示固定侧栏");
  assert.ok(m.topbar, "平板应显示可打开抽屉的顶栏按钮");
  assert.ok(!m.clipped, "平板下表格不应被裁");
  await page.close();
});

test("≥1024px：侧栏常驻，表格按表格渲染", async () => {
  const page = await newPage(1280, 900);
  await login(page, ADMIN);
  await openAdmin(page, "/admin/users");
  const m = await page.evaluate(() => ({
    aside: getComputedStyle(document.querySelector("aside")).display,
    table: getComputedStyle(document.querySelector("table")).display,
  }));
  assert.notEqual(m.aside, "none", "桌面端应显示固定侧栏");
  assert.equal(m.table, "table", "桌面端表格应为 table 布局");
  await page.close();
});

test("宽度切换：生效、互斥、刷新后保持", async () => {
  const page = await newPage(1920, 1000);
  await login(page, ADMIN);
  await openAdmin(page, "/admin/users");

  const mainWidth = () => page.$eval("main", (m) => Math.round(m.getBoundingClientRect().width));
  const pressed = () => page.$$eval('[aria-label="内容宽度"] button', (bs) =>
    bs.filter((b) => b.getAttribute("aria-pressed") === "true").map((b) => b.title));

  await page.click('[aria-label="内容宽度"] button[title="标准宽度"]');
  await page.waitForFunction(() => localStorage.getItem("campus-market.width") === "standard");
  const standard = await mainWidth();
  assert.deepEqual(await pressed(), ["标准宽度"]);

  await page.click('[aria-label="内容宽度"] button[title="宽屏"]');
  await page.waitForFunction(() => localStorage.getItem("campus-market.width") === "wide");
  const wide = await mainWidth();
  assert.deepEqual(await pressed(), ["宽屏"]);
  assert.ok(wide > standard, `宽屏内容区应更宽：${wide} vs ${standard}`);

  await page.reload({ waitUntil: "domcontentloaded" });
  await page.waitForFunction(() => !document.querySelector(".animate-pulse"));
  assert.equal(await mainWidth(), wide, "刷新后应保持宽屏");
  assert.deepEqual(await pressed(), ["宽屏"]);

  // 还原，避免影响后续用例与其他手工检查
  await page.click('[aria-label="内容宽度"] button[title="标准宽度"]');
  await page.waitForFunction(() => localStorage.getItem("campus-market.width") === "standard");
  await page.close();
});

test("商店顶栏：窄屏菜单可开，点链接后收起", async () => {
  const page = await newPage(375, 812);
  await login(page, BUYER);
  await page.goto(`${WEB}/`, { waitUntil: "networkidle2" });
  // 会话由 /api/auth/me 异步取回；没回之前菜单里只有公开项，等“我的订单”出现再断言
  await page.waitForSelector('button[aria-label="菜单"]');
  await page.click('button[aria-label="菜单"]');
  await page.waitForFunction(() => {
    const navs = [...document.querySelectorAll("header nav")].filter((n) => getComputedStyle(n).display !== "none");
    const nav = navs.at(-1);
    return !!nav && [...nav.querySelectorAll("a")].some((a) => a.getAttribute("href") === "/my/orders");
  }, { timeout: 15000 });

  const navLinks = await page.evaluate(() => {
    const navs = [...document.querySelectorAll("header nav")].filter((n) => getComputedStyle(n).display !== "none");
    return [...(navs.at(-1)?.querySelectorAll("a") ?? [])].map((a) => a.textContent.trim());
  });
  assert.ok(navLinks.includes("我的订单"), `菜单应含登录后入口，实际：${navLinks.join("/")}`);
  // 移动菜单里也要有宽度开关，否则窄屏用户无法切换
  assert.ok(await page.evaluate(() => {
    const navs = [...document.querySelectorAll("header nav")].filter((n) => getComputedStyle(n).display !== "none");
    return !!navs.at(-1)?.querySelector('[aria-label="内容宽度"]');
  }), "移动菜单应含内容宽度开关");

  const clicked = await page.evaluate(() => {
    const navs = [...document.querySelectorAll("header nav")].filter((n) => getComputedStyle(n).display !== "none");
    const a = navs.at(-1)?.querySelector('a[href="/my/orders"]');
    if (!a) return false;
    a.click();
    return true;
  });
  assert.ok(clicked, "应能点到“我的订单”");
  await page.waitForFunction(() => location.pathname === "/my/orders", { timeout: 15000 });
  const stillOpen = await page.evaluate(() => [...document.querySelectorAll("header nav")]
    .some((n) => getComputedStyle(n).display !== "none"));
  assert.equal(stillOpen, false, "导航后移动端菜单应收起");
  await page.close();
});

test("会话未返回时，移动菜单显示“加载中…”且不显示登录/注册入口", async () => {
  const page = await newPage(375, 812);
  await login(page, BUYER);
  // 人为拖慢 /api/auth/me，把“会话未知”的那段时间拉长到可断言的长度。
  // 注意：必须先 setRequestInterception 再挂处理函数，且处理函数里对每个请求都必须恰好 continue/respond 一次，
  // 漏掉任何一个都会让页面等不到网络空闲（之前就在这里超时）。
  await page.setRequestInterception(true);
  page.on("request", (req) => {
    if (!req.url().includes("/api/auth/me")) {
      req.continue().catch(() => {});
      return;
    }
    setTimeout(() => req.continue().catch(() => {}), 1500);
  });
  await page.goto(`${WEB}/`, { waitUntil: "domcontentloaded" });
  await page.waitForSelector('button[aria-label="菜单"]');
  await page.click('button[aria-label="菜单"]');

  const during = await page.evaluate(() => {
    const navs = [...document.querySelectorAll("header nav")].filter((n) => getComputedStyle(n).display !== "none");
    const nav = navs.at(-1);
    return {
      text: nav?.textContent ?? "",
      hasLoadingHint: !!nav && [...nav.querySelectorAll("span")].some((x) => x.textContent.trim() === "加载中…"),
      hasLoginLink: !!document.querySelector('header a[href="/login"]'),
      hasRegisterLink: !!document.querySelector('header a[href="/register"]'),
    };
  });
  assert.ok(during.hasLoadingHint, `会话未返回时应显示“加载中…”，实际菜单文字：${during.text}`);
  assert.equal(during.hasLoginLink, false, "会话未返回时不应显示“登录”入口");
  assert.equal(during.hasRegisterLink, false, "会话未返回时不应显示“注册”入口");

  // 会话返回后，已登录用户的菜单应补上登录后入口
  // 注意：375px 下“你好，昵称”是 hidden（display:none），innerText 取不到隐藏文本，必须查 DOM
  await page.waitForFunction(() => [...document.querySelectorAll("header button")]
    .some((b) => b.textContent.trim() === "退出"), { timeout: 20000 });
  await page.click('button[aria-label="菜单"]');
  await page.waitForFunction(() => [...document.querySelectorAll("header nav")]
    .some((n) => n.querySelector('a[href="/my/orders"]')), { timeout: 15000 });
  await page.close();
});

test("外部接口页：状态来自接口，身份校验与文本预审的行为与规则一致", async () => {
  const page = await newPage(1440, 1000);
  await login(page, ADMIN);
  await openAdmin(page, "/admin/integration");

  // 状态表格：6 个能力，全部标记 simulated 且真实接入为 not-implemented
  const adapters = await page.$$eval("table[data-stack] tbody tr", (rows) => rows.map((r) =>
    [...r.querySelectorAll("td")].map((td) => td.textContent.trim())));
  assert.equal(adapters.length, 6, `应列出 6 个外部能力，实际 ${adapters.length}`);
  for (const row of adapters) {
    assert.equal(row[2], "simulated", `${row[0]} 的实现状态应由接口给出 simulated`);
    assert.equal(row[3], "not-implemented", `${row[0]} 的真实接入应为 not-implemented`);
  }

  // 身份校验：校外域名必须判为非校园
  const idCard = await page.evaluateHandle(() => [...document.querySelectorAll("div.rounded-2xl")]
    .filter((d) => d.textContent.includes("校园身份校验") && d.querySelector("input"))
    .sort((a, b) => a.textContent.length - b.textContent.length)[0]);
  await idCard.evaluate((d) => {
    const el = d.querySelector("input");
    const setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value").set;
    setter.call(el, "someone@example.com");
    el.dispatchEvent(new Event("input", { bubbles: true }));
    d.querySelector("button").click();
  });
  await page.waitForFunction(() => document.querySelector("main").textContent.includes("依据："), { timeout: 10000 });
  const idText = await idCard.evaluate((d) => d.textContent.replace(/\s+/g, " "));
  assert.match(idText, /结论：\s*非校园/, `校外域名应判非校园，实际：${idText}`);
  assert.match(idText, /模拟结果/);

  // 文本预审：拦截词 + 外链必须判 HIGH 并列出命中
  const rvCard = await page.evaluateHandle(() => [...document.querySelectorAll("div.rounded-2xl")]
    .filter((d) => d.textContent.includes("内容预审") && d.querySelector("textarea"))
    .sort((a, b) => a.textContent.length - b.textContent.length)[0]);
  await rvCard.evaluate((d) => {
    const el = d.querySelector("textarea");
    const setter = Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, "value").set;
    setter.call(el, "代考服务，详情见 https://example.com");
    el.dispatchEvent(new Event("input", { bubbles: true }));
    d.querySelector("button").click();
  });
  await page.waitForFunction(() => /结论：\s*HIGH/.test(document.querySelector("main").textContent), { timeout: 10000 });
  const hits = await rvCard.evaluate((d) => [...d.querySelectorAll("li")].map((li) => li.textContent.replace(/\s+/g, " ")));
  assert.ok(hits.some((h) => h.includes("代考")), `应列出拦截词命中，实际：${hits.join(" | ")}`);
  assert.ok(hits.some((h) => h.includes("外链特征")), `应列出外链命中，实际：${hits.join(" | ")}`);
  await page.close();
});

test("管理端危险操作：确认框后禁用生效，再启用复原", async () => {
  const page = await newPage(1440, 900);
  await login(page, ADMIN);
  await openAdmin(page, "/admin/users");

  const rowOf = (name) => page.evaluateHandle((n) => {
    const row = [...document.querySelectorAll("table tbody tr")]
      .find((r) => r.querySelector("td[data-label=用户名]")?.textContent.trim() === n);
    return row ?? null;
  }, name);

  const statusOf = async (name) => {
    const row = await rowOf(name);
    const el = await row.asElement();
    assert.ok(el, `找不到用户 ${name}`);
    return el.evaluate((r) => ({
      status: r.querySelector("td[data-label=状态]").textContent.trim(),
      button: r.querySelector("button")?.textContent.trim() ?? null,
    }));
  };

  const before = await statusOf(BUYER.username);
  assert.equal(before.status, "正常", "用例前置：该账号应为正常状态");

  const clickRowButton = (name) => page.evaluate((n) => {
    const row = [...document.querySelectorAll("table tbody tr")]
      .find((r) => r.querySelector("td[data-label=用户名]")?.textContent.trim() === n);
    row.querySelector("button").click();
  }, name);

  const confirmInDialog = (label) => page.evaluate((l) => {
    const dialog = document.querySelector('[role=dialog]');
    const btn = [...dialog.querySelectorAll("button")].find((b) => b.textContent.trim() === l);
    btn.click();
  }, label);

  await clickRowButton(BUYER.username);
  await page.waitForSelector("[role=dialog]", { visible: true });
  assert.match(await page.$eval("[role=dialog]", (d) => d.textContent), new RegExp(BUYER.username));
  await confirmInDialog("禁用");

  await page.waitForFunction((n) => {
    const row = [...document.querySelectorAll("table tbody tr")]
      .find((r) => r.querySelector("td[data-label=用户名]")?.textContent.trim() === n);
    return row?.querySelector("td[data-label=状态]")?.textContent.trim() === "已禁用";
  }, { timeout: 15000 }, BUYER.username);

  // 复原，测试不应改变演示数据
  await clickRowButton(BUYER.username);
  await page.waitForFunction((n) => {
    const row = [...document.querySelectorAll("table tbody tr")]
      .find((r) => r.querySelector("td[data-label=用户名]")?.textContent.trim() === n);
    return row?.querySelector("td[data-label=状态]")?.textContent.trim() === "正常";
  }, { timeout: 15000 }, BUYER.username);

  const restored = await statusOf(BUYER.username);
  assert.equal(restored.status, "正常", "用例结束应复原账号状态");
  await page.close();
});
