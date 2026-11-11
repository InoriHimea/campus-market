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
  "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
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
    "/", "/messages", "/my/offers", "/my/orders", "/my/items", "/my/favorites", "/my/reports", "/reports/new", "/sell", "/admin",
    "/admin/users", "/admin/audit", "/admin/ledger", "/admin/categories",
    "/admin/items", "/admin/meetups", "/admin/announcements", "/admin/integration", "/admin/moderation", "/admin/reports", "/admin/appeals",
    "/admin/operations",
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

  // f92fab9 起 main 是占满宽度的滚动容器，宽度偏好作用在其内层容器上，量内层才反映切换效果
  const mainWidth = () => page.$eval("main > div", (m) => Math.round(m.getBoundingClientRect().width));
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
  // 菜单由路由变化后的 effect 收起，晚于 pathname 更新一个渲染周期，须等待而不是立即断言
  const closed = await page.waitForFunction(() => ![...document.querySelectorAll("header nav")]
    .some((n) => getComputedStyle(n).display !== "none"), { timeout: 5000 }).then(() => true, () => false);
  assert.ok(closed, "导航后移动端菜单应收起");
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

  // Five simulated adapters and the persistent database analytics adapter; external providers remain absent.
  const adapters = await page.$$eval("table[data-stack] tbody tr", (rows) => rows.map((r) =>
    [...r.querySelectorAll("td")].map((td) => td.textContent.trim())));
  assert.equal(adapters.length, 6, `应列出 6 个外部能力，实际 ${adapters.length}`);
  for (const row of adapters) {
    assert.equal(row[2], row[0] === "analytics" ? "database" : "simulated", `${row[0]} 的实现状态应反映真实实现`);
    assert.equal(row[3], "not-implemented", `${row[0]} 的真实接入应为 not-implemented`);
  }

  // 身份校验：校外域名必须判为非校园
  // 卡片外观类在 b3a8fbe 改过，按卡片标题定位，不依赖样式类名
  const cardOf = (title, field) => page.evaluateHandle((t, f) => [...document.querySelectorAll("main h2")]
    .find((h) => h.textContent.includes(t) && h.parentElement.querySelector(f))?.parentElement, title, field);
  const idCard = await cardOf("校园身份校验", "input");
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
  const rvCard = await cardOf("内容预审", "textarea");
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
  assert.ok(hits.some((h) => h.includes("https://")), `应列出命中的外链规则，实际：${hits.join(" | ")}`);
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

test("账号与商品生命周期：卖家认证、无图草稿、送审、刷新额度、降价通知（375px）", async () => {
  // 用一次性账号，避免与其他用例的演示账号互相影响（后端按用户名节流、邮箱唯一）。
  const stamp = Date.now().toString().slice(-6);
  const user = { username: `e2e${stamp}`, password: "User@123456", email: `e2e${stamp}@campus.edu.cn` };

  const page = await newPage();
  await page.goto(`${WEB}/register`, { waitUntil: "load" });
  await page.waitForSelector("input[name=username]");
  await page.type("input[name=username]", user.username);
  await page.type("input[name=nickname]", "端到端同学");
  await page.type("input[name=password]", user.password);
  await page.type("input[name=confirm]", user.password);
  await page.click("button[type=submit]");
  // 注册成功后会跳到登录页；不能只等 URL，因为表单提交的时序取决于水合是否完成。
  await page.waitForFunction(() => document.body.innerText.includes("注册成功") || location.pathname === "/login",
    { timeout: 20000 });

  await login(page, user);

  // 1) 未认证：发布页给出“去认证”的引导，而不是一个注定 403 的表单
  await page.goto(`${WEB}/sell`, { waitUntil: "load" });
  await page.waitForFunction(() => !document.querySelector(".animate-pulse"), { timeout: 20000 });
  assert.equal(await page.evaluate(() => !!document.querySelector("form")), false, "未认证时不应渲染发布表单");
  assert.match(await page.evaluate(() => document.querySelector("main").innerText), /还需要完成校园认证/);

  // 2) 校园认证：模拟实现把验证码显示在页面上
  await page.goto(`${WEB}/verify`, { waitUntil: "load" });
  await page.waitForFunction(() => !document.querySelector(".animate-pulse"), { timeout: 20000 });
  await page.type("input[placeholder*='campus.edu.cn']", user.email);
  await page.evaluate(() => {
    const b = [...document.querySelectorAll("button")].find((x) => x.textContent.includes("发送验证码"));
    b?.click();
  });
  await page.waitForFunction(() => /本次验证码：\s*\d{6}/.test(document.body.innerText), { timeout: 20000 });
  const code = await page.evaluate(() => document.body.innerText.match(/本次验证码：\s*(\d{6})/)[1]);
  await page.type("input[placeholder='6 位数字']", code);
  await page.evaluate(() => {
    const b = [...document.querySelectorAll("button")].find((x) => x.textContent.includes("完成认证"));
    b?.click();
  });
  await page.waitForFunction(() => document.body.innerText.includes("校园认证已完成"), { timeout: 20000 });

  // 3) 申请卖家：提交后进入审核中，发布页的引导随之改变
  await page.goto(`${WEB}/seller/apply`, { waitUntil: "load" });
  await page.waitForFunction(() => !document.querySelector(".animate-pulse"), { timeout: 20000 });
  await page.evaluate(() => {
    const set = (label, val) => {
      const input = [...document.querySelectorAll("label")].find((l) => l.innerText.includes(label))?.querySelector("input");
      if (!input) return;
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value").set.call(input, val);
      input.dispatchEvent(new Event("input", { bubbles: true }));
    };
    set("真实姓名", "端到端同学");
    set("学号", `2023${String(Date.now()).slice(-4)}`);
    set("常用面交地点", "图书馆门口");
    document.querySelector("input[type=checkbox]")?.click();
  });
  await page.evaluate(() => [...document.querySelectorAll("button")].find((b) => b.textContent.trim() === "提交申请")?.click());
  await page.waitForFunction(() => document.querySelector("main").innerText.includes("审核中"), { timeout: 20000 });

  await page.goto(`${WEB}/sell`, { waitUntil: "load" });
  await page.waitForFunction(() => !document.querySelector(".animate-pulse"), { timeout: 20000 });
  assert.match(await page.evaluate(() => document.querySelector("main").innerText), /卖家资格正在审核中/);

  // 4) 管理员通过与驳回必须都走真实界面；这里只验通过
  const adminPage = await newPage();
  await login(adminPage, ADMIN);
  await adminPage.goto(`${WEB}/admin/seller-applications`, { waitUntil: "load" });
  await adminPage.waitForFunction(() => !document.querySelector(".animate-pulse"), { timeout: 20000 });
  const queued = await adminPage.evaluate((name) => document.body.innerText.includes(name), user.username);
  assert.ok(queued, "待审队列里应出现刚提交的申请");
  // 队列里可能有多条申请（前面失败的用例会留下数据），必须按用户名定位到本用例那一张卡片。
  const clicked = await adminPage.evaluate((name) => {
    const cards = [...document.querySelectorAll("main > div > div")].filter((d) => d.innerText.includes(name));
    const card = cards.at(-1);
    const btn = [...(card?.querySelectorAll("button") ?? [])].find((b) => b.textContent.trim() === "通过");
    btn?.click();
    return !!btn;
  }, user.username);
  assert.ok(clicked, "应能点到本用例申请的“通过”按钮");
  // 通过后队列会重新拉取；等卡片消失即可（同一页面上申请人的用户名只出现在这张卡片里）。
  await adminPage.waitForFunction((name) => !document.body.innerText.includes(name), { timeout: 20000 }, user.username)
    .catch(async (e) => {
      const hint = await adminPage.evaluate(() => document.querySelector("main")?.innerText.replace(/\s+/g, " ").slice(0, 300));
      throw new Error(`通过后申请仍在队列里：${hint}`);
    });
  await adminPage.close();

  // 5) 通知送达 + 发布入口解锁
  await page.goto(`${WEB}/notifications`, { waitUntil: "load" });
  await page.waitForFunction(() => document.querySelector("main").innerText.includes("卖家资格已通过"), { timeout: 20000 });
  await page.goto(`${WEB}/sell`, { waitUntil: "load" });
  await page.waitForFunction(() => !document.querySelector(".animate-pulse"), { timeout: 20000 });
  assert.equal(await page.evaluate(() => !!document.querySelector("form")), true, "通过后应渲染发布表单");

  // B2：同一新卖家继续走草稿、编辑、提交审核、上架、刷新和调价，避免共享演示账号的每日刷新额度。
  await page.setViewport({ width: 375, height: 812 });
  const title = `生命周期商品${stamp}`;
  await page.type("input[name=title]", title);
  await page.type("textarea[name=description]", "校园闲置教材，保存草稿时不上传图片。");
  await page.type("input[name=price]", "20");
  await page.waitForFunction(() => document.querySelector("select[name=categoryId]").options.length > 1);
  await page.select("select[name=categoryId]", await page.$eval("select[name=categoryId]", (s) => s.options[1].value));
  await page.select("select[name=condition]", "GOOD");
  await page.click("input[name=negotiable]");
  await page.click("button[value=draft]");
  await page.waitForFunction(() => location.pathname === "/my/items" && document.querySelector("main").innerText.includes("草稿"));
  const draft = await page.evaluate(async (name) => {
    const items = await (await fetch("/api/my/items")).json();
    return items.find((item) => item.title === name);
  }, title);
  assert.equal(draft.status.code, "DRAFT");
  assert.equal(draft.cover, null);
  assert.equal(draft.negotiable, true);

  // 无图草稿提交审核要显示后端真实校验，不得误变为待审。
  const failedPublish = page.waitForResponse((r) => r.url().endsWith(`/api/items/${draft.id}/publish`) && r.request().method() === "POST");
  await page.evaluate(() => [...document.querySelectorAll("main button")].find((b) => b.textContent === "提交审核").click());
  const invalidResponse = await failedPublish;
  assert.equal(invalidResponse.ok(), false, "无图草稿送审必须失败");
  const invalid = await invalidResponse.json();
  await page.waitForFunction((message) => [...document.querySelectorAll("[aria-live=polite] > div")].some((t) => t.textContent.includes(message)), {}, invalid.message);
  assert.equal(await page.evaluate(async (id) => (await (await fetch(`/api/items/${id}`)).json()).status.code, draft.id), "DRAFT");

  await page.goto(`${WEB}/items/${draft.id}/edit`, { waitUntil: "load" });
  await page.waitForSelector("input[name=title]");
  await page.type("textarea[name=description]", " 补充成色说明。");
  await page.click("button[type=submit]");
  await page.waitForFunction(() => location.pathname === "/my/items" && document.querySelector("main").innerText.includes("草稿"));
  assert.equal(await page.evaluate(async (id) => (await (await fetch(`/api/items/${id}`)).json()).status.code, draft.id), "DRAFT", "编辑草稿不得自动提交审核");

  await page.goto(`${WEB}/items/${draft.id}/edit`, { waitUntil: "load" });
  await page.waitForSelector("input[type=file]");
  await page.evaluate(() => {
    const bytes = Uint8Array.from(atob("iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAIAAACQkWg2AAAAFklEQVR4nGPwd3tKEmIY1TCqYfhqAABe7noQUrS/JQAAAABJRU5ErkJggg=="), (c) => c.charCodeAt(0));
    const transfer = new DataTransfer();
    transfer.items.add(new File([bytes], "lifecycle.png", { type: "image/png" }));
    const input = document.querySelector("input[type=file]");
    input.files = transfer.files;
    input.dispatchEvent(new Event("change", { bubbles: true }));
  });
  await page.waitForSelector("img[alt='待上传预览']");
  await page.click("button[type=submit]");
  await page.waitForFunction(() => location.pathname === "/my/items" && document.querySelector("main").innerText.includes("草稿"));
  await page.evaluate(() => [...document.querySelectorAll("main button")].find((b) => b.textContent === "提交审核").click());
  await page.waitForFunction(() => document.querySelector("main").innerText.includes("待审核"));

  const reviewer = await newPage();
  await login(reviewer, ADMIN);
  const approval = await reviewer.evaluate(async (id) => {
    const csrf = await (await fetch("/api/csrf")).json();
    const response = await fetch(`/api/admin/items/${id}/approve`, { method: "POST", headers: { [csrf.headerName]: csrf.token } });
    return response.status;
  }, draft.id);
  assert.equal(approval, 200);
  await reviewer.close();
  await page.reload({ waitUntil: "load" });
  await page.waitForFunction(() => document.querySelector("main").innerText.includes("到期时间"));
  const expiry = await page.evaluate(async (id) => (await (await fetch(`/api/items/${id}`)).json()).expireAt, draft.id);
  assert.ok(expiry, "首次审核通过应开始有效期");
  const fan = await newPage();
  await login(fan, BUYER);
  const favorite = await fan.evaluate(async (id) => {
    const csrf = await (await fetch("/api/csrf")).json();
    return (await fetch(`/api/items/${id}/favorite`, { method: "POST", headers: { [csrf.headerName]: csrf.token } })).status;
  }, draft.id);
  assert.equal(favorite, 200);
  await page.evaluate(() => [...document.querySelectorAll("main button")].find((b) => b.textContent === "刷新").click());
  await page.waitForFunction(() => document.querySelector("main").innerText.includes("最近刷新"));
  assert.equal(await page.evaluate(async (id) => (await (await fetch(`/api/items/${id}`)).json()).expireAt, draft.id), expiry, "刷新不得延长有效期");
  for (let count = 2; count <= 4; count++) {
    const refresh = page.waitForResponse((r) => r.url().endsWith(`/api/items/${draft.id}/refresh`) && r.request().method() === "POST");
    await page.waitForFunction(() => [...document.querySelectorAll("main button")].some((b) => b.textContent === "刷新" && !b.disabled));
    await page.evaluate(() => [...document.querySelectorAll("main button")].find((b) => b.textContent === "刷新").click());
    const response = await refresh;
    assert.equal(response.status(), count <= 3 ? 200 : 409, `卖家当天第 ${count} 次刷新额度`);
    if (count === 4) {
      const error = await response.json();
      await page.waitForFunction((message) => [...document.querySelectorAll("[aria-live=polite] > div")].some((t) => t.textContent.includes(message)), {}, error.message);
    }
  }
  await page.evaluate(() => [...document.querySelectorAll("main button")].find((b) => b.textContent === "调整价格").click());
  await page.waitForSelector("[role=dialog] input[name=price]");
  await page.click("[role=dialog] input[name=price]", { clickCount: 3 });
  await page.keyboard.press("Backspace");
  await page.type("[role=dialog] input[name=price]", "15");
  const dialogWidth = await scrollWidth(page);
  assert.equal(dialogWidth.doc, dialogWidth.vw, "375px 调价表单不得横向溢出");
  await page.click("[role=dialog] button[type=submit]");
  await page.waitForFunction(() => !document.querySelector("[role=dialog]") && document.querySelector("main").innerText.includes("15.00"));
  const priced = await page.evaluate(async (id) => (await (await fetch(`/api/items/${id}`)).json()), draft.id);
  assert.equal(Number(priced.price), 15);
  assert.equal(Number(priced.originPrice), 20);
  assert.equal(priced.status.code, "ON_SALE");
  assert.equal(priced.expireAt, expiry);
  assert.equal((await scrollWidth(page)).doc, 375, "375px 生命周期信息不得横向溢出");
  await fan.goto(`${WEB}/notifications`, { waitUntil: "load" });
  await fan.waitForFunction((name) => document.querySelector("main").innerText.includes(name) && /降价/.test(document.querySelector("main").innerText), { timeout: 20000 }, title);
  await fan.close();
  await page.close();
});

test("B5：动态规则、拒绝无落库、留言隔离与人工图片审核（375px）", async () => {
  const stamp = `${Date.now()}${Math.random().toString(36).slice(2, 6)}`;
  const blockedWord = `b5block${stamp}`;
  const reviewWord = `b5review${stamp}`;
  const title = `风控教材${blockedWord}`;
  const admin = await newPage(375, 812);
  const seller = await newPage(375, 812);
  const visitor = await newPage(375, 812);
  const wordIds = [];
  let itemId;
  // 同源真实请求仅用于准备、断言和清理；规则新增/停用与审核决定都从真实界面操作。
  const request = (page, method, path, body) => page.evaluate(async ({ method, path, body }) => {
    const csrf = await (await fetch("/api/csrf")).json();
    const r = await fetch(path, { method, headers: { [csrf.headerName]: csrf.token, ...(body === undefined ? {} : { "Content-Type": "application/json" }) }, ...(body === undefined ? {} : { body: JSON.stringify(body) }) });
    const text = await r.text();
    return { status: r.status, body: text ? JSON.parse(text) : null };
  }, { method, path, body });
  const clickWordButton = (word, text) => admin.evaluate(({ word, text }) => {
    const card = [...document.querySelectorAll("[data-word-id]")].find((c) => c.querySelector("p").textContent === word);
    [...card.querySelectorAll("button")].find((b) => b.textContent === text).click();
  }, { word, text });
  const findQueue = async (targetType, targetId, status = "PENDING") => {
    // 分页查找，不能假定共享演示数据的队列只有一页。
    for (let page = 0; ; page++) {
      const result = await request(admin, "GET", `/api/admin/moderation/queue?page=${page}&status=${status}`);
      assert.equal(result.status, 200);
      const row = result.body.content.find((r) => r.targetType === targetType && r.targetId === targetId);
      if (row) return { row, page };
      assert.ok(page + 1 < result.body.totalPages, `没有找到 ${targetType} #${targetId} ${status} 记录`);
    }
  };
  const showQueuePage = async (page) => {
    await openAdmin(admin, "/admin/moderation");
    for (let n = 0; n < page; n++) {
      const response = admin.waitForResponse((r) => r.url().includes(`/api/admin/moderation/queue?page=${n + 1}&`));
      await admin.evaluate(() => [...document.querySelectorAll("button")].find((b) => b.textContent === "下一页").click());
      await response;
      await admin.waitForFunction(() => !document.querySelector(".animate-pulse"));
    }
  };
  try {
    await login(admin, ADMIN);
    await login(seller, { username: "lisi", password: process.env.SEED_USER_PASSWORD ?? "User@123456" });
    await openAdmin(admin, "/admin/moderation");
    await admin.type('input[aria-label="规则词"]', blockedWord);
    await admin.click('form button[type=submit]');
    await admin.waitForFunction((w) => [...document.querySelectorAll("[data-word-id] p")].some((p) => p.textContent === w), {}, blockedWord);
    wordIds.push(...(await request(admin, "GET", "/api/admin/moderation/words")).body.filter((w) => w.word === blockedWord).map((w) => w.id));

    await seller.goto(`${WEB}/sell`, { waitUntil: "load" });
    await seller.waitForSelector("input[name=title]");
    await seller.type("input[name=title]", title);
    await seller.type("textarea[name=description]", "保存完好的校园闲置教材");
    await seller.type("input[name=price]", "12");
    await seller.waitForFunction(() => document.querySelector("select[name=categoryId]").options.length > 1);
    await seller.select("select[name=categoryId]", await seller.$eval("select[name=categoryId]", (s) => s.options[1].value));
    await seller.select("select[name=condition]", "GOOD");
    await seller.evaluate(() => {
      const bytes = Uint8Array.from(atob("iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAIAAACQkWg2AAAAFklEQVR4nGPwd3tKEmIY1TCqYfhqAABe7noQUrS/JQAAAABJRU5ErkJggg=="), (c) => c.charCodeAt(0));
      const transfer = new DataTransfer(); transfer.items.add(new File([bytes], "moderation.png", { type: "image/png" }));
      const input = document.querySelector("input[type=file]"); input.files = transfer.files; input.dispatchEvent(new Event("change", { bubbles: true }));
    });
    await seller.waitForSelector("img[alt='待上传预览']");
    const rejected = seller.waitForResponse((r) => r.url().endsWith("/api/items") && r.request().method() === "POST");
    await seller.click("button[value=publish]");
    const rejectedResponse = await rejected;
    assert.equal(rejectedResponse.status(), 400);
    assert.ok((await rejectedResponse.json()).hits.some((h) => h.excerpt.includes(blockedWord)));
    await seller.waitForFunction((w) => document.querySelector('[aria-label="审核命中证据"]')?.textContent.includes(w), {}, blockedWord);
    assert.equal((await request(seller, "GET", "/api/my/items")).body.some((i) => i.title === title), false, "拒绝的商品不能保存");

    await clickWordButton(blockedWord, "停用");
    await admin.waitForFunction((w) => [...document.querySelectorAll("[data-word-id]")].find((c) => c.querySelector("p").textContent === w)?.textContent.includes("已停用"), {}, blockedWord);
    await seller.click("button[value=publish]");
    await seller.waitForFunction(() => location.pathname === "/my/items");
    const item = (await request(seller, "GET", "/api/my/items")).body.find((i) => i.title === title);
    assert.ok(item, "停用规则后相同内容必须立即可提交"); itemId = item.id;
    const imageQueue = await findQueue("ITEM", itemId);
    assert.equal(imageQueue.row.risk, "UNKNOWN");
    assert.equal(imageQueue.row.images.length, 1);
    assert.ok(imageQueue.row.images.every((name) => !name.includes("/") && !name.includes("\\")), "审核图片仅返回文件名");
    await showQueuePage(imageQueue.page);
    const imageCard = `[data-review-id="${imageQueue.row.id}"]`;
    await admin.waitForSelector(`${imageCard} img`);
    assert.match(await admin.$eval(imageCard, (c) => c.innerText), /UNKNOWN.*人工/);
    assert.ok((await admin.$eval(`${imageCard} img`, (i) => i.getAttribute("src"))).startsWith("/uploads/"));
    await admin.waitForFunction((s) => document.querySelector(`${s} img`).complete && document.querySelector(`${s} img`).naturalWidth > 0, {}, imageCard);
    assert.equal((await scrollWidth(admin)).doc, 375);
    await admin.$eval(imageCard, (c) => [...c.querySelectorAll("button")].find((b) => b.textContent === "审核通过").click());
    await admin.waitForFunction((s) => !document.querySelector(s), {}, imageCard);
    assert.equal((await request(seller, "GET", `/api/items/${itemId}`)).body.status.code, "ON_SALE");

    await admin.type('input[aria-label="规则词"]', reviewWord);
    await admin.select('select[aria-label="策略"]', "REVIEW");
    await admin.click('form button[type=submit]');
    await admin.waitForFunction((w) => [...document.querySelectorAll("[data-word-id] p")].some((p) => p.textContent === w), {}, reviewWord);
    wordIds.push(...(await request(admin, "GET", "/api/admin/moderation/words")).body.filter((w) => w.word === reviewWord).map((w) => w.id));
    await seller.goto(`${WEB}/items/${itemId}`, { waitUntil: "load" });
    await seller.waitForSelector('input[placeholder="写下你的问题…"]');
    await seller.type('input[placeholder="写下你的问题…"]', reviewWord);
    const commentResponse = seller.waitForResponse((r) => r.url().endsWith(`/api/items/${itemId}/comments`) && r.request().method() === "POST");
    await seller.evaluate(() => [...document.querySelectorAll("button")].find((b) => b.textContent === "留言").click());
    const commentResult = await commentResponse;
    assert.equal(commentResult.status(), 201);
    const comment = await commentResult.json(); assert.equal(comment.moderationStatus, "PENDING");
    await seller.waitForFunction(() => document.body.innerText.includes("留言待人工审核，仅自己可见"));
    const ownComments = (await request(seller, "GET", `/api/items/${itemId}/comments`)).body;
    assert.ok(ownComments.some((c) => c.id === comment.id && c.content === reviewWord));
    await visitor.goto(`${WEB}/items/${itemId}`, { waitUntil: "load" });
    await visitor.waitForFunction(() => !document.querySelector(".animate-pulse"));
    assert.equal((await request(visitor, "GET", `/api/items/${itemId}/comments`)).body.some((c) => c.id === comment.id || c.content.includes(reviewWord)), false, "匿名响应中不能泄漏待审文本");
    assert.equal(await visitor.evaluate((w) => document.body.innerText.includes(w), reviewWord), false);
    const commentQueue = await findQueue("COMMENT", comment.id);
    await showQueuePage(commentQueue.page);
    const commentCard = `[data-review-id="${commentQueue.row.id}"]`;
    await admin.waitForSelector(commentCard);
    assert.ok((await admin.$eval(`${commentCard} [aria-label="审核命中证据"]`, (c) => c.textContent)).includes(reviewWord));
    await admin.$eval(commentCard, (c) => [...c.querySelectorAll("button")].find((b) => b.textContent === "审核通过").click());
    await admin.waitForFunction((s) => !document.querySelector(s), {}, commentCard);
    await visitor.reload({ waitUntil: "load" });
    await visitor.waitForFunction((w) => document.body.innerText.includes(w), {}, reviewWord);
    assert.ok((await request(visitor, "GET", `/api/items/${itemId}/comments`)).body.some((c) => c.id === comment.id && c.content === reviewWord));

    // 卖家回复独立审核：原留言继续公开，待审/驳回回复不能随原留言泄漏。
    await seller.reload({ waitUntil: "load" });
    await seller.waitForFunction(() => [...document.querySelectorAll("button")].some((b) => b.textContent === "回复"));
    await seller.evaluate(() => [...document.querySelectorAll("button")].find((b) => b.textContent === "回复").click());
    await seller.type('input[placeholder="回复内容"]', `${reviewWord}回复`);
    const replyResponse = seller.waitForResponse((r) => r.url().endsWith(`/api/comments/${comment.id}/reply`) && r.request().method() === "POST");
    await seller.evaluate(() => [...document.querySelectorAll("button")].find((b) => b.textContent === "发送").click());
    assert.equal((await (await replyResponse).json()).replyModerationStatus, "PENDING");
    await seller.waitForFunction(() => document.body.innerText.includes("回复待人工审核，仅卖家自己可见"));
    let publicComment = (await request(visitor, "GET", `/api/items/${itemId}/comments`)).body.find((c) => c.id === comment.id);
    assert.equal(publicComment.content, reviewWord); assert.equal(publicComment.reply, null);
    const replyQueue = await findQueue("REPLY", comment.id);
    await showQueuePage(replyQueue.page);
    const replyCard = `[data-review-id="${replyQueue.row.id}"]`;
    await admin.waitForSelector(replyCard);
    await admin.$eval(replyCard, (c) => [...c.querySelectorAll("button")].find((b) => b.textContent === "驳回").click());
    await admin.type(`${replyCard} textarea`, "请修改回复后重新提交");
    await admin.click(`${replyCard} button[type=submit]`);
    await admin.waitForFunction((s) => !document.querySelector(s), {}, replyCard);
    publicComment = (await request(visitor, "GET", `/api/items/${itemId}/comments`)).body.find((c) => c.id === comment.id);
    assert.equal(publicComment.content, reviewWord); assert.equal(publicComment.reply, null);
    await admin.select('select[aria-label="审核状态"]', "REJECTED");
    await admin.waitForFunction(() => !document.querySelector(".animate-pulse"));
    const resolvedReply = await findQueue("REPLY", comment.id, "REJECTED");
    assert.equal(resolvedReply.row.reason, "请修改回复后重新提交");
  } finally {
    // 只清理本用例创建的规则和商品，不重置共享演示规则。
    const current = await request(admin, "GET", "/api/admin/moderation/words");
    for (const w of current.body ?? []) if ([blockedWord, reviewWord].includes(w.word) && !wordIds.includes(w.id)) wordIds.push(w.id);
    for (const id of wordIds) assert.equal((await request(admin, "DELETE", `/api/admin/moderation/words/${id}`)).status, 204);
    if (itemId) assert.equal((await request(seller, "POST", `/api/items/${itemId}/off-shelf`)).status, 200);
    await Promise.all([admin.close(), seller.close(), visitor.close()]);
  }
});

test("B3：私信审核游标与私图隔离、报价成交价支付、对方确认预约（375px）", async () => {
  const buyer = await newPage(375, 812), seller = await newPage(375, 812), admin = await newPage(375, 812), outsider = await newPage(375, 812);
  const stamp = Date.now(), reviewWord = `私信复核${stamp}`;
  let itemId, ruleId;
  const request = (page, method, path, body) => page.evaluate(async ({ method, path, body }) => {
    const csrf = method === "GET" ? null : await (await fetch("/api/csrf")).json();
    const response = await fetch(path, { method, headers: { ...(body ? { "Content-Type": "application/json" } : {}), ...(csrf ? { [csrf.headerName]: csrf.token } : {}) }, body: body ? JSON.stringify(body) : undefined });
    const text = await response.text(); return { status: response.status, body: text ? JSON.parse(text) : null };
  }, { method, path, body });
  const click = (page, text) => page.evaluate((text) => [...document.querySelectorAll("button")].find((b) => b.textContent.trim() === text)?.click(), text);
  const queue = async (targetId) => {
    for (let index = 0; ; index++) {
      const { body } = await request(admin, "GET", `/api/admin/moderation/queue?status=PENDING&page=${index}`);
      const row = body.content.find((r) => r.targetType === "MESSAGE" && r.targetId === targetId);
      if (row) return row;
      assert.ok(index + 1 < body.totalPages, `缺少消息 ${targetId} 审核记录`);
    }
  };
  const approveQueued = async (row, image = false) => {
    await openAdmin(admin, "/admin/moderation");
    const selector = `[data-review-id="${row.id}"]`;
    while (!(await admin.$(selector))) {
      const response = admin.waitForResponse((r) => r.url().includes("/api/admin/moderation/queue?page="));
      const next = await admin.evaluate(() => { const button = [...document.querySelectorAll("button")].find((b) => b.textContent === "下一页"); if (button && !button.disabled) { button.click(); return true; } return false; });
      assert.ok(next, "审核界面分页中必须找到目标消息");
      await response;
      await admin.waitForFunction(() => !document.querySelector(".animate-pulse"));
    }
    assert.match(await admin.$eval(selector, (c) => c.textContent), /私信/);
    if (image) {
      assert.ok((await admin.$eval(`${selector} img`, (i) => i.getAttribute("src"))).startsWith("/api/admin/moderation/queue/"));
      await admin.waitForFunction((s) => document.querySelector(`${s} img`)?.naturalWidth > 0, {}, selector);
    }
    await admin.$eval(selector, (c) => [...c.querySelectorAll("button")].find((b) => b.textContent === "审核通过").click());
    await admin.waitForFunction((s) => !document.querySelector(s), {}, selector);
  };
  try {
    await login(buyer, BUYER);
    await login(seller, { username: "lisi", password: process.env.SEED_USER_PASSWORD ?? "User@123456" });
    await login(admin, ADMIN);
    await outsider.goto(`${WEB}/`, { waitUntil: "load" });
    const categories = (await request(seller, "GET", "/api/categories")).body;
    // Real image upload and moderation create an isolated negotiable listing.
    const created = await seller.evaluate(async ({ title, categoryId }) => {
      const token = await (await fetch("/api/csrf")).json();
      const form = new FormData();
      Object.entries({ title, description: "校园闲置，支持面交议价", price: "91", categoryId, condition: "GOOD", negotiable: "true", draft: "false" }).forEach(([k, v]) => form.set(k, String(v)));
      form.append("images", new File([Uint8Array.from(atob("iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAIAAACQkWg2AAAAFklEQVR4nGPwd3tKEmIY1TCqYfhqAABe7noQUrS/JQAAAABJRU5ErkJggg=="), (c) => c.charCodeAt(0))], "b3.png", { type: "image/png" }));
      const response = await fetch("/api/items", { method: "POST", headers: { [token.headerName]: token.token }, body: form });
      return { status: response.status, body: await response.json() };
    }, { title: `B3 浏览器商品 ${stamp}`, categoryId: categories[0].id });
    assert.ok(created.status >= 200 && created.status < 300);
    itemId = created.body.id;
    assert.ok(itemId);
    // Item review follows the existing admin item approval contract.
    assert.equal((await request(admin, "POST", `/api/admin/items/${itemId}/approve`)).status, 200);
    ruleId = (await request(admin, "POST", "/api/admin/moderation/words", { word: reviewWord, strategy: "REVIEW" })).body.id;
    await buyer.goto(`${WEB}/items/${itemId}`, { waitUntil: "load" });
    await buyer.waitForFunction(() => [...document.querySelectorAll("button")].some((b) => b.textContent === "联系卖家"));
    await click(buyer, "联系卖家");
    await buyer.waitForFunction(() => location.pathname.startsWith("/chat/"));
    await buyer.waitForSelector('textarea[aria-label="私信内容"]');
    await buyer.waitForFunction(() => document.querySelector('img[alt="会话商品"]')?.naturalWidth === 16);
    assert.equal(await buyer.$eval('img[alt="会话商品"]', (image) => image.getAttribute("src").includes("/uploads//uploads/")), false);
    const conversationId = Number(new URL(buyer.url()).pathname.split("/").at(-1));
    await buyer.type('textarea[aria-label="私信内容"]', reviewWord);
    const heldResponse = buyer.waitForResponse((r) => r.url().endsWith(`/conversations/${conversationId}/messages`) && r.request().method() === "POST");
    await click(buyer, "发送消息");
    const held = await (await heldResponse).json();
    assert.equal(held.moderationStatus, "PENDING");
    await buyer.waitForFunction(() => document.body.innerText.includes("待人工审核，仅自己可见"));
    // Recipient first scans PAST the hidden message, then approval must appear by polling.
    await request(buyer, "POST", `/api/conversations/${conversationId}/messages`, { content: `普通消息${stamp}` });
    await seller.goto(`${WEB}/chat/${conversationId}`, { waitUntil: "load" });
    await seller.waitForFunction((s) => document.body.innerText.includes(`普通消息${s}`), {}, stamp);
    assert.equal(await seller.evaluate((w) => document.body.innerText.includes(w), reviewWord), false);
    assert.ok((await request(outsider, "GET", `/api/conversations/${conversationId}/messages`)).status >= 400);
    assert.equal((await request(admin, "GET", `/api/conversations/${conversationId}/messages`)).status, 403, "管理员不得浏览他人整个私聊");
    const heldQueue = await queue(held.id);
    await approveQueued(heldQueue);
    await seller.waitForFunction((w) => document.body.innerText.includes(w), { timeout: 15000 }, reviewWord);
    // The sender's page polls forward from its cursor; the old PENDING copy must be replaced via the updates endpoint.
    await buyer.waitForFunction((id) => !document.querySelector(`[data-message-id="${id}"]`), { timeout: 15000 }, held.id);
    assert.equal(await buyer.evaluate(() => document.body.innerText.includes("待人工审核，仅自己可见")), false);
    assert.equal(await buyer.evaluate((w) => document.body.innerText.split(w).length - 1, reviewWord), 1, "审核通过后发送方只显示一份");
    // More pending messages than one updates call accepts (100): the 101st must still be watched.
    const pendingIds = [];
    for (let i = 0; i < 101; i++) pendingIds.push((await request(buyer, "POST", `/api/conversations/${conversationId}/messages`, { content: `${reviewWord} 批量${i}` })).body.id);
    await buyer.waitForFunction((n) => document.querySelectorAll('article[data-message-id]').length >= n, { timeout: 15000 }, 101);
    const last = pendingIds.at(-1);
    assert.equal((await request(admin, "POST", `/api/admin/moderation/queue/${(await queue(last)).id}/reject`, { reason: "批量回归驳回" })).status, 200);
    await buyer.waitForFunction((id) => document.querySelector(`[data-message-id="${id}"]`)?.textContent.includes("审核未通过，仅自己可见"), { timeout: 15000 }, last);
    assert.ok(await buyer.$eval(`[data-message-id="${pendingIds[0]}"]`, (el) => el.textContent.includes("待人工审核，仅自己可见")), "前100条仍为待审");
    for (const pid of pendingIds.slice(0, 100)) await request(admin, "POST", `/api/admin/moderation/queue/${(await queue(pid)).id}/reject`, { reason: "回归清理" });
    await buyer.evaluate(() => {
      const input = document.querySelector('input[aria-label="私信图片"]');
      const transfer = new DataTransfer(); transfer.items.add(new File([Uint8Array.from(atob("iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAIAAACQkWg2AAAAFklEQVR4nGPwd3tKEmIY1TCqYfhqAABe7noQUrS/JQAAAABJRU5ErkJggg=="), (c) => c.charCodeAt(0))], "private.png", { type: "image/png" }));
      input.files = transfer.files; input.dispatchEvent(new Event("change", { bubbles: true }));
    });
    await buyer.waitForFunction(() => [...document.querySelectorAll("button")].some((b) => b.textContent === "发送图片"));
    const imageResponse = buyer.waitForResponse((r) => r.url().endsWith(`/conversations/${conversationId}/images`) && r.request().method() === "POST");
    await click(buyer, "发送图片");
    const image = await (await imageResponse).json();
    assert.ok(image.imageUrl.startsWith("/api/chat-images/"));
    const imageStatus = (page, url) => page.evaluate(async (url) => (await fetch(url)).status, url);
    assert.equal(await imageStatus(buyer, image.imageUrl), 200);
    assert.ok(await imageStatus(seller, image.imageUrl) >= 400);
    assert.ok(await imageStatus(outsider, image.imageUrl) >= 400);
    const imageQueue = await queue(image.id);
    assert.ok(imageQueue.imageUrl.startsWith("/api/admin/moderation/queue/"));
    assert.equal(await imageStatus(admin, imageQueue.imageUrl), 200);
    await approveQueued(imageQueue, true);
    await seller.waitForSelector('img[alt="私信图片"]', { timeout: 15000 });
    await seller.waitForFunction(() => document.querySelector('img[alt="私信图片"]').naturalWidth === 16);
    await buyer.goto(`${WEB}/items/${itemId}`, { waitUntil: "load" });
    await buyer.waitForFunction(() => document.querySelector('select[aria-label="面交点"]')?.options.length > 1);
    await buyer.select('select[aria-label="面交点"]', await buyer.$eval('select[aria-label="面交点"]', (s) => s.options[1].value));
    await buyer.type('input[aria-label="我的报价"]', "73.25");
    const offerResponse = buyer.waitForResponse((r) => r.url().endsWith(`/items/${itemId}/offers`) && r.request().method() === "POST");
    await click(buyer, "提交报价");
    const offer = await (await offerResponse).json();
    await seller.goto(`${WEB}/my/offers`, { waitUntil: "load" });
    await seller.click('[role=tab]:nth-child(2)');
    const offerSelector = `[data-offer-id="${offer.id}"]`;
    await seller.waitForSelector(offerSelector);
    await seller.$eval(offerSelector, (c) => [...c.querySelectorAll("button")].find((b) => b.textContent === "接受报价").click());
    await seller.waitForFunction((s) => document.querySelector(s)?.textContent.includes("已接受"), {}, offerSelector);
    const accepted = (await request(buyer, "GET", `/api/items/${itemId}/offers`)).body.find((o) => o.id === offer.id);
    assert.ok(accepted.orderId);
    await buyer.goto(`${WEB}/my/orders`, { waitUntil: "load" });
    const appointmentSelector = `[data-appointment-order="${accepted.orderId}"]`;
    await buyer.waitForSelector(appointmentSelector);
    const cardSelector = `${appointmentSelector}`;
    assert.ok(await buyer.$eval(cardSelector, (c) => c.parentElement.textContent.includes("73.25")), "订单必须使用接受的报价，而非原标价");
    await buyer.$eval(cardSelector, (c) => [...c.parentElement.querySelectorAll("button")].find((b) => b.textContent === "模拟支付").click());
    await buyer.waitForSelector(`${appointmentSelector} input[type=datetime-local]`);
    await buyer.waitForFunction((s) => document.querySelector(`${s} select`)?.options.length > 1, {}, appointmentSelector);
    await buyer.select(`${appointmentSelector} select`, await buyer.$eval(`${appointmentSelector} select`, (s) => s.options[1].value));
    const future = new Date(Date.now() + 86400000); const local = new Date(future.getTime() - future.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
    await buyer.$eval(`${appointmentSelector} input[type=datetime-local]`, (input, value) => { Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value").set.call(input, value); input.dispatchEvent(new Event("input", { bubbles: true })); }, local);
    await buyer.$eval(appointmentSelector, (c) => [...c.querySelectorAll("button")].find((b) => b.textContent === "发起面交预约").click());
    await buyer.waitForFunction((s) => document.querySelector(s)?.textContent.includes("等待对方确认"), {}, appointmentSelector);
    assert.equal(await buyer.$eval(appointmentSelector, (c) => [...c.querySelectorAll("button")].some((b) => b.textContent === "确认面交预约")), false);
    await seller.goto(`${WEB}/my/orders`, { waitUntil: "load" });
    // Wait for the effect-backed initial data load: load alone can precede hydration.
    await seller.waitForSelector('[role="tablist"][aria-label="订单视角"]');
    await seller.waitForFunction(() => !document.querySelector(".animate-pulse"));
    const sellOrders = seller.waitForResponse((r) => new URL(r.url()).pathname === "/api/my/orders" && new URL(r.url()).searchParams.get("tab") === "sell");
    await seller.click('[role="tablist"][aria-label="订单视角"] [role="tab"]:nth-child(2)');
    await seller.waitForFunction(() => document.querySelector('[role="tablist"][aria-label="订单视角"] [role="tab"]:nth-child(2)')?.getAttribute("aria-selected") === "true");
    assert.equal((await sellOrders).status(), 200);
    await seller.waitForFunction((s) => [...(document.querySelector(s)?.querySelectorAll("button") ?? [])].some((b) => b.textContent === "确认面交预约"), {}, appointmentSelector);
    await seller.$eval(appointmentSelector, (c) => [...c.querySelectorAll("button")].find((b) => b.textContent === "确认面交预约").click());
    await buyer.waitForFunction((s) => document.querySelector(s)?.textContent.includes("已确认"), { timeout: 15000 }, appointmentSelector);
    assert.equal((await request(buyer, "GET", `/api/orders/${accepted.orderId}/appointment`)).body.status, "CONFIRMED");
    await seller.$eval(appointmentSelector, (c) => [...c.querySelectorAll("button")].find((b) => b.textContent === "取消面交预约").click());
    await buyer.waitForFunction((s) => document.querySelector(s)?.textContent.includes("已取消"), { timeout: 15000 }, appointmentSelector);
    assert.equal((await request(buyer, "GET", `/api/orders/${accepted.orderId}/appointment`)).body.status, "CANCELLED");
    assert.equal((await request(buyer, "GET", `/api/my/orders?tab=buy`)).body.orders.find((o) => o.id === accepted.orderId).status.code, "PAID");
    assert.equal((await scrollWidth(buyer)).doc, 375);
    assert.equal((await scrollWidth(seller)).doc, 375);
  } finally {
    if (ruleId) await request(admin, "DELETE", `/api/admin/moderation/words/${ruleId}`);
    await Promise.all([buyer.close(), seller.close(), admin.close(), outsider.close()]);
  }
});

test("B4：双盲评价、私密举报证据、处罚与申诉补偿（375px真实界面）", async () => {
  const buyer = await newPage(375, 812), seller = await newPage(375, 812), admin = await newPage(375, 812), visitor = await newPage(375, 812);
  const stamp = Date.now(), buyerText = `买家交易评价${stamp}`, sellerText = `卖家交易评价${stamp}`;
  const request = (page, method, path, body) => page.evaluate(async ({ method, path, body }) => {
    const csrf = method === "GET" ? null : await (await fetch("/api/csrf")).json();
    const response = await fetch(path, { method, headers: { ...(body ? { "Content-Type": "application/json" } : {}), ...(csrf ? { [csrf.headerName]: csrf.token } : {}) }, body: body ? JSON.stringify(body) : undefined });
    const text = await response.text(); return { status: response.status, body: text ? JSON.parse(text) : null };
  }, { method, path, body });
  const click = (page, text) => page.evaluate((text) => [...document.querySelectorAll("button")].find((b) => b.textContent.trim() === text)?.click(), text);
  const findAdminCard = async (path, selector) => {
    await openAdmin(admin, path);
    while (!(await admin.$(selector))) {
      const response = admin.waitForResponse((r) => new URL(r.url()).pathname === `/api${path}` && r.request().method() === "GET");
      const next = await admin.evaluate(() => { const b = [...document.querySelectorAll("button")].find((b) => b.textContent === "下一页"); if (b && !b.disabled) { b.click(); return true; } return false; });
      assert.ok(next, `真实管理界面必须找到 ${selector}`);
      await response;
      await admin.waitForFunction(() => !document.querySelector(".animate-pulse"));
    }
  };
  try {
    await login(buyer, BUYER); await login(seller, { username: "lisi", password: process.env.SEED_USER_PASSWORD ?? "User@123456" }); await login(admin, ADMIN);
    await visitor.goto(`${WEB}/`, { waitUntil: "load" });
    const sellerId = (await request(seller, "GET", "/api/auth/me")).body.id;
    const categories = (await request(seller, "GET", "/api/categories")).body;
    // Only setup uses authenticated API fixtures; all B4 mutations below use actual forms.
    const created = await seller.evaluate(async ({ categoryId, stamp }) => {
      const token = await (await fetch("/api/csrf")).json(); const form = new FormData();
      Object.entries({ title: `B4诚信交易${stamp}`, description: "保存良好的校园教材", price: "19", categoryId, condition: "GOOD", draft: "false" }).forEach(([k, v]) => form.set(k, String(v)));
      form.append("images", new File([Uint8Array.from(atob("iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAIAAACQkWg2AAAAFklEQVR4nGPwd3tKEmIY1TCqYfhqAABe7noQUrS/JQAAAABJRU5ErkJggg=="), (c) => c.charCodeAt(0))], "b4.png", { type: "image/png" }));
      const r = await fetch("/api/items", { method: "POST", headers: { [token.headerName]: token.token }, body: form }); return { status: r.status, body: await r.json() };
    }, { categoryId: categories[0].id, stamp });
    assert.ok(created.status >= 200 && created.status < 300); const itemId = created.body.id;
    assert.equal((await request(admin, "POST", `/api/admin/items/${itemId}/approve`)).status, 200);
    const points = (await request(buyer, "GET", "/api/meetup-points")).body;
    const order = await request(buyer, "POST", `/api/items/${itemId}/orders`, { meetupPointId: points.find((p) => p.enabled).id });
    assert.ok(order.status >= 200 && order.status < 300); const orderId = order.body.id;
    assert.equal((await request(buyer, "POST", `/api/orders/${orderId}/pay`)).body.succeeded, true);
    assert.equal((await request(buyer, "POST", `/api/orders/${orderId}/confirm`)).status, 200);

    await buyer.goto(`${WEB}/my/orders`, { waitUntil: "load" });
    await buyer.waitForSelector(`a[href="/orders/${orderId}/review"]`); await buyer.click(`a[href="/orders/${orderId}/review"]`);
    await buyer.waitForSelector('textarea[aria-label="评价内容"]'); await buyer.select('select[aria-label="评分"]', "4");
    await buyer.type('input[aria-label="评价标签"]', "准时,友善"); await buyer.type('textarea[aria-label="评价内容"]', buyerText); await click(buyer, "提交评价");
    await buyer.waitForFunction(() => document.body.innerText.includes("评价已提交，不可修改"));
    await seller.goto(`${WEB}/orders/${orderId}/review`, { waitUntil: "load" }); await seller.waitForSelector('textarea[aria-label="评价内容"]');
    assert.equal(await seller.evaluate((text) => document.body.innerText.includes(text), buyerText), false);
    assert.deepEqual((await request(seller, "GET", `/api/orders/${orderId}/reviews`)).body, [], "对方不能提前读取评分、标签或内容");
    await visitor.goto(`${WEB}/users/${sellerId}`, { waitUntil: "load" }); await visitor.waitForSelector("[data-credit-score]");
    assert.equal(await visitor.evaluate((text) => document.body.innerText.includes(text), buyerText), false);
    assert.equal((await request(visitor, "GET", `/api/users/${sellerId}/reviews`)).body.some((r) => r.orderId === orderId), false);
    await seller.type('textarea[aria-label="评价内容"]', sellerText); await click(seller, "提交评价");
    await seller.waitForFunction((text) => document.body.innerText.includes(text), {}, buyerText);
    await click(buyer, "刷新评价"); await buyer.waitForFunction((text) => document.body.innerText.includes(text), {}, sellerText);
    const unlocked = (await request(buyer, "GET", `/api/orders/${orderId}/reviews`)).body;
    assert.equal(unlocked.length, 2); assert.equal(unlocked[0].visibleAt, unlocked[1].visibleAt);
    await visitor.reload({ waitUntil: "load" }); await visitor.waitForFunction((text) => document.body.innerText.includes(text), {}, buyerText);
    const baseline = Number(await visitor.$eval("[data-credit-score]", (el) => el.textContent));

    await buyer.goto(`${WEB}/items/${itemId}`, { waitUntil: "load" }); await buyer.waitForSelector(`a[href="/reports/new?targetType=ITEM&targetId=${itemId}"]`);
    await buyer.click(`a[href="/reports/new?targetType=ITEM&targetId=${itemId}"]`); await buyer.waitForSelector('textarea[aria-label="举报理由"]');
    await buyer.type('textarea[aria-label="举报理由"]', `与描述不符，提供凭据${stamp}`);
    await buyer.evaluate(() => {
      const bytes = Uint8Array.from(atob("iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAIAAACQkWg2AAAAFklEQVR4nGPwd3tKEmIY1TCqYfhqAABe7noQUrS/JQAAAABJRU5ErkJggg=="), (c) => c.charCodeAt(0));
      const transfer = new DataTransfer(); transfer.items.add(new File([bytes], "private-evidence.png", { type: "image/png" }));
      const input = document.querySelector('input[aria-label="私密图片证据"]'); input.files = transfer.files; input.dispatchEvent(new Event("change", { bubbles: true }));
    });
    const submitted = buyer.waitForResponse((r) => r.url().endsWith("/api/reports") && r.request().method() === "POST"); await click(buyer, "提交举报");
    const response = await submitted; assert.ok(response.ok()); const report = await response.json(); const reportSelector = `[data-report-id="${report.id}"]`;
    await buyer.waitForSelector(reportSelector); assert.ok(report.evidenceUrl.startsWith(`/api/reports/${report.id}/evidence`));
    const evidence = (page) => page.evaluate(async (url) => { const r = await fetch(url); return { status: r.status, cache: r.headers.get("cache-control"), bytes: r.ok ? [...new Uint8Array(await r.arrayBuffer())] : [] }; }, report.evidenceUrl);
    const ownedEvidence = await evidence(buyer); assert.equal(ownedEvidence.status, 200); assert.match(ownedEvidence.cache, /private/); assert.match(ownedEvidence.cache, /no-store/);
    assert.ok([401, 403, 404].includes((await evidence(visitor)).status), "匿名不可读取证据");
    assert.ok([403, 404].includes((await evidence(seller)).status), "待处理时被举报人不可读取证据");
    await findAdminCard("/admin/reports", reportSelector);
    assert.deepEqual((await evidence(admin)).bytes, ownedEvidence.bytes, "授权证据必须是原始字节");
    await admin.$eval(reportSelector, (el) => [...el.parentElement.querySelectorAll("button")].find((b) => b.textContent === "处理举报").click());
    await admin.select('select[aria-label="处罚措施"]', "CREDIT"); await admin.type('textarea[aria-label="处理说明"]', "证据核实，扣信用分，不改变已成交商品及支付"); await click(admin, "确认处理举报");
    await admin.waitForFunction((s) => !document.querySelector(s), {}, reportSelector);
    await visitor.reload({ waitUntil: "load" }); await visitor.waitForFunction((score) => Number(document.querySelector("[data-credit-score]")?.textContent) === score, {}, baseline - 10);
    await seller.goto(`${WEB}/my/reports`, { waitUntil: "load" }); await seller.waitForSelector('[role="tab"]'); await seller.click('[role="tab"]:nth-child(2)'); await seller.waitForSelector(reportSelector);
    assert.deepEqual((await evidence(seller)).bytes, ownedEvidence.bytes, "处罚后被举报人可核对私密证据");
    await click(seller, "提交申诉"); await seller.type('textarea[aria-label="申诉理由"]', `补充交易说明，申请复核${stamp}`);
    const appealed = seller.waitForResponse((r) => r.url().endsWith(`/api/reports/${report.id}/appeals`) && r.request().method() === "POST"); await click(seller, "确认提交申诉");
    const appealResponse = await appealed; assert.ok(appealResponse.ok()); const appeal = await appealResponse.json();
    await findAdminCard("/admin/appeals", `[data-appeal-id="${appeal.id}"]`);
    await admin.$eval(`[data-appeal-id="${appeal.id}"]`, (el) => [...el.parentElement.querySelectorAll("button")].find((b) => b.textContent === "处理申诉").click());
    await admin.type('textarea[aria-label="申诉处理说明"]', "复核补充证据，通过申诉并补偿信用"); await click(admin, "确认处理申诉");
    await admin.waitForFunction((id) => !document.querySelector(`[data-appeal-id="${id}"]`), {}, appeal.id);
    await visitor.reload({ waitUntil: "load" }); await visitor.waitForFunction((score) => Number(document.querySelector("[data-credit-score]")?.textContent) === score, {}, baseline);
    const credits = (await request(visitor, "GET", `/api/users/${sellerId}/credit`)).body.events;
    assert.ok(credits.some((e) => e.reasonCode === "REPORT_VIOLATION" && e.refId === report.id && e.delta === -10));
    assert.ok(credits.some((e) => e.reasonCode === "APPEAL_RESTORE" && e.refId === appeal.id && e.delta === 10));
    assert.ok([401, 403, 404].includes((await evidence(visitor)).status), "申诉通过也不公开证据");
    for (const page of [buyer, seller, admin, visitor]) assert.equal((await scrollWidth(page)).doc, 375);
  } finally { await Promise.all([buyer.close(), seller.close(), admin.close(), visitor.close()]); }
});

test("B6：子角色隔离、拒绝审计、现有会话改权与批量部分成功", async () => {
  const admin = await newPage(375, 812), reviewer = await newPage(375, 812), support = await newPage(375, 812), seller = await newPage(), member = await newPage();
  const stamp = Date.now();
  const request = (page, method, path, body) => page.evaluate(async ({ method, path, body }) => {
    const csrf = method === "GET" ? null : await (await fetch("/api/csrf")).json();
    const response = await fetch(path, { method, headers: { ...(body === undefined ? {} : { "Content-Type": "application/json" }), ...(csrf ? { [csrf.headerName]: csrf.token } : {}) }, body: body === undefined ? undefined : JSON.stringify(body) });
    const text = await response.text(); return { status: response.status, body: text ? JSON.parse(text) : null };
  }, { method, path, body });
  const click = (page, text) => page.evaluate((text) => { const button = [...document.querySelectorAll("button")].find((b) => b.textContent.trim() === text); if (!button) throw new Error(`缺少按钮 ${text}`); button.click(); }, text);
  let promotedId;
  try {
    await login(admin, ADMIN);
    await login(reviewer, { username: "reviewer", password: ADMIN.password });
    await login(support, { username: "support", password: ADMIN.password });
    await login(seller, { username: "lisi", password: BUYER.password });
    const reviewerMe = (await request(reviewer, "GET", "/api/auth/me")).body;
    assert.equal(reviewerMe.adminRole, "REVIEWER");
    assert.deepEqual([...reviewerMe.adminPermissions].sort(), ["DASHBOARD", "REVIEW"]);
    await openAdmin(reviewer, "/admin/moderation");
    assert.equal(await reviewer.$('input[aria-label="规则词"]'), null);
    assert.match(await reviewer.$eval("main", (el) => el.textContent), /仅可查看规则/);
    assert.equal(await reviewer.$('nav a[href="/admin/categories"]'), null);
    await openAdmin(reviewer, "/admin/categories");
    assert.match(await reviewer.$eval('[role="alert"]', (el) => el.textContent), /无权访问/);
    const denied = await request(reviewer, "POST", "/api/admin/categories", { name: `不应创建${stamp}`, sortOrder: 0 });
    assert.equal(denied.status, 403);
    const audit = (await request(admin, "GET", `/api/admin/audit?operatorId=${reviewerMe.id}&action=ADMIN_ACCESS_DENIED`)).body;
    assert.ok(audit.content.some((row) => row.detail.includes("POST") && row.detail.includes("/api/admin/categories")));
    assert.ok(!(await request(admin, "GET", "/api/categories")).body.some((row) => row.name === `不应创建${stamp}`));
    await openAdmin(admin, "/admin/audit");
    await admin.type('[aria-label="操作人 ID"]', String(reviewerMe.id));
    await admin.type('[aria-label="动作（精确匹配）"]', "ADMIN_ACCESS_DENIED");
    const filtered = admin.waitForResponse((r) => r.url().includes("operatorId=") && r.url().includes("ADMIN_ACCESS_DENIED"));
    await click(admin, "筛选审计"); assert.equal((await filtered).status(), 200);
    await admin.waitForFunction(() => document.querySelector("tbody")?.textContent.includes("ADMIN_ACCESS_DENIED"));
    await openAdmin(support, "/admin/reports");
    assert.match(await support.$eval("h1", (el) => el.textContent), /举报处理/);
    await openAdmin(support, "/admin/moderation");
    assert.match(await support.$eval('[role="alert"]', (el) => el.textContent), /无权访问/);
    assert.equal((await request(support, "GET", "/api/admin/moderation/queue")).status, 403);
    assert.equal((await request(reviewer, "GET", "/api/admin/reports")).status, 403);

    // Register a real ordinary user, then promote through the existing-user UI without replacing its cookie.
    // Do not bootstrap on the listing: visible cards concurrently acquire anonymous CSRF sessions.
    // Wait for SessionProvider's initial /auth/me to settle before obtaining the registration token.
    await member.goto(`${WEB}/register`, { waitUntil: "load" });
    await member.waitForSelector('header a[href="/login"]', { visible: true });
    const credentials = { username: `b6${stamp}`, password: "User@123456" };
    const registered = await request(member, "POST", "/api/auth/register", { ...credentials, nickname: "B6会话用户", contact: null });
    assert.ok(registered.status >= 200 && registered.status < 300, `B6 registration failed: HTTP ${registered.status}; body=${JSON.stringify(registered.body)}`);
    await login(member, credentials);
    promotedId = (await request(member, "GET", "/api/auth/me")).body.id;
    await openAdmin(admin, "/admin/users");
    await admin.evaluate((username) => { const row = [...document.querySelectorAll("tbody tr")].find((r) => r.textContent.includes(username)); [...row.querySelectorAll("button")].find((b) => b.textContent === "设置管理角色").click(); }, credentials.username);
    await admin.waitForSelector('[aria-label="管理角色"]');
    await admin.select('[aria-label="管理角色"]', "REVIEWER");
    await click(admin, "保存管理角色");
    await admin.waitForFunction(() => !document.querySelector('[aria-label="管理角色"]'));
    assert.equal((await request(member, "GET", "/api/auth/me")).body.adminRole, "REVIEWER");
    await openAdmin(member, "/admin/moderation");
    assert.equal((await request(admin, "PUT", `/api/admin/users/${promotedId}/admin-role`, { adminRole: "SUPPORT" })).status, 200);
    // A stale mounted reviewer page gets a real 403, refreshes Me, and shows the denial instead of remaining blank.
    await member.select('[aria-label="审核状态"]', "APPROVED");
    await member.waitForFunction(() => document.querySelector("main")?.textContent.includes("无权访问"));
    assert.equal((await request(member, "GET", "/api/auth/me")).body.adminRole, "SUPPORT");

    // Real image-backed pending listings: select both, let another reviewer handle one, then submit the stale selection.
    const categories = (await request(seller, "GET", "/api/categories")).body;
    const ids = await seller.evaluate(async ({ categoryId, stamp }) => {
      const ids = []; const csrf = await (await fetch("/api/csrf")).json();
      for (let i = 0; i < 2; i++) {
        const form = new FormData();
        Object.entries({ title: `B6批量${stamp}-${i}`, description: "保存良好的教材", price: "18", categoryId, condition: "GOOD", draft: "false" }).forEach(([k, v]) => form.set(k, String(v)));
        form.append("images", new File([Uint8Array.from(atob("iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAIAAACQkWg2AAAAFklEQVR4nGPwd3tKEmIY1TCqYfhqAABe7noQUrS/JQAAAABJRU5ErkJggg=="), (c) => c.charCodeAt(0))], "b6.png", { type: "image/png" }));
        const response = await fetch("/api/items", { method: "POST", headers: { [csrf.headerName]: csrf.token }, body: form });
        if (!response.ok) throw new Error(await response.text()); ids.push((await response.json()).id);
      }
      return ids;
    }, { categoryId: categories[0].id, stamp });
    await openAdmin(reviewer, "/admin/items");
    for (const id of [...ids].reverse()) {
      while (!(await reviewer.$(`[aria-label="选择商品 ${id}"]`))) {
        const response = reviewer.waitForResponse((r) => r.url().includes("/api/admin/items/pending?page="));
        await click(reviewer, "下一页"); await response;
        await reviewer.waitForFunction(() => !document.querySelector(".animate-pulse"));
      }
      await reviewer.click(`[aria-label="选择商品 ${id}"]`);
    }
    assert.equal((await request(admin, "POST", `/api/admin/items/${ids[0]}/approve`)).status, 200);
    await click(reviewer, "批量通过");
    await reviewer.waitForFunction(() => document.querySelector("main")?.textContent.includes("成功 1 件，失败 1 件"));
    assert.match(await reviewer.$eval("main", (el) => el.textContent), new RegExp(`#${ids[1]}：审核通过`));
    for (const id of ids) assert.equal((await request(seller, "GET", `/api/items/${id}`)).body.status.code, "ON_SALE");
    const pendingQueue = (await request(reviewer, "GET", "/api/admin/moderation/queue?status=PENDING")).body;
    assert.ok(!pendingQueue.content.some((row) => row.targetType === "ITEM" && ids.includes(row.targetId)));
    const report = await member.evaluate(async (targetId) => {
      const csrf = await (await fetch("/api/csrf")).json(); const form = new FormData();
      form.set("targetType", "ITEM"); form.set("targetId", String(targetId)); form.set("reason", "B6私密举报详情核对");
      form.append("evidence", new File([Uint8Array.from(atob("iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAIAAACQkWg2AAAAFklEQVR4nGPwd3tKEmIY1TCqYfhqAABe7noQUrS/JQAAAABJRU5ErkJggg=="), (c) => c.charCodeAt(0))], "b6-evidence.png", { type: "image/png" }));
      const response = await fetch("/api/reports", { method: "POST", headers: { [csrf.headerName]: csrf.token }, body: form });
      if (!response.ok) throw new Error(await response.text()); return response.json();
    }, ids[1]);
    assert.equal((await request(reviewer, "GET", `/api/reports/${report.id}`)).status, 403);
    assert.equal(await reviewer.evaluate(async (url) => (await fetch(url)).status, report.evidenceUrl), 403);
    await openAdmin(support, "/admin/reports");
    while (!(await support.$(`[data-report-id="${report.id}"]`))) {
      const response = support.waitForResponse((r) => r.url().includes("/api/admin/reports?page="));
      await click(support, "下一页"); await response;
      await support.waitForFunction(() => !document.querySelector(".animate-pulse"));
    }
    await support.$eval(`[data-report-id="${report.id}"]`, (el) => [...el.parentElement.querySelectorAll("button")].find((b) => b.textContent === "查看举报详情").click());
    await support.waitForSelector('section[aria-label="举报详情"]');
    assert.match(await support.$eval('section[aria-label="举报详情"]', (el) => el.textContent), /B6私密举报详情核对/);
    assert.equal(await support.evaluate(async (url) => (await fetch(url)).status, report.evidenceUrl), 200);
    await click(support, "关闭详情");
    for (const page of [admin, reviewer, support]) assert.equal((await scrollWidth(page)).doc, 375);
  } finally {
    if (promotedId) await request(admin, "PUT", `/api/admin/users/${promotedId}/admin-role`, { adminRole: "NONE" });
    await Promise.all([admin, reviewer, support, seller, member].map((page) => page.close()));
  }
});

test("B7：可见曝光→详情→下单→付款、真实统计与审核分位数、SUPER 权限", async () => {
  const buyer = await newPage(), seller = await newPage(), admin = await newPage(), reviewer = await newPage(), support = await newPage(), visitor = await newPage();
  const title = `B7运营${Date.now()}`;
  const request = (page, method, path, body) => page.evaluate(async ({ method, path, body }) => {
    const token = method === "GET" ? null : await (await fetch("/api/csrf")).json();
    const response = await fetch(path, { method, headers: { ...(body === undefined ? {} : { "Content-Type": "application/json" }), ...(token ? { [token.headerName]: token.token } : {}) }, body: body === undefined ? undefined : JSON.stringify(body) });
    const text = await response.text(); return { status: response.status, body: text ? JSON.parse(text) : null };
  }, { method, path, body });
  const click = (page, text) => page.evaluate((text) => { const button = [...document.querySelectorAll("button")].find((b) => b.textContent.trim() === text); if (!button) throw new Error(`缺少按钮 ${text}`); button.click(); }, text);
  try {
    await login(admin, ADMIN); await login(buyer, BUYER);
    await login(seller, { username: "lisi", password: BUYER.password });
    const categories = (await request(seller, "GET", "/api/categories")).body;
    const itemId = await seller.evaluate(async ({ title, categoryId }) => {
      const token = await (await fetch("/api/csrf")).json(); const form = new FormData();
      Object.entries({ title, categoryId, description: "校园闲置教材，保存良好", price: "19", condition: "GOOD", draft: "false" }).forEach(([k, v]) => form.set(k, String(v)));
      form.append("images", new File([Uint8Array.from(atob("iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAIAAACQkWg2AAAAFklEQVR4nGPwd3tKEmIY1TCqYfhqAABe7noQUrS/JQAAAABJRU5ErkJggg=="), (c) => c.charCodeAt(0))], "b7.png", { type: "image/png" }));
      const response = await fetch("/api/items", { method: "POST", headers: { [token.headerName]: token.token }, body: form });
      if (!response.ok) throw new Error(await response.text()); return (await response.json()).id;
    }, { title, categoryId: categories[0].id });
    assert.equal((await request(admin, "POST", `/api/admin/items/${itemId}/approve`)).status, 200);
    const endpoint = `/api/admin/operations?itemId=${itemId}`;
    const initial = (await request(admin, "GET", endpoint)).body;
    assert.equal(initial.enabled, true, "B7 browser suite requires ANALYTICS_ENABLED=true");
    assert.deepEqual(initial.totals, { browse: 0, detail: 0, order: 0, payment: 0 });
    const exposure = (event) => buyer.waitForResponse((r) => r.url().endsWith("/api/analytics/events") && r.request().postData() === JSON.stringify({ event, itemId }));
    const browsed = exposure("item.browse");
    await buyer.goto(`${WEB}/?q=${encodeURIComponent(title)}`, { waitUntil: "load" });
    await buyer.waitForSelector(`a[href="/items/${itemId}"]`);
    await buyer.$eval(`a[href="/items/${itemId}"]`, (a) => a.scrollIntoView());
    assert.equal((await browsed).status(), 204);
    assert.equal((await request(admin, "GET", endpoint)).body.totals.detail, 0, "Link prefetch must not record detail views");
    const detailed = exposure("item.detail");
    await buyer.click(`a[href="/items/${itemId}"]`);
    assert.equal((await detailed).status(), 204);
    await buyer.waitForFunction(() => document.querySelector("main select")?.options.length > 1);
    await buyer.select("main select", await buyer.$eval("main select", (s) => s.options[1].value));
    await click(buyer, "立即购买"); await buyer.waitForSelector('[role="dialog"]');
    const ordered = buyer.waitForResponse((r) => r.url().endsWith(`/api/items/${itemId}/orders`) && r.request().method() === "POST");
    await click(buyer, "确认下单"); const order = await (await ordered).json();
    await buyer.waitForFunction(() => location.pathname === "/my/orders");
    await buyer.waitForFunction((title) => [...document.querySelectorAll("main a")].some((a) => a.textContent === title), {}, title);
    const paid = buyer.waitForResponse((r) => r.url().endsWith(`/api/orders/${order.id}/pay`));
    await buyer.evaluate((title) => {
      const link = [...document.querySelectorAll("main a")].find((a) => a.textContent === title);
      let card = link;
      while (card && ![...card.querySelectorAll("button")].some((b) => b.textContent === "模拟支付")) card = card.parentElement;
      const button = [...card.querySelectorAll("button")].find((b) => b.textContent === "模拟支付"); button.click();
    }, title);
    assert.equal((await (await paid).json()).succeeded, true);
    assert.equal((await request(buyer, "POST", `/api/orders/${order.id}/pay`)).status, 409, "已付款订单不能再次从订单入口付款，埋点不得重复");
    const report = (await request(admin, "GET", endpoint)).body;
    assert.deepEqual(report.totals, { browse: 1, detail: 1, order: 1, payment: 1 });
    assert.equal(report.items.length, 1); assert.equal(report.items[0].itemId, itemId);
    for (const key of ["browse", "detail", "order", "payment"]) assert.equal(report.items[0][key], 1);
    assert.ok(report.review.count >= 1); assert.ok(Number.isFinite(report.review.p50Seconds));
    assert.ok(report.review.p50Seconds >= 0); assert.ok(report.review.p90Seconds >= report.review.p50Seconds);
    const durations = [];
    for (const status of ["APPROVED", "REJECTED"]) {
      for (let page = 0; ; page++) {
        const rows = (await request(admin, "GET", `/api/admin/moderation/queue?status=${status}&page=${page}`)).body;
        for (const row of rows.content.filter((r) => r.itemId === itemId)) durations.push((Date.parse(row.reviewedAt) - Date.parse(row.createdAt)) / 1000);
        if (page + 1 >= rows.totalPages) break;
      }
    }
    durations.sort((a, b) => a - b);
    const quantile = (p) => { const position = (durations.length - 1) * p; const low = Math.floor(position); return durations[low] + (durations[Math.ceil(position)] - durations[low]) * (position - low); };
    assert.equal(report.review.count, durations.length);
    assert.ok(Math.abs(report.review.p50Seconds - quantile(0.5)) < 0.002, "P50 must match actual review timestamps");
    assert.ok(Math.abs(report.review.p90Seconds - quantile(0.9)) < 0.002, "P90 must match actual review timestamps");
    assert.equal(report.notifications.inApp, true); assert.equal(report.notifications.email, false); assert.equal(report.notifications.sms, false);
    await openAdmin(admin, "/admin/operations");
    assert.ok(await admin.$('nav a[href="/admin/operations"]'));
    await admin.type('[aria-label="商品 ID"]', String(itemId));
    const filtered = admin.waitForResponse((r) => r.url().includes(`/api/admin/operations?itemId=${itemId}`));
    await click(admin, "查询统计"); assert.deepEqual((await (await filtered).json()).totals, report.totals);
    await admin.waitForFunction(() => document.querySelector('[data-testid="operations-payment"]')?.textContent === "1");
    for (const key of ["browse", "detail", "order", "payment"]) assert.equal(await admin.$eval(`[data-testid="operations-${key}"]`, (e) => e.textContent), "1");
    const formatted = (n) => `${n.toLocaleString("zh-CN", { maximumFractionDigits: 2 })} 秒`;
    assert.equal(await admin.$eval('[data-testid="review-p50"]', (e) => e.textContent), formatted(report.review.p50Seconds));
    assert.equal(await admin.$eval('[data-testid="review-p90"]', (e) => e.textContent), formatted(report.review.p90Seconds));
    assert.match(await admin.$eval("main", (e) => e.textContent), /最多显示前 100/);
    // Empty filters must use null quantiles, not invented zero-second review results.
    const empty = (await request(admin, "GET", `${endpoint}&from=2000-01-01T00:00:00&to=2000-01-02T00:00:00`)).body;
    assert.deepEqual(empty.totals, { browse: 0, detail: 0, order: 0, payment: 0 });
    assert.deepEqual(empty.review, { count: 0, p50Seconds: null, p90Seconds: null });
    assert.equal((await request(buyer, "GET", endpoint)).status, 403);
    await visitor.goto(`${WEB}/`, { waitUntil: "load" });
    assert.equal((await request(visitor, "GET", endpoint)).status, 401);
    for (const [page, username] of [[reviewer, "reviewer"], [support, "support"]]) {
      await login(page, { username, password: ADMIN.password });
      assert.equal((await request(page, "GET", endpoint)).status, 403);
      await openAdmin(page, "/admin/operations");
      assert.match(await page.$eval('[role="alert"]', (e) => e.textContent), /无权访问/);
      assert.equal(await page.$('nav a[href="/admin/operations"]'), null);
    }
  } finally { await Promise.all([buyer, seller, admin, reviewer, support, visitor].map((page) => page.close())); }
});
