# 大学选课管理

实验 34 的三层应用。浏览器显示选课表单与记录，Java 服务运行在 Docker 容器里，数据存入课程 openGauss 6.0.2 虚拟机。

## 在本机启动

1. 启动可从 Docker 访问的 openGauss 6.0.2。课程虚拟机的默认地址为 `192.168.100.31:26000`。
2. 使用 openGauss 管理账号创建项目专用登录角色和数据库。下例中的口令占位符须替换为你自己的复杂口令。

```sql
CREATE USER codex_web_user WITH PASSWORD '<由部署者设置的口令>';
CREATE DATABASE codex_courseweb OWNER codex_web_user;
```

3. 将 `.env.example` 复制为 `.env`，设置 `LAB_DB_PASSWORD`。数据库地址、库名或角色名有变化时，同步修改 `LAB_DB_URL` 或 `LAB_DB_USER`。
4. 安装 JDK 17 或更新版本并启动 Docker。在项目目录打开 PowerShell，编译源码并从 Maven Central 下载支持 `jdbc:opengauss:` 的 JDBC 驱动，随后构建并启动容器。

```powershell
New-Item -ItemType Directory -Force -Path 'classes','lib' | Out-Null
curl.exe -fLsS -o lib/opengauss-jdbc-6.0.2.jar https://repo.maven.apache.org/maven2/org/opengauss/opengauss-jdbc/6.0.2-og/opengauss-jdbc-6.0.2-og.jar
javac --release 17 -encoding UTF-8 -d classes CourseWeb.java
docker compose -p dbcourse34 up -d --build
```

访问 `http://127.0.0.1:8087/`。用 `python verify_web.py` 复测健康检查、选课、约束、成绩、检索和退课。每次复测会写入两条合成演示记录。

## 文件

- `CourseWeb.java` 包含页面、表单处理和 JDBC 访问。
- `schema.sql` 定义学生、课程和选课关系，服务首次启动时会建立表和演示学生、课程。
- `Dockerfile` 与 `compose.yaml` 部署业务层。数据库作为单独虚拟机运行。
- `verify_web.py` 通过本机 HTTP 和真实数据库执行验收测试。
