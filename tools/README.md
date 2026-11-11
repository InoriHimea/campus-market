# 演示账号交互初始化与重置

仅用于演示工作区，不接入OpenBao。先停止本项目Java应用以使旧内存会话失效；不要停止数据库或清库。

在部署机交互终端中，于仓库根目录执行：

```bash
bash tools/demo-accounts.sh admin
```

按提示输入STOPPED，然后两次输入新密码（隐藏输入；至少12字符，UTF-8最多72字节）。密码不进入命令参数、文件或日志；数据库仅保存BCrypt哈希。完成后用原部署环境重启应用。

允许用户名：admin、reviewer、support、zhangsan、lisi、wangwu、zhaoliu。不存在时分别创建超级管理员、审核员、客服或普通用户；zhaoliu新建默认禁用。已有用户只重置密码，保留角色、启用状态、校园认证与卖家资格。清除该用户名登录节流并同事务写入DEMO_PASSWORD_RESET审计。

数据库连接读取DB_URL、DB_USER、DB_PASSWORD；默认指向本工作区55433端口campus_market及postgres用户，不读取或打印凭据。需要数据库凭据时由已配置环境提供，不把密码写到命令行。Java取`$JAVA_HOME/bin/java`，未设置JAVA_HOME时用PATH中的java（需JDK 21）。

工具不伪造校园认证或卖家资格；登录后通过模拟校园认证、申请卖家、管理员审核完成演示准备。访问入口为前端3000端口。

验证：隔离schema中通过真实PTY输入一次性随机密码（未输出、未持久化），创建reviewer并确认REVIEWER角色、启用、BCrypt哈希、审计1条；测试schema随后删除。正式账号尚未重置，需要用户自己输入密码。
