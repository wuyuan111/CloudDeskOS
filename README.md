<p align="center">
  <img src="web/static/img/logo.svg" width="96" alt="CloudDeskOS">
</p>

<h1 align="center">CloudDeskOS</h1>

<p align="center">基于 Java Web 的网页虚拟桌面 —— 打开浏览器就是一台 Ubuntu</p>

<p align="center">
  <img alt="Java" src="https://img.shields.io/badge/Java-21-007396?logo=openjdk&logoColor=white">
  <img alt="Servlet" src="https://img.shields.io/badge/Servlet-4.0-6DB33F">
  <img alt="Tomcat" src="https://img.shields.io/badge/Tomcat-9.0.118-F8DC75?logo=apachetomcat&logoColor=black">
  <img alt="MySQL" src="https://img.shields.io/badge/MySQL-5.7-4479A1?logo=mysql&logoColor=white">
</p>

## 这是什么

一个跑在浏览器里的“操作系统”：登录后进入仿 Ubuntu 的桌面，能管理文件、打开终端敲命令、在终端里真编译真运行代码，甚至能用 Xshell 通过 SSH 连进来，看到同一份文件系统。

不依赖 Spring 等任何 Web 框架，后端纯 Servlet + JSP 手写，命令引擎、虚拟文件系统、连接池、JSON 序列化全部自己实现。适合作为 Java Web 课程设计，也适合用来理解“一个 shell 到底是怎么跑起来的”。

## 功能特性

**桌面环境**

- 仿 Ubuntu 20.04 的登录页（GRUB 启动菜单 → Plymouth 加载动画 → GDM 登录）
- 窗口系统：拖拽、最小化/最大化、层级管理、Dock 任务栏、右键菜单
- 壁纸与主题色、深浅色、无障碍面板、全局媒体音量
- 预置应用：文件管理器、记事本、终端、图片查看器、音乐/视频播放器、代码编辑器 ×4

**文件管理器**

- 新建、重命名、上传（单文件 200 MB）、下载、复制、移动、删除、回收站还原
- 目录树、收藏夹、搜索、按用户配额限制容量（默认 200 MB）
- 双击按扩展名分流：图片 → 查看器，音视频 → 播放器，文本/代码 → 编辑器

**自研 Shell（核心）**

- 206 条内建命令，覆盖 `ls/cd/cat/grep/sed/awk/tar/chmod/ps/kill/crontab/apt/systemctl/ufw/locate` 等
- 支持管道 `|`、重定向 `>` `>>` `<`、`;` `&&` `||`、通配符、`$变量`、heredoc、`.sh` 脚本
- Tab 补全、`↑↓` 历史、`alias`、`su`/`sudo` 身份切换、`cron`/`at` 定时任务
- 所有命令操作的是 MySQL 里的虚拟文件系统（`fsnode` 表），不碰宿主机磁盘

**在线编译运行**

- 终端与代码编辑器中可直接使用 `javac`/`java`/`python3`/`gcc`/`g++`，真实调用本机编译器
- 交互式运行：支持 stdin 输入、实时输出、60 秒超时强杀、256 KB 输出截断
- 关键词黑名单 + 反射链拦截 + 会话归属校验

**内嵌 SSH 服务**

- Apache MINA SSHD 内嵌于 Web 进程，监听 **2222** 端口
- 密码认证直连 `user` 表（与网页同账号），登录审计写入 `syslog`
- 自研行编辑器：光标移动、删除、历史、heredoc，UTF-8 与全角字符安全
- 与网页终端共用同一套命令引擎和文件系统

## 技术栈

| 层次 | 技术 |
|---|---|
| 运行环境 | JDK 21、Tomcat 9.0.118（Servlet 4.0）、MySQL 5.7 |
| 控制层 | Servlet 3.1 注解（`@WebServlet` / `@WebFilter` / `@WebListener`）、JSP |
| 业务层 | `UserService` / `FsService`，统一 DTO |
| 数据层 | JDBC + 自研简易连接池（`BaseDao`）、`PreparedStatement` 防注入 |
| 自研内核 | `shell` 包 12 个类：解析器、命令注册表、会话、虚拟文件系统 |
| 远程访问 | Apache MINA SSHD 2.12.1（`sshd-core` + `sshd-common`） |
| 前端 | 原生 HTML/CSS/JS 单页（无框架、无构建），SweetAlert2 + Remix Icon |
| 工程化 | `javac` 命令行编译 + `build.bat` / `deploy.bat` 脚本化部署 |

依赖只有 5 个 jar，全部位于 `web/WEB-INF/lib`：MySQL 驱动、MINA SSHD 核心与公共包、slf4j 门面与实现。

## 目录结构

```
CloudDeskOS/
├── src/
│   ├── dao/           数据访问（BaseDao、UserDao、FsNodeDao）
│   ├── service/       业务逻辑（用户、文件系统、配额、回收站）
│   ├── servlet/       控制层
│   │   ├── user/      登录注册、设置、权限过滤器、异常兜底
│   │   ├── fs/        文件列表、创建、上传、下载、内容读写、终端执行
│   │   └── dev/       代码运行会话（run_session）、脚本执行
│   ├── shell/         自研 Shell 内核（解析器 / 引擎 / 命令族 / SSH）
│   ├── dto/           传输对象
│   └── util/          JSON、MD5 加盐、上传路径解析
├── web/
│   ├── index.jsp      启动动画 + 登录页
│   ├── desktop.html   桌面主界面（单页应用）
│   ├── error.jsp      统一错误页
│   ├── static/        图标、字体、壁纸、示例媒体
│   └── WEB-INF/
│       ├── web.xml    编码、会话、错误页配置
│       ├── lib/       第三方 jar
│       └── uploads/   用户上传文件（运行期生成）
├── db/
│   ├── init.sql       建库建表脚本（破坏性，会重建全部表）
│   └── upgrade_shell.sql  在旧库上补 Shell 相关表结构
├── build.bat          编译 src → web/WEB-INF/classes
├── deploy.bat         编译 + 同步到 Tomcat + 重启
└── CloudDeskOS.iml    IDEA 模块配置（含 lib 依赖与输出目录）
```

## 快速开始

**环境要求**

- JDK 21
- Tomcat 9.x
- MySQL 5.7（Docker 亦可）
- gcc / g++（可选，C/C++ 演示需要）、Python、JDK 自带的 `javac`/`java`

**1. 准备数据库**

```powershell
docker start mysql57
Get-Content db/init.sql | docker exec -i mysql57 mysql -uroot -p123456 --default-character-set=utf8mb4
```

> `init.sql` 里含 `DROP DATABASE`，只用于全新初始化。连接参数在 `src/dao/BaseDao.java` 中修改。

**2. 编译并运行（两种方式）**

方式一，IDEA：直接打开本目录，已配好 web facet 与 lib；新建 Tomcat 9 运行配置，Deployment 选 `web` 目录，Context 设为 `/clouddesk`，启动即可。

方式二，命令行：

```powershell
build.bat      # 编译到 web/WEB-INF/classes
deploy.bat     # 编译 + 同步到 %CATALINA_HOME%/webapps/clouddesk + 重启 Tomcat
```

**3. 访问**

| 地址 | 说明 |
|---|---|
| http://localhost:8080/clouddesk/ | 入口（启动动画 → 登录页） |
| http://localhost:8080/clouddesk/desktop.html | 桌面（未登录会跳回登录页） |

**默认账号**

| 账号 | 密码 | 说明 |
|---|---|---|
| `admin` | `123456` | 管理员 |
| `coder01` | `123456` | 普通用户 |

口令仅为本地演示默认值，密码存储采用 MD5 加盐（`util/MD5Util`），生产环境请勿沿用。

## 设计要点

**虚拟文件系统**：`fsnode` 表用 `parent_id` 自引用维护目录树，`user_id=0` 是系统树，其余是每个用户的私有树；`/etc/passwd`、`/proc/*` 这类文件由 `synthContent()` 按需生成，不落库。所有命令、文件管理器、SSH 看到的是同一份数据。

**Shell 引擎**：命令行先由 `Parser` 拆分为管道段，再解析重定向、变量、通配符；`Engine` 维护“命令名 → 方法”的注册表（`Engine.reg`），执行时组装 `Ctx`（会话、stdin、stdout、stderr），最终把输出写回 HTTP 响应或 SSH 通道。网页终端与 SSH 共用同一入口。

**代码运行**：`RunSessionServlet` 用 `ProcessBuilder` 拉起真实编译器，编译期 15 秒超时、运行期 60 秒回收；输出由两个泵线程汇入 256 KB 上限的缓冲，前端每 280 ms 轮询，`input` 把一行按语言编码写入进程 stdin。

**错误与安全**：`LoginFilter` 统一鉴权（白名单 + 会话校验），`ErrorPageFilter` 兜住 `Throwable`，页面重定向到友好错误页、接口返回统一 JSON，堆栈只进服务端日志。

## 已知限制

- 命令引擎是“仿真实现”而非真实 Linux：`apt`、`systemctl`、`cron` 等基于数据库表模拟状态
- 代码运行未做容器级隔离，仅靠关键词黑名单与会话归属校验，不适合暴露到公网
- 前端为单页手写实现，代码编辑器无语法高亮与自动补全
- 上传文件存宿主机目录，未做分布式存储与断点续传