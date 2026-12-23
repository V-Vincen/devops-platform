# 本地基础依赖

本目录只启动开发期基础依赖：PostgreSQL 和 Redis。

在项目根目录确认 `infra/.env.infra` 中 PostgreSQL 和 Redis 配置后执行：

```bash
docker compose --env-file infra/.env.infra -f infra/local/docker-compose.yml up -d postgres redis
docker compose --env-file infra/.env.infra -f infra/local/docker-compose.yml ps
```

统一配置文件不提交 Git，建议权限为 `600`。Nexus 的数据库初始化和恢复脚本也读取 `infra/.env.infra`，使用这些脚本前须确保其中相关配置与实际数据库一致。

Nacos 不直接写入此 Compose 文件，是因为 Nacos 镜像大版本、PostgreSQL Schema 和端口配置必须与实际锁定版本一致。部署说明见 `../k8s/nacos/README.md`。

平台后端默认开启登录认证。检查 `backend/.env.backend` 中数据库和 Redis 连接信息，首次创建管理员前自行填写 `DEVOPS_BOOTSTRAP_ADMIN_PASSWORD`，再从项目根目录启动：

```bash
(
  set -a
  . ./backend/.env.backend
  set +a
  cd backend
  mvn spring-boot:run
)
```

前端登录地址为 `http://localhost:5173/login`。如果只是临时排查旧接口，可以设置
`DEVOPS_SECURITY_ENABLED=false`，排查完成后应恢复为 `true`。

如需同时初始化开发人员账号，再提供
`DEVOPS_BOOTSTRAP_DEVELOPER_USERNAME` 和 `DEVOPS_BOOTSTRAP_DEVELOPER_PASSWORD`。
修改后端配置后须重新加载并重启后端；`.env.backend` 不会自动加载。文件应使用安全的 shell 赋值格式，避免在其中写入命令。
