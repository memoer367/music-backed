# 运行 / 发布说明

## 一、本地启动

在 IDEA 里点 Run 即可（默认 8080）。

如果报 `Port 8080 was already in use`：双击 **free-8080.cmd**，它会结束占用 8080 的进程，然后重新 Run。
（程序本身也做了兜底：8080 被占时会自动改用 8081 并打印提示，不会再启动失败。）

端口约定：

| 端口 | 用途 |
|---|---|
| 8080 | 你自己在 IDEA 里启动的实例（公网隧道固定转发到这个端口） |
| 8081 / 8082 | 临时验证用，用完立刻关 |

## 二、发布到公网（同学扫码/点链接就能用）

双击 **start-public.cmd**。它会：

1. 发现 8080 没程序就自己用 Maven 起一个后端（弹一个新窗口，别关）
2. 开 SSH 隧道把 8080 映射到公网
3. 把当前公网地址打印出来，同时写进 `public-url.txt`

隧道断了会 5 秒后自动重连；serveo 连不上时自动切到 localhost.run（临时地址）。

### 固定域名（只需设置一次）

目标是固定访问地址：**https://chenzhiwen-music.serveo.net**

1. 浏览器打开 `serveo-register.txt` 里那个链接（脚本运行时也会打印），用 Google / GitHub 登录一次，确认添加本机公钥
2. 关掉脚本窗口，重新双击 `start-public.cmd`
3. 之后地址就一直是 `https://chenzhiwen-music.serveo.net`，断线重连也不变

注意：

- 电脑要开着、不能睡眠，否则链接打不开
- serveo 免费版访客可能先看到一个 serveo 的提示页（Pro 才去掉）
- 关掉脚本窗口 = 停止对外发布

## 三、手动起后端（不想用 IDEA 时）

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-23'
& 'C:\Program Files\JetBrains\IntelliJ IDEA 2024.3.1.1\plugins\maven\lib\maven3\bin\mvn.cmd' -o spring-boot:run
```

## 四、数据库收尾（可选，需要 root）

`sql/optional_cleanup.sql`：重复唯一索引、死存储过程、有 bug 的触发器。一条都不执行也不影响功能。