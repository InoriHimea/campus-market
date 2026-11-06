# 校园二手物品交易平台

毕业设计作品，对应论文《基于SpringBoot的校园二手物品交易平台的设计与实现》。支付为模拟实现，不产生真实扣款；演示数据与商品图片均为程序生成。

## 特色设计

- **校内面交**：下单必须选择管理员维护的校内面交点；付款后买家生成 6 位一次性核销码，当面出示，卖家输入核销即完成交易。库里只存带服务端密钥的 HMAC，每个码最多错误 5 次，之后锁定（买家可重新生成新码，或直接确认收货）。
- **担保账本**：付款先进入担保户，交易完成才放款给卖家，卖家无法如约面交时可退款。账本是复式记账：每笔账务的分录之和必须为 0，分录只追加不可改删，同一订单同类账务至多一笔——这三条由数据库约束与触发器强制，而不只靠应用代码。账本记录的是系统内资金流向，渠道是模拟的，不是真实清算。
- **已付款订单的三条出路互斥**：买家确认收货、卖家核销、卖家退款都是对 `status='PAID'` 的条件更新，同一订单只有一条能成功，订单、商品与账本分录在同一事务内。

## 前端

前后端分离：`web/` 是 Next.js 16（App Router）工程，通过同源 rewrites 把 `/api`、`/uploads` 转给 Spring Boot，浏览器只面对一个源，因此继续使用 HttpOnly 会话 Cookie 与 CSRF 令牌，不使用 JWT 或 localStorage 存令牌。中间件为每个请求生成 nonce 并下发严格 CSP（无 `unsafe-inline`、无 `unsafe-eval`），所以页面里不用内联 `style`；动态尺寸一律用 SVG 属性或 Tailwind 类。后端不再输出 Thymeleaf 页面，控制器均为 REST。

- **内容宽度**：顶栏与侧栏的宽度开关可在“标准宽度”（内容约 1152px 居中，适合阅读行宽）与“宽屏”（占满可视宽度，适合看表格）之间切换，选择存在 localStorage，刷新后保持。
- **窄屏**：768px 以下，管理端侧栏改为抽屉；带 `data-stack` 属性的表格把每条记录折成一张小卡片（单元格标题来自 `data-label`），不必横向滚动，也不会裁掉右侧操作按钮。
- **标志**：`components/Logo.tsx` 是内联 SVG——两段首尾相接的圆弧加缺口箭头表示流转，中心价签对应面交成交；`app/icon.svg` 作为 favicon，同一份几何在顶栏、侧栏与登录页复用。

前端运行（需 Node 20+）：

```
cd web && npm install
BACKEND_URL=http://127.0.0.1:8088 npm run build && BACKEND_URL=http://127.0.0.1:8088 npm run start
```

浏览器打开 `http://127.0.0.1:3000`（8088 只有接口与图片）。

### 前端端到端测试

`web/e2e/ui.test.mjs` 共 9 个用例，用真实 Chromium 打开真实页面、打真实后端与数据库，断言的是用户可见结果（是否横向溢出、表格是否折成卡片、抽屉能否打开、宽度偏好是否持久、禁用账号是否生效、会话未返回时的提示）。它补的是单元测试与类型检查覆盖不到的一类缺陷：排版在特定视口下才坏。

前置：后端与前端都在运行，库里有演示数据。然后：

```
cd web
CHROME_PATH=/path/to/chrome npm run e2e
```

Chromium 路径依次尝试 `CHROME_PATH`、omp 的 puppeteer 缓存、`/usr/bin/chromium`、`/usr/bin/google-chrome`。用例之间互相独立（各自一个浏览器上下文），危险操作类用例结束会把数据还原。**注意不要并发运行两份**：它们共用同一个数据库，会互相干扰。

## 外部接口（模拟）

需求文档涉及的校园身份校验、验证码、内容预审、图片处理、即时消息、埋点都依赖第三方服务，本系统**一个都不接**。这些能力收敛在独立模块 `integration`：端口接口 + 确定性模拟实现，业务代码只注入端口，换真实实现只改 `app` 的 `IntegrationConfig`。与 `payment` 处理支付渠道的方式一致。

模拟实现有三条纪律，并且都有测试约束：

1. **确定性**：同样输入永远同样输出（验证码、判定由输入派生，不用随机数、不依赖当前时间）。
2. **可解释**：结果里带 `simulated=true` 与判定依据，调用方与测试都能看出这是模拟的、为什么是这个结论。
3. **不假装成功**：需要真实模型或凭据的能力（图片内容识别、压缩去 EXIF、真实发信）要么按规则给出可验证判定，要么明确拒绝或标注"未实现"，不返回看起来成功、实际什么也没做的结果。

| 能力 | 模拟实现 | 明确不做 |
| --- | --- | --- |
| 校园身份校验 | 示例域名清单 + 8–12 位学号规则 | 不做真实校验 |
| 验证码 | 6 位码确定性派生并返回，一次性、60 秒、5 次上限 | 不发邮件短信 |
| 内容预审 | 敏感词（拦截/转人工）、外链、二维码特征 | 不做图片识别，图片一律转人工 |
| 图片处理 | 按文件头认格式与尺寸 | 不压缩、不去 EXIF、不加水印 |
| 即时消息 | 内存队列，seq 单调、每 topic 有界 | 不建长连接、不持久化 |
| 埋点 | 内存计数，属性值 ≤64 字符 | 不持久化、不收自由文本 |

管理端有探针页 `/admin/integration`（仅管理员）：列出六个能力的当前实现与真实接入状态、现场校验邮箱/学号、现场预审文本、检查图片格式。页面上每个结论都来自接口，不写死。

## 环境

- JDK 21（编译目标 21）、Maven 3.9
- PostgreSQL（开发验证用 18.4）

## 运行

1. 建库：`createdb campus_market`
2. 打包：`mvn -DskipTests package`
3. 启动（表结构由 Flyway 在启动时自动创建，无需手工建表）：

```
DB_URL=jdbc:postgresql://127.0.0.1:5432/campus_market \
DB_USER=postgres DB_PASSWORD=你的口令 \
java -jar target/campus-market-1.0.0.jar
```

浏览器打开 `http://127.0.0.1:8088`。首次启动用户表为空时会写入演示数据（管理员 `admin`、演示用户 `zhangsan` / `lisi` / `wangwu`），口令由 `SEED_ADMIN_PASSWORD`、`SEED_USER_PASSWORD` 指定，默认值见 `application.properties`，仅供本机演示，**不要用于任何对外环境**。设置 `SEED_ENABLED=false` 可关闭演示数据。

## 配置（环境变量）

| 变量 | 默认值 | 说明 |
|---|---|---|
| `SERVER_PORT` | 8088 | 监听端口（只绑定 127.0.0.1） |
| `DB_URL` / `DB_USER` / `DB_PASSWORD` | 本机 5432 / postgres / 空 | 数据库连接 |
| `UPLOAD_DIR` | `./uploads` | 商品图片目录 |
| `SEED_ENABLED` | true | 是否写入演示数据 |
| `ORDER_PAYMENT_TIMEOUT` | 30m | 待付款订单超时时长 |
| `ORDER_EXPIRE_SCAN_INTERVAL` | 1m | 超时扫描间隔 |
| `LOGIN_MAX_FAILURES` | 5 | 同一用户名连续失败上限 |
| `LOGIN_LOCK_DURATION` | 10m | 锁定时长 |
| `VERIFY_SECRET` | 仅供演示的占位值 | 核销码 HMAC 密钥，**对外环境必须覆盖** |
| `VERIFY_MAX_FAILURES` | 5 | 每个核销码允许的错误次数 |

健康检查：`GET /actuator/health`，只返回整体状态。

## 测试

测试连接**真实的 PostgreSQL**（不是内存库），每个用例前会清空业务表，所以必须使用独立的测试库，不要指向运行库：

```
createdb campus_market_test
TEST_DB_URL=jdbc:postgresql://127.0.0.1:5432/campus_market_test \
TEST_DB_USER=postgres TEST_DB_PASSWORD=你的口令 mvn test
```

迁移升级测试（`MigrationUpgradeTest`）会在同一实例上创建并删除临时库 `campus_market_upgrade_tmp`，所以连接账号需要建库权限。

## 数据库迁移

迁移脚本在 `src/main/resources/db/migration/`，文件名 `V<版本>__说明.sql`。**已发布的脚本不得修改**（Flyway 会用校验和发现改动并拒绝启动），变更一律新增版本。此前用旧 `schema.sql` 建过表的库，需以基线方式接入：`spring.flyway.baseline-on-migrate=true` 且 `spring.flyway.baseline-version=1`。

## 已知限制

- 只有 HTTP，没有 HTTPS；没有 Dockerfile（开发机无容器环境，无法验证）。
- Flyway 11.7.2 启动时会警告 PostgreSQL 18.4 比它所测试的版本新（最新受支持为 17）；迁移在 18.4 与 18.6 上实测可用，但不等于官方支持。
- 定时扫描只在单实例上验证过。
- 迁移自带的 4 个面交点是通用示例地点，上线前须在管理后台改成本校实际地点。
- 测试需要 JVM 时区为 Asia/Shanghai（pom 的 surefire 已设置）；应用本身按 `spring.jpa.properties.hibernate.jdbc.time_zone` 固定时区。
- 绘制种子商品占位图需要系统字体（Linux 上要装 fontconfig 与任一字体）；关闭种子数据（`SEED_ENABLED=false`）则不需要。
