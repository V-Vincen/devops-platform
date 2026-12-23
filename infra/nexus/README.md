# Nexus Repository 本地部署

Nexus 同时承载 Maven 私服和 Docker 私有镜像仓库。本期仅用于本机开发测试，所有服务仅绑定 `127.0.0.1`；部署到测试服务器时必须改为 HTTPS 反向代理方案。

`devops-nexus` 是本项目的 Nexus 容器名称。它不是运行平台业务代码的服务，而是构建产物的统一存储点：Maven 制品供后续编译复用，Docker 镜像供 K3s 部署拉取。选择本地单实例是为了让 Jenkins、K3s 和开发人员使用同一份可追溯制品，同时控制当前测试环境的资源成本；生产环境仍需独立 HTTPS 入口、备份策略和高可用方案。

## 1. 本期端口与存储

| 用途 | 宿主机端口 | Nexus 容器端口 | 仓库或入口 |
|---|---:|---:|---|
| 管理页面、REST API、Maven | `18081` | `8081` | `maven-releases`、`maven-snapshots`、`maven-central`、`maven-public` |
| Docker 推送 | `18082` | `8082` | `docker-hosted` |
| Docker 公共镜像代理 | `18083` | `8083` | `docker-proxy` |
| Docker 统一拉取 | `18084` | `8084` | `docker-group` |

元数据使用项目 Docker PostgreSQL 的独立 `nexus` 数据库与 `nexus` Schema；Blob Store 与 Nexus 本地运行数据保存在 Docker 具名卷 `devops-nexus-data`。统一基础设施配置保存在受保护的 `infra/.env.infra`；初始化和运维脚本均读取该文件。历史凭据副本同样需要保护；不会使用 Nacos 的原生 PostgreSQL `5432`。

## 2. 首次启动

当前 Compose 配置通过 `NEXUS_SECRETS_KEY_FILE` 指向数据卷内的 `/nexus-data/etc/devops-nexus-secrets.json`。现有实例已配置该密钥；2026-10-21 使用全新空数据卷和隔离 PostgreSQL 验证时，首次启动和重启后健康接口均返回 HTTP `200`，但指定的密钥文件没有自动生成。健康接口可用并不表示自定义密钥已经启用；全新部署后的密钥初始化及下方完整引导流程仍待验证。已有实例必须保留原密钥，不能随意生成替换。密钥维护和备份见 [OPERATIONS.md](OPERATIONS.md)。

在项目根目录执行。先填写 `infra/.env.infra`，并确认其中的数据库连接信息与实际服务一致；初始化数据库属于数据库变更，须先按项目规则备份并确认：

```bash
python3 infra/nexus/scripts/init_nexus_database.py
docker compose --env-file infra/.env.infra -f infra/nexus/docker-compose.yml config --quiet
docker compose --env-file infra/.env.infra -f infra/nexus/docker-compose.yml up -d
python3 infra/nexus/scripts/bootstrap_nexus.py
docker compose --env-file infra/.env.infra -f infra/nexus/docker-compose.yml ps
```

当前 Docker Desktop 分配约 8 GB 内存，使用了 Nexus 官方允许的最小 JVM 配置：堆内存与直接内存各 `2703m`。如果容器因为内存不足反复重启，先将 Docker Desktop 内存提高到至少 10 GB，再重新启动 Nexus。

健康检查地址：

```text
http://127.0.0.1:18081/service/rest/v1/status
http://127.0.0.1:18081/service/rest/v1/status/writable
```

首次执行 `bootstrap_nexus.py` 时，脚本会在内存中读取容器的一次性管理员密码，并立即替换为 `infra/.env.infra` 中的 `NEXUS_ADMIN_PASSWORD`。之后使用 `admin` 与该受保护配置中的密码登录 `http://127.0.0.1:18081`，在引导页面完成 Nexus Community EULA 确认。

不要将管理员密码、数据库密码或后续 Jenkins、K3s 账号密码写入文档、代码或版本控制；包括历史凭据清单在内的副本均须受保护。

## 3. 初始化仓库

Maven 仓库：

```text
maven-releases   Hosted
maven-snapshots  Hosted
maven-central    Proxy
maven-public     Group（成员顺序：maven-releases、maven-snapshots、maven-central）
```

Docker 仓库：

```text
docker-hosted    Hosted，HTTP 连接器 8082
docker-proxy     Proxy，HTTP 连接器 8083
docker-group     Group，HTTP 连接器 8084，成员顺序：docker-hosted、docker-proxy
```

初始化时启用 Docker Bearer Token Realm。端口连接器是本期唯一的 Docker 路由方式，不能与路径路由或子域名路由混用。

## 4. 账号用途与使用入口

| 账号 | 用途 | 可使用的入口 | 禁止事项 |
|---|---|---|---|
| `admin` | 管理员完成 EULA、仓库、角色和系统维护 | `http://127.0.0.1:18081` | 不得用于 Jenkins 或 K3s 自动化 |
| `jenkins-publisher` | CI/CD 发布 Maven 制品、推送 Docker 镜像 | Maven `maven-releases` / `maven-snapshots`；`127.0.0.1:18082` | 不得进行 Nexus 系统管理 |
| `k3s-puller` | K3s 的 `imagePullSecret` 拉取镜像 | `127.0.0.1:18084` | 不得推送镜像、发布 Maven 制品或管理 Nexus |

密码从受保护的配置或凭据管理器获取，不要复制到 `settings.xml`、Dockerfile、Jenkinsfile 或 Kubernetes 清单中。

### 4.1 Nexus 账号和角色配置

以下是项目初始化脚本定义的配置；实际账号、角色和权限以 Nexus 管理界面为准。本机 Nexus 启动后，以管理员登录 `http://127.0.0.1:18081`，进入 `Administration → Security → Roles` 查看或创建角色，再进入 `Administration → Security → Users` 查看或创建用户。界面名称可能随版本略有不同。

| Nexus 用户字段 | Jenkins 发布账号 | K3s 拉取账号 |
|---|---|---|
| User ID | `jenkins-publisher` | `k3s-puller` |
| First name | `Jenkins` | `K3s` |
| Last name | `Publisher` | `Puller` |
| Email | `jenkins-publisher@devops.local` | `k3s-puller@devops.local` |
| Status | `Active` | `Active` |
| Role ID | `devops-jenkins-publisher` | `devops-k3s-puller` |
| 角色显示名称 | `DevOps Jenkins Publisher` | `DevOps K3s Puller` |
| 创建时的密码配置项 | `JENKINS_PUBLISHER_PASSWORD` | `K3S_PULLER_PASSWORD` |

在角色页面按以下仓库和操作选择对应的 `nx-repository-view-<格式>-<仓库>-<操作>` 权限；不添加管理、删除或其他不需要的权限：

| 角色 ID | 格式 | 仓库 | 操作 |
|---|---|---|---|
| `devops-jenkins-publisher` | `maven2` | `maven-public`、`maven-central` | `browse`、`read` |
| `devops-jenkins-publisher` | `maven2` | `maven-releases`、`maven-snapshots` | `add`、`browse`、`edit`、`read` |
| `devops-jenkins-publisher` | `docker` | `docker-group`、`docker-proxy` | `browse`、`read` |
| `devops-jenkins-publisher` | `docker` | `docker-hosted` | `add`、`browse`、`edit`、`read` |
| `devops-k3s-puller` | `docker` | `docker-group`、`docker-hosted`、`docker-proxy` | `browse`、`read` |

例如，`docker-group` 的读取权限名为 `nx-repository-view-docker-docker-group-read`。保存角色后，在对应用户的角色列表中绑定该角色并确认账号为 `Active`；还应检查用户没有通过其他角色获得额外权限。Docker 认证需启用 `Docker Bearer Token Realm`。

[bootstrap_nexus.py](scripts/bootstrap_nexus.py) 可按以上定义创建角色和用户，读取 `infra/.env.infra`，执行前应核对其密码与实际账号一致。脚本对已存在的角色检查权限，不一致时停止；对已存在的用户只检查是否绑定目标角色，不重置密码，也不排除其他角色。仅修改环境文件不会更改已存在的 Nexus 账号密码。

轮换密码时，先确认影响范围，再在 Nexus 中修改对应用户密码，并同步维护受保护配置与使用该账号的凭据：发布账号需更新 Jenkins 的 `nexus-maven-publish` 和 `nexus-docker-push`；拉取账号需更新目标命名空间的 `nexus-docker-group`。更新后分别验证发布、拉取及禁止管理操作，不在终端、日志或文档中输出密码。

### 4.2 下游使用

- Jenkins 中两个发布凭据均使用 `jenkins-publisher`，具体字段见 [Jenkins 凭据配置](../jenkins/README.md)。Docker 推送使用 `docker-hosted` 连接器 `18082`。
- K3s 中的 `nexus-docker-group` 使用 `k3s-puller`，读取 `docker-group` 连接器 `18084`。创建方式和仓库地址约束见 [K3s 镜像拉取凭据](../k3s/README.md)。

## 5. 当前验收结果

- EULA 已确认，Nexus REST 健康检查与仓库管理接口均返回 HTTP `200`。
- Maven Central 可经 `maven-public` 代理下载；Release、Snapshot 测试制品均可由 `jenkins-publisher` 发布，并经 `maven-public` 下载后通过内容校验。
- `jenkins-publisher` 可向 `docker-hosted` 推送镜像；`k3s-puller` 可通过 `docker-group` 拉取私有镜像，并可通过 `docker-proxy` 和 `docker-group` 拉取 Docker Hub 代理镜像。
- `jenkins-publisher` 与 `k3s-puller` 访问 Nexus 管理接口均返回 HTTP `403`，已验证二者不具备 Nexus 管理权限。
- 重启 `devops-nexus` 后，容器恢复为 `healthy`，此前发布的 Maven 制品仍可下载且内容一致。
- 本机回环地址可直接使用 HTTP 连接器；测试服务器和生产环境必须改用 HTTPS 反向代理。

验证期间生成的 Maven 测试制品坐标为 `com.vincent.devops.verification:nexus-verification`，Docker 测试镜像仓库为 `devops-platform-verification`；二者均保留在 Nexus 中作为本期验收记录。Snapshot 清理策略排除上述 Maven 验收坐标；`docker-hosted` 不设置自动清理。需要删除验收制品时，应先按运维说明复核并单独确认。

## 6. 制品生命周期、备份与恢复

Nexus 制品清理策略、一次性备份、隔离恢复验证和后续维护命令统一记录在 [OPERATIONS.md](OPERATIONS.md)。现有备份脚本备份 `devops-nexus-data` 数据卷、独立 `nexus` 数据库和 `infra/.env.infra`；自定义密钥包含在数据卷归档中，必须与同一恢复点的数据库和配置一并保护。

执行一致性备份：

```bash
python3 infra/nexus/scripts/backup_nexus.py
```

脚本会短暂停止并自动重新启动原 Nexus，归档完成后会等待健康检查恢复；不会删除原数据卷、原数据库或任何制品。恢复验证使用隔离数据库、隔离数据卷和端口 `28081` 至 `28084`，不会覆盖正在运行的实例。

删除原 Nexus 容器、原数据、隔离恢复资源或制品都属于破坏性操作，必须先完成并核对备份后单独确认。
