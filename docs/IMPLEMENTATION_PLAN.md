# DevOps 平台实施路线与执行清单

> 文档版本：F1.25
> V12.1 开发分支：cloud-dev
> 当前状态：第二、三、四阶段已完成本期验收；2026-11-11 已完成本机真实构建、镜像发布、K3s 部署与签名回调验证；第五阶段已在隔离环境验证服务级 Helm 配置、发布权限和浏览器主路径。新版 Jenkins 审批与真实集群回滚仍待联调。
> 适用目录：`/Users/vincent/Projects/AiCode/devops/devops-platform`

本机六步流程中，第 4 步由 Jenkins #14 完成构建与镜像发布，第 5 步完成集群、命名空间、凭据及 Chart 检查，第 6 步由 #17 完成部署、平台结果登记和健康检查。具体操作、验收证据、故障原因与实际解决方式见 [2026-11-11 验证记录](LOCAL_PIPELINE_VERIFICATION_20261111.md)。这些步骤编号不同于本计划的阶段编号；后文早期记录保留原验证时间，不代表当前运行状态。

## 1. 文档目的

本文件是项目后续开发、基础设施搭建和验收的执行依据。后续工作按阶段推进，每个阶段完成验收后再进入下一阶段。

项目面向少量开发人员的内部测试场景，目标是支持多套微服务项目的构建、镜像管理、配置管理和测试环境部署。

本项目当前不追求生产级高可用，暂不建设多集群、灰度发布和完整可观测性平台。

### 1.1 快速入口

本文件只记录阶段目标、执行顺序、状态和验收口径；完整文档索引与稳定项目事实见 [项目记忆](../PROJECT_MEMORY.md)。

| 目的 | 文档 |
|---|---|
| 总体设计与范围 | [项目设计文档](PROJECT_DESIGN.md) |
| 当前端口、监听范围与核验状态 | [端口总表](PORT_INVENTORY.md) |
| 本地 PostgreSQL、Redis 和平台启动 | [本地基础依赖说明](../infra/local/README.md) |
| Nexus 部署、清理、备份与恢复 | [Nexus 部署说明](../infra/nexus/README.md)、[Nexus 运维说明](../infra/nexus/OPERATIONS.md) |
| K3s 测试集群 | [K3s 操作说明](../infra/k3s/README.md) |
| Jenkins 接入 | [Jenkins 操作说明](../infra/jenkins/README.md) |
| 后续 Nacos、Redis 基础设施 | [Nacos 部署说明](../infra/k8s/nacos/README.md)、[Redis 部署说明](../infra/k8s/redis/README.md) |

## 2. 当前决策

| 事项 | 当前决定 |
|---|---|
| 前端 | Vue 3、TypeScript、Vite、Element Plus、Pinia |
| 后端 | Spring Boot、JDK 25、Maven 3.9.x、MyBatis-Plus、Druid |
| 数据库 | PostgreSQL，使用 Flyway 管理数据库迁移 |
| 本地依赖 | Docker Desktop 启动 PostgreSQL 和 Redis |
| 制品仓库 | Nexus Repository，承载 Maven 私服和 Docker 私有镜像仓库 |
| 代码仓库 | GitHub、Gitee；当前平台仓库为 GitHub `V-Vincen/devops-platform` |
| 持续集成 | Jenkins |
| 容器编排 | K3s/Kubernetes 和 Helm |
| Nacos | 当前不作为平台启动依赖，部署微服务时再启用 |
| Redis | 当前作为基础设施保留，业务场景出现后逐步接入 |
| 平台架构 | 第一阶段采用模块化单体，不拆分平台微服务 |
| 高可用 | 当前不建设集群、Sentinel、Redis Cluster 和多副本高可用 |

## 3. 阶段总览

| 阶段 | 内容 | 状态 | 完成标志 |
|---|---|---|---|
| 第一阶段 | 本地开发闭环 | 已完成 | PostgreSQL、Redis、后端和前端可以运行 |
| 第二阶段 | 项目、环境、微服务管理 | 已完成 | “项目 → 环境 → 微服务”主链路、登录权限和页面交互均已验收确认 |
| 第三阶段 | Nexus 私服和镜像仓库 | 已完成 | Maven 和 Docker 制品可以上传、下载并在重启后保留 |
| 第四阶段 | K3s 测试集群 | 已完成 | 单节点集群、Namespace、Nexus 拉取、HTTP Ingress 已验收；平台工作负载待镜像和集群基础 Service 就绪 |
| 第五阶段 | 多仓库自动构建部署 | 进行中 | 本机双仓库检出、真实构建、镜像发布、受控部署和 Jenkins 回调已验证；完整浏览器验收、服务级 Helm 配置管理及权限收敛未完成，GitHub 外部触发未验收 |
| 第六阶段 | Nacos 配置和服务发现 | 待开始 | 业务微服务可以注册、发现和读取配置 |
| 第七阶段 | Redis 业务能力 | 待开始 | 缓存、锁、幂等等场景按需接入 |
| 第八阶段 | 权限、审计、监控和回滚 | 待开始 | 平台具备基本运维和安全能力 |

### 3.1 关键对象与架构职责

| 对象 | 是什么 | 为什么这样选择 | 实施与使用方式 |
|---|---|---|---|
| `devops-test` | 运行在 Docker Desktop 中的单节点 K3s 测试集群 | 本期只需验证部署链路，单节点成本低、可在本机重建，不承担生产高可用 | 使用 k3d 创建；承载 `dev`、`test` 等 Namespace 的工作负载。 |
| `devops-build` | Jenkins 的专用入站构建 Agent | 将 Docker、Maven、kubectl、Helm 等高权限构建操作从 Jenkins 控制器隔离 | 以容器运行，主动连接控制器；执行检出、测试、镜像构建和 K3s 部署。 |
| `devops-jenkins` | Jenkins 控制器容器 | 集中保存 Job、凭据引用和构建记录，但不直接访问 Docker Socket | 仅监听本机 `127.0.0.1:18090`，由 `devops-build` 执行实际构建。 |
| `devops-nexus` | Maven 制品与 Docker 镜像私服 | 让构建产物和运行镜像可追溯、可复用，不依赖公网镜像仓库 | 使用独立账号提供 Maven 发布、镜像推送和 K3s 拉取。 |
| `k3s-kubeconfig` | Jenkins 访问 K3s 的受限配置文件 | 让部署身份只拥有 `dev`、`test` 中的工作负载权限，避免使用集群管理员 | 作为 Jenkins Secret file 凭据；7 天令牌到期前轮换。 |

## 4. 第一阶段：本地开发闭环

### 4.1 关联文档

- [本地基础依赖说明](../infra/local/README.md)
- [项目设计文档](PROJECT_DESIGN.md)
- [端口总表](PORT_INVENTORY.md)

### 4.2 已完成内容

- Docker Desktop 可以启动 PostgreSQL 和 Redis。
- Spring Boot 后端可以启动。
- Vue 前端可以启动。
- Flyway 可以初始化平台数据库。
- 项目列表和项目创建接口已经具备。
- 前端工作台和项目列表页面已经具备。
- 后端测试和前端构建已经通过。

### 4.3 本地启动方式

```bash
cd /Users/vincent/Projects/AiCode/devops/devops-platform
docker compose --env-file infra/.env.infra -f infra/local/docker-compose.yml up -d postgres redis
```

启动后端：

```bash
cd /Users/vincent/Projects/AiCode/devops/devops-platform
(
  set -a
  . ./backend/.env.backend
  set +a
  cd backend
  mvn spring-boot:run
)
```

`backend/.env.backend` 与 `infra/.env.infra` 为受保护的本机配置，建议权限 `600`，不提交 Git。后端配置须手动加载，修改后重新启动；首次创建平台管理员前需填写密码。后端 `DB_PASSWORD` 应与目标数据库用户实际密码一致。Nexus 初始化、备份和恢复脚本及 K3s 拉取凭据脚本均读取 `infra/.env.infra`，详见 [Nexus 运维说明](../infra/nexus/OPERATIONS.md)。

启动前端：

```bash
cd /Users/vincent/Projects/AiCode/devops/devops-platform/frontend
npm ci
npm run dev
```

### 4.4 第一阶段验收标准

- PostgreSQL 容器状态为 `running`。
- Redis 容器状态为 `running`。
- `http://localhost:8080/actuator/health` 返回成功。
- `http://localhost:5173` 可以打开前端页面。
- 项目列表可以正常加载。
- 新增项目后，刷新页面仍然可以查询到项目。
- 停止并重新启动数据库后，项目数据仍然存在。

## 5. 第二阶段：项目、环境和微服务管理

第二阶段开发与前端人工验收均已完成，已形成项目、环境、微服务的完整管理闭环。

### 5.1 关联文档

- [项目设计文档](PROJECT_DESIGN.md)
- [项目记忆](../PROJECT_MEMORY.md)

### 5.2 第二阶段目标

打通以下业务链路：

```text
创建项目
    ↓
创建 test 环境
    ↓
绑定微服务
    ↓
配置 GitHub 仓库
    ↓
保存服务构建和部署参数
```

### 5.3 第二阶段开发顺序

#### 第 1 步：完善项目管理

后端：

- 项目详情查询。
- 项目修改。
- 项目停用和启用。
- 项目逻辑删除。
- 项目负责人字段。
- 项目状态校验。
- 项目编码唯一性校验。

业务规则：

- 项目编码创建后不可修改。
- 启用中的项目不能直接删除，必须先停用。
- 删除使用逻辑删除，默认列表不再展示已删除项目。
- 重复提交相同启用或停用状态时保持幂等。

前端：

- 项目详情页。
- 项目编辑弹窗。
- 项目状态切换。
- 项目操作确认。
- 项目操作错误提示。

验收标准：

- 可以创建项目。
- 可以修改项目名称和描述。
- 停用项目后不能继续新增服务。
- 已删除项目不会出现在默认列表中。
- 重复项目编码会返回明确错误。

#### 第 2 步：新增环境管理

建议第一期支持：

```text
dev
test
staging
```

环境字段建议：

| 字段 | 说明 |
|---|---|
| project_id | 所属项目 |
| code | 环境编码 |
| name | 环境名称 |
| namespace | Kubernetes Namespace |
| cluster_name | Kubernetes 集群名称 |
| status | 环境状态 |
| description | 环境说明 |
| created_at | 创建时间 |
| updated_at | 修改时间 |
| deleted | 逻辑删除标记 |

后端：

- 新增环境表和 Flyway 迁移脚本。
- 新增环境创建、查询、修改和停用接口。
- 校验同一个项目下环境编码不能重复。
- 校验环境 Namespace 不能为空。

前端：

- 环境列表页。
- 新增环境弹窗。
- 环境详情页。
- 项目和环境关联展示。

验收标准：

- 一个项目可以拥有多个环境。
- 同一项目不能创建重复环境编码。
- 环境可以停用和恢复。
- 删除项目时不能绕过环境关联校验。

#### 第 3 步：新增微服务管理

微服务字段建议：

| 字段 | 说明 |
|---|---|
| project_id | 所属项目 |
| service_code | 服务编码 |
| service_name | 服务名称 |
| repository_url | GitHub 仓库地址 |
| branch_name | 构建分支 |
| build_type | Maven、Node.js 等构建类型 |
| image_repository | Docker 镜像地址 |
| port | 服务端口 |
| replicas | 副本数量 |
| cpu_limit | CPU 限制 |
| memory_limit | 内存限制 |
| status | 服务状态 |
| description | 服务说明 |

后端：

- 新增微服务表和 Flyway 迁移脚本。
- 新增微服务创建、查询、修改和停用接口。
- 校验同一项目下服务编码不能重复。
- 校验仓库地址和分支信息。
- 为后续 Jenkins 和 Helm 保留构建字段。

前端：

- 服务列表页。
- 新增服务页面。
- 服务详情页。
- 仓库配置表单。
- 镜像和资源配置表单。

验收标准：

- 一个项目可以拥有多个微服务。
- 微服务可以绑定 GitHub 仓库和分支。
- 微服务可以配置镜像仓库地址。
- 微服务可以配置副本、CPU 和内存。
- 停用的微服务不能进入后续部署流程。

#### 第 4 步：打通项目、环境和微服务关联

在项目、环境和微服务分别具备基础管理能力后，补齐三者之间的业务关联：

- 微服务必须归属于一个项目。
- 微服务可以配置允许部署的环境。
- 服务列表支持从项目进入，并按环境查看服务。
- 创建、修改和停用服务时校验项目和环境状态。
- 停用的项目或环境不能新增服务，也不能进入后续部署流程。
- 为后续 Jenkins 构建和 Kubernetes 部署保留项目、环境、服务三层上下文。

验收标准：

- 可以从项目进入环境，再进入环境下的微服务列表。
- 不属于当前项目的环境或微服务不能通过接口关联。
- 项目、环境或微服务处于停用状态时，接口返回明确的业务错误。
- 刷新页面后，项目、环境和微服务的关联关系仍然正确。

#### 第 5 步：补充基础登录和权限

内部自用场景先实现基础版本：

- 用户登录。
- 管理员角色。
- 开发人员角色。
- 项目访问权限。
- 环境操作权限。

权限模块应在 Jenkins、Nexus 和 Kubernetes 操作接口开放前完成。

验收标准：

- 未登录用户不能访问平台管理页面和写入接口。
- 管理员可以管理用户、项目、环境和微服务。
- 开发人员只能访问授权项目，并按权限执行环境操作。
- 登录失败、无权限和会话失效都有明确提示。

#### 第 6 步：完成第二阶段验收

第二阶段验收以“项目 → 环境 → 微服务”为主链路，至少完成以下检查：

- 项目、环境和微服务的新增、查询、修改、停用流程正常。
- 项目、环境和微服务的关联关系可以正常创建、查询和校验。
- 重复编码、跨项目关联、停用状态操作等失败场景有明确提示。
- 登录和基础权限校验生效。
- 数据库迁移脚本、接口注释、页面操作说明和回滚方式已经记录。
- 后端测试、前端构建和关键接口验证通过。

### 5.3.1 当前完成情况（2026-10-05）

| 内容 | 状态 | 实际结果 |
|---|---|---|
| 项目详情、修改、停用和删除 | 已完成 | 项目接口和页面功能已实现，停用及逻辑删除规则已验证 |
| 环境管理 | 已完成 | 环境增删改查、状态切换和项目归属校验已验证 |
| 微服务管理 | 已完成 | 微服务增删改查、状态切换和项目归属校验已验证 |
| 项目 → 环境 → 微服务关联 | 已完成 | 关联创建、查询、重复提交幂等和跨项目校验已验证 |
| 基础登录和权限 | 已完成 | 管理员、开发人员、项目授权、未登录和无权限场景已验证 |
| 后端和数据库验收 | 已完成 | 26 个单元测试通过；关键接口验证通过；Flyway 第 5 个迁移版本校验通过 |
| 前端构建 | 已完成 | `npm run build` 通过；存在单个产物体积偏大的性能提示 |
| 浏览器交互验收 | 已完成 | 用户已确认登录、项目、环境、微服务及其跳转与关联页面通过验收 |

本次后端接口验收共通过 59 项断言，覆盖健康检查、登录、项目、环境、微服务、关联、权限隔离和退出登录。数据库只读复核确认测试数据状态、逻辑删除、关联关系和用户项目授权均符合预期。

以下内容不属于第二阶段已完成范围：Nexus、Jenkins、K3s、Nacos 实际部署，Docker 镜像自动构建，以及业务 Redis 接入。

### 5.3.2 前端人工确认记录（已完成）

2026-10-05，用户已完成第二阶段人工验收并确认通过，第二阶段正式闭环。

确认范围：

- 登录、退出登录和基础权限提示。
- 项目、环境、微服务的管理页面和主链路跳转。
- 项目跳转至对应环境的筛选结果。
- 项目、环境、微服务的关联展示与操作。

验收后已停止本地前端和后端进程；PostgreSQL、Redis 和 Nexus 保持运行，便于后续基础设施工作。

### 5.4 第二阶段数据库表

建议新增：

```text
environment
service
service_environment
sys_user
sys_user_project
```

已有：

```text
project
```

后续再增加：

```text
jenkins_job
pipeline_run
registry_repository
image_artifact
```

所有数据库结构变更必须通过 Flyway 版本脚本完成，并为重要结构准备回滚说明。

### 5.5 第二阶段不做的内容

- Jenkins API 实际触发。
- Kubernetes 实际部署。
- Nacos 配置发布。
- Docker 镜像自动构建。
- 多集群管理。
- 灰度发布。
- Redis Cluster 和 Sentinel。

## 6. 第三阶段：搭建 Nexus

Nexus 是后续构建和部署的制品基础设施。第二阶段代码开发不依赖它，但在接入 Jenkins、制作镜像和部署 K3s 前必须完成。

### 6.1 关联文档

- [Nexus 部署说明](../infra/nexus/README.md)
- [Nexus 运维说明](../infra/nexus/OPERATIONS.md)
- [端口总表](PORT_INVENTORY.md)
- [项目记忆](../PROJECT_MEMORY.md)

### 6.2 本期搭建方式

本期采用低资源、单实例的本地方案：

- 使用 Docker Desktop 运行一个 `sonatype/nexus3` 容器。
- Nexus 使用独立持久化数据卷 `devops-nexus-data`（Compose 卷名为 `nexus-data`）。
- 复用现有 PostgreSQL 容器，但为 Nexus 单独创建数据库、数据库用户和 Schema，不使用平台的 `devops_user`。
- PostgreSQL 开启 `pg_trgm` 扩展，Nexus 通过外部 PostgreSQL 保存元数据；Docker 镜像和 Maven 制品保存到 Nexus Blob Store。
- 不在本阶段接入 Jenkins、K3s、Nacos，也不配置高可用。

本机已固定使用镜像版本 `sonatype/nexus3:3.96.3-alpine`，不使用 `latest`。后续升级前必须再次核对 Sonatype 官方兼容性说明，并在非生产环境完成回归验证。

选择外部 PostgreSQL 的原因是后续需要保留数据并接入 Jenkins、K3s；平台 PostgreSQL 容器已经存在，复用数据库服务可以少启动一个容器，但 Nexus 数据库必须和平台数据库隔离。

### 6.3 Maven 仓库

```text
maven-releases
maven-snapshots
maven-central
maven-public
```

### 6.4 Docker 仓库

```text
docker-hosted
docker-proxy
docker-group
```

### 6.5 权限和存储要求

- Jenkins 使用独立的发布账号。
- K3s 使用独立的镜像拉取账号。
- 禁止流水线使用 Nexus 管理员账号。
- Nexus 数据目录使用独立数据盘。
- Docker 镜像设置清理策略。
- Maven 快照设置保留策略。
- 配置 Nexus 数据备份。

建议资源：

```text
Nexus 容器：至少 2 CPU，JVM 堆不低于 2703 MB
Docker Desktop：建议分配至少 8 GB，总体建议 10~12 GB
本地磁盘：至少预留 40 GB，长期使用按 Maven 和 Docker 制品增长扩容
长期测试服务器：2~4 vCPU、8 GB 以上内存、160 GB 以上 SSD
```

### 6.6 实际实施结果与操作说明

已在本地 Docker Desktop 部署单实例 Nexus，只用于开发人员共享测试，不建设高可用。容器名称为 `devops-nexus`，所有端口仅绑定 `127.0.0.1`。

#### 6.6.1 部署前检查

- 确认 Docker Desktop 正常运行。
- 已确认并使用宿主机 `18081`、`18082`、`18083`、`18084`，分别映射 Nexus 容器 `8081`、`8082`、`8083`、`8084`。
- 确认 Docker Desktop 资源至少满足本节的 Nexus 内存要求；如果本机资源不足，先停止不必要的容器。
- 为 Nexus 数据准备 Docker 持久化卷，不能使用临时容器目录。
- 管理员密码、Jenkins 发布账号和 K3s 拉取账号分别保存，不写入 Git。
- 本地先使用 HTTP 验证链路；后续正式服务器再配置域名和 HTTPS。

#### 6.6.2 PostgreSQL 准备

在现有 `devops-postgres` 中新增独立的 Nexus 数据库，执行顺序如下：

1. 创建数据库用户 `nexus`，密码从本地受保护配置读取，不写入命令行历史和 Git。
2. 创建数据库 `nexus`，并将数据库所有者设置为 `nexus`。
3. 创建 Schema `nexus`，授权给 `nexus` 用户。
4. 以 `nexus` 用户在该数据库中创建 `pg_trgm` 扩展。
5. 记录 JDBC 地址，例如 `jdbc:postgresql://host.docker.internal:15432/nexus?currentSchema=nexus`。

数据库初始化属于结构变更，实际执行时使用 Python 数据库驱动脚本，执行前单独备份并验证回滚，不使用本地 `psql` 作为前置依赖。

以上对象已由 `infra/nexus/scripts/init_nexus_database.py` 创建并复核；Nexus 连接池已限制为 10，避免默认连接池耗尽 PostgreSQL 的连接上限。

#### 6.6.3 Nexus Compose 配置

已创建并投入使用以下文件：

```text
infra/nexus/docker-compose.yml
infra/.env.infra
infra/nexus/README.md
infra/nexus/scripts/init_nexus_database.py
infra/nexus/scripts/bootstrap_nexus.py
```

Compose 配置必须包含：

- 固定的 `sonatype/nexus3` 镜像版本。
- `8081` 管理和 Maven 服务端口。
- `8082`、`8083`、`8084` Docker 仓库连接器端口。
- `nexus-data:/nexus-data` 持久化挂载。
- `NEXUS_DATASTORE_NEXUS_JDBCURL`、`NEXUS_DATASTORE_NEXUS_USERNAME`、`NEXUS_DATASTORE_NEXUS_PASSWORD` 数据库连接配置。
- `-Dnexus.datastore.enabled=true` 和受控的 JVM 内存参数。
- `restart: unless-stopped`。

首次部署命令：

```bash
cd /Users/vincent/Projects/AiCode/devops/devops-platform
docker compose --env-file infra/.env.infra -f infra/nexus/docker-compose.yml up -d
python3 infra/nexus/scripts/bootstrap_nexus.py
docker compose --env-file infra/.env.infra -f infra/nexus/docker-compose.yml ps
```

初始化和引导脚本现在统一读取 `infra/.env.infra`；执行前确认该文件与实际服务一致。旧的分散配置文件已清理，不能再作为运行时配置入口。

#### 6.6.4 建议的本地仓库端口

| 用途 | Nexus 仓库 | 建议端口 |
|---|---|---:|
| Nexus 管理页面和 Maven 服务 | Nexus | `127.0.0.1:18081` |
| Docker 私有镜像推送 | `docker-hosted` | `127.0.0.1:18082` |
| Docker 公共镜像代理 | `docker-proxy` | `127.0.0.1:18083` |
| Docker 统一拉取入口 | `docker-group` | `127.0.0.1:18084` |

#### 6.6.5 Nexus 初始化和仓库配置

1. 访问 `http://127.0.0.1:18081`，等待管理页面和健康检查可用。
2. `bootstrap_nexus.py` 会在首次执行时读取一次性 `admin.password`，并立即替换为 `infra/.env.infra` 中的 `NEXUS_ADMIN_PASSWORD`；后续不会重置已存在账号密码。
3. 已由管理员在管理界面确认 Nexus Community EULA；未确认前，Maven 和 Docker 仓库内容访问会被 Nexus 拒绝。
4. Docker Bearer Token Realm 已启用；Maven Hosted、Proxy、Group 仓库和 Docker Hosted、Proxy、Group 仓库均已创建。
5. 已创建最小权限账号：`jenkins-publisher` 可发布 Maven 制品并推送 Docker 镜像，`k3s-puller` 仅可读取 Docker 镜像；两者均不具备 Nexus 管理权限。
6. 本地只使用端口连接器访问 Docker 仓库；同一 Nexus 实例不能同时混用端口连接器、路径路由和子域名路由。
7. Maven、Docker 和管理员密码保存在受保护的本机配置或凭据管理器中，不得写入 Git 或 Jenkinsfile；已有 `LOCAL_CREDENTIALS.txt` 等历史副本也须按敏感文件保护。

#### 6.6.6 Nexus 验证顺序

1. Nexus REST 健康检查、仓库 REST 接口，以及 Maven Central 经 `maven-public` 的代理下载均返回 HTTP `200`。
2. 使用 `jenkins-publisher` 成功向 `maven-releases` 发布唯一 Release 测试制品、向 `maven-snapshots` 发布唯一 Snapshot 测试制品；两者均经 `maven-public` 下载并通过 SHA-256 内容校验。
3. 使用 `jenkins-publisher` 成功登录 `127.0.0.1:18082` 并推送测试镜像到 `docker-hosted`；使用 `k3s-puller` 成功从 `127.0.0.1:18084` 的 `docker-group` 拉取该镜像。
4. 使用 `k3s-puller` 成功经 `127.0.0.1:18083` 的 `docker-proxy` 和 `127.0.0.1:18084` 的 `docker-group` 拉取 Docker Hub `hello-world:latest`，验证上游代理链路与两个连接器均可用。
5. 重启 `devops-nexus` 后，容器健康状态恢复为 `healthy`；此前发布的 Maven Release 制品仍可下载且 SHA-256 内容一致。
6. 本机 Docker Desktop 已可访问回环地址的 HTTP Docker 仓库，未额外修改 Docker Engine 配置；部署到测试服务器时仍必须使用 HTTPS 反向代理。
7. Nexus 验收已通过，下一步执行本计划 5.3.2 的前端人工验收；完成后再进入 K3s。

#### 6.6.7 Nexus 阶段验收标准

- [x] Nexus 重启后仓库、账号和 Maven 测试制品仍然存在。
- [x] Maven 依赖可以从 `maven-public` 下载，正式包和快照包可以分别发布。
- [x] Docker 镜像可以推送到 `docker-hosted`，并可以从 `docker-group` 拉取。
- [x] Jenkins 发布账号与 K3s 拉取账号均已按最小权限创建，并已分别完成发布和拉取验证；两者访问 Nexus 管理接口均返回 HTTP `403`。
- [x] Nexus 数据目录、Blob Store、外部 PostgreSQL 数据库和受保护配置均已纳入备份范围。
- [x] 已制定 Maven、Docker 代理缓存和私有制品的分级清理策略；Snapshot、Maven Central 和 Docker Proxy 策略已关联，私有 Docker 镜像和 Maven Release 保持不自动清理。

#### 6.6.8 清理策略与可恢复备份演练记录

1. 已新增 [Nexus 运维说明](../infra/nexus/OPERATIONS.md)，明确 Maven Snapshot、Maven Central 缓存、Docker Proxy 缓存、私有 Docker 镜像和 Maven Release 的不同处理规则；任何策略首次关联前必须通过 Nexus 管理界面预览。
2. 已于 2026-10-05 创建同一恢复点的 Nexus 数据卷归档、独立 PostgreSQL 自定义归档、受保护配置副本及不含密码的 SHA-256 清单，统一保存在 `~/.codex/backups/`。
3. 已在隔离资源中完成恢复验证：`nexus_restore_20261004200121` 数据库恢复后包含 `204` 张表，临时 Nexus 健康接口及 `10` 个仓库均可查询。
4. 原 `devops-nexus` 已自动恢复为 `healthy`；未删除原数据库、原数据卷或任何制品。
5. 验证副本容器 `devops-nexus-restore-20261004200121` 已停止，隔离数据库和数据卷保留待复查；删除这些隔离资源属于破坏性操作，未执行。
6. 已配置自定义敏感配置加密密钥，并于 2026-10-21 使用包含密钥的备份完成隔离恢复验证：数据库包含 `204` 张表，健康接口通过，`10` 个仓库可查询。隔离容器已停止，隔离数据库和数据卷保留；未逐项验证加密凭据或所有制品下载。详情见 [Nexus 运维说明](../infra/nexus/OPERATIONS.md)。

## 7. 第四阶段：搭建 K3s 测试集群

第一期采用单节点 K3s，运行测试环境和业务微服务。

### 7.1 关联文档

- [K3s 操作说明](../infra/k3s/README.md)
- [端口总表](PORT_INVENTORY.md)
- [项目记忆](../PROJECT_MEMORY.md)

### 7.2 部署顺序

```text
K3s
  ↓
Ingress 和存储
  ↓
PostgreSQL
  ↓
Redis
  ↓
DevOps 平台
  ↓
业务微服务
```

### 7.3 基础组件

- K3s。
- Ingress。
- StorageClass。
- Namespace。
- Kubernetes Secret。
- Nexus 镜像拉取凭证。
- 日志和资源限制。

### 7.4 Namespace 规划

```text
platform-infra
devops-platform
dev
test
staging
```

### 7.5 当前实施记录

- 已按 [K3s 操作说明](../infra/k3s/README.md) 在 macOS Docker Desktop 上安装 `k3d 5.9.0`、`helm 4.3.0`，创建单节点 `devops-test` 集群（K3s `v1.35.5+k3s1`）。
- `16443`、`18088`、`18443` 分别已映射 API、HTTP、HTTPS；节点、五个 Namespace、Nexus `imagePullSecret`、Docker Group 镜像拉取和 HTTP Ingress 均已实际验证。
- 项目 Helm Chart 通过 `helm lint`；当前未部署平台工作负载，原因是尚无可部署的平台镜像以及集群内 PostgreSQL、Redis Service。

## 8. 第五阶段：接入多仓库发布能力与 Jenkins

### V8 隔离环境验收（基于 fd21026）

- PostgreSQL 完成 V1 至 V8 迁移。后端 56 项测试通过，前端构建通过。Chromium 已验证管理员登录、项目列表、环境管理、微服务配置保存及回读、构建与发布记录三个标签页。
- 已授权开发者能读取配置，修改配置与触发构建均返回 403。管理员配置测试使用独立数据库。
- 本地模拟 Jenkins 分别重复发送成功、失败签名回调。每次构建只生成一条镜像和一条部署记录，重复回调未改写完成时间。已验证跨 Release 回滚被拒绝、回滚失败状态可登记。
- 新开关默认关闭。按 [Jenkins 操作说明](../infra/jenkins/README.md) 更新 Job、审批组和外部服务账号权限后，再验证真实 Webhook、审批与 K3s 回滚。历史 #17 的成功记录仅覆盖旧模板。


DevOps 平台负责项目级发布规则与记录，Jenkins 负责统一构建、测试、制作镜像和部署。第五阶段的目标是同时支持每个服务独立仓库和单仓库多模块，不将当前固定的 `devops-platform-server` 示例 Job 直接扩展为多项目方案。

### 8.1 关联文档

- [Jenkins 操作说明](../infra/jenkins/README.md)
- [端口总表](PORT_INVENTORY.md)
- [项目记忆](../PROJECT_MEMORY.md)

### 8.2 发布模型与执行边界

平台必须先将 GitHub/Gitee 事件标准化为仓库、分支、提交号和变更文件列表，再根据服务的构建定义和环境发布策略创建构建记录。独立仓库默认匹配整个仓库；单仓库多模块只匹配配置的模块目录和变更路径。公共目录变更必须使用已配置策略处理，生产环境默认不自动部署。

平台提供手动构建、手动部署和接收代码事件三种入口；三者都使用同一个构建记录和部署记录模型。Jenkins 仅接收已校验的构建参数，并将执行结果回写平台。

### 8.3 标准流水线

```text
平台接收手动请求或有效代码事件
  ↓
创建构建记录并传递项目、服务、环境、提交号和构建定义
  ↓
Checkout
  ↓
Maven 编译和测试
  ↓
发布 Maven 制品到 Nexus
  ↓
构建 Docker 镜像
  ↓
推送镜像到 Nexus
  ↓
Helm 校验
  ↓
部署 K3s
  ↓
健康检查
  ↓
回写平台构建、镜像版本和部署状态
```

### 8.4 实施顺序与验收标准

1. 新增代码仓库、服务构建定义、服务环境发布策略、构建记录、镜像版本和部署记录的数据模型，并通过 Flyway 迁移已有服务的仓库字段。
2. 提供 GitHub/Gitee 仓库配置与凭据引用管理；任何令牌、私钥和 Webhook 密钥不得保存或回显为明文。
3. 实现 GitHub/Gitee Webhook 验签、去重、分支过滤和变更路径匹配。
4. 实现平台到 Jenkins 的参数化触发和 Jenkins 回调验签；保留现有示例 Job 仅用于基础设施验证。
5. 实现服务-环境发布策略：`MANUAL_ONLY`、`AUTO_BUILD_MANUAL_DEPLOY`、`AUTO_BUILD_AUTO_DEPLOY`。
6. 完成独立仓库和单仓库多模块的自动、手动、失败和重复投递场景验证。

验收标准：

- GitHub、Gitee 的有效提交事件均能被验签、去重并正确关联仓库。
- 独立仓库 Express 的提交只触发 Express；单仓库 `services/express/**` 的提交只触发 Express。
- 公共目录变更严格按已配置策略执行，生产环境不会因代码提交自动部署。
- 手动构建和手动部署与自动触发使用同一记录模型，均可查询日志、镜像 Digest 和部署结果。
- Jenkins 失败、超时或重复回调不会覆盖成功版本或产生重复部署。

### 8.5 Jenkins 接入内容

- GitHub/Gitee Webhook。
- Jenkins Credentials。
- Maven settings.xml。
- Nexus Maven 地址。
- Nexus Docker 地址。
- K3s 部署凭证。
- 平台构建与部署记录。
- Jenkins 回调签名与幂等处理。

### 8.6 当前实施记录

2026-11-11 更新：原六步流程第 4～6 步已完成本机验收，#17 的构建、镜像、部署及健康响应一致。以下早期条目保留其验证时点；其中“待真实构建”、旧令牌和待配置状态已由本次 [专项记录](LOCAL_PIPELINE_VERIFICATION_20261111.md) 更新。后端仍包含未提交工作区代码，不能视为全部交付到远端。

- 已使用固定镜像 `jenkins/jenkins:2.580.1-lts-jdk21` 启动 `devops-jenkins`，并创建独立 `devops-jenkins-home` 数据卷；`127.0.0.1:18090/login` 和重启持久化均已通过。
- Jenkins 初始解锁密码曾安全同步至 `LOCAL_CREDENTIALS.txt`；正式管理员已于 2026-10-05 创建后，该一次性记录应由管理员手工更新或清除。该文件及 Jenkins `.env` 均受 Git 忽略且权限为 600。
- 用户提供的界面截图确认：首次管理员创建完成、已进入 Jenkins 控制台，且初始化时已选择安装建议插件；该项证据质量等级为 B。
- 已安装并重启复核 Jenkins 流水线最小插件：Pipeline、Git、Credentials Binding、Docker Pipeline、Kubernetes CLI、Maven Integration；控制器恢复后登录页返回 HTTP `200`，证据质量等级为 A。
- 插件安装前已备份 Jenkins Home；安装后的控制器与登录入口均恢复正常，未发生回滚。
- 已应用并验证 Namespace 级 Jenkins 部署 RBAC 清单；该清单只覆盖 `dev`、`test` 的应用部署资源，未创建长期访问令牌。流水线将使用 `HELM_DRIVER=configmap` 保存发布记录，避免授予 Jenkins 读取 Kubernetes Secret 的权限。
- `Jenkinsfile.example`、`settings.xml.example` 已切换为本机 Nexus 地址、专用构建 Agent 和受限 `dev`、`test` 部署方式；该流水线仅验证平台自身的基础设施，不能作为多项目发布流水线直接复用。
- 已新增显式启用的专用构建 Agent Compose 配置，控制器不挂载 Docker Socket，Socket 仅在 Agent 服务中使用。构建过程曾两次受 Docker Hub 镜像元数据请求超时影响；网络恢复后已生成 `devops-jenkins-agent:local`。2026-10-24 已注册并启动 `devops-build`，Jenkins 节点页显示在线，Agent 容器无重启；已实际复核 JDK、Maven、Docker CLI、kubectl 和 Helm。
- 已复核 `platform-infra/jenkins-deployer` 的实际权限：可修改 `dev`、`test` Deployment，不能读取 Secret、列出 Namespace 或读取节点。
- 2026-10-23 在 Jenkins 凭据页面确认三个 Nexus / K3s 凭据已创建，尚未通过流水线验证；2026-10-24 已将 `k3s-kubeconfig` 轮换为 7 天令牌并替换 Jenkins 同名凭据，新令牌于 2026-10-31 01:39:09（北京时间）到期。2026-10-24 已完成 Agent 节点注册和启动，并创建 `devops-platform-server` GitHub Pipeline Job；构建 #1 在保存流水线定义前启动，未进入检出或发布阶段。Docker Desktop 对 `host.docker.internal:18082` 的 HTTP 信任，以及 GitHub 回调所需的公网 HTTPS 入口仍待处理。
- 已新增并实际执行 `V6__create_release_configuration.sql` 与 `V7__create_release_execution_records.sql`：分别定义仓库、构建定义、环境发布策略，以及构建、镜像、部署记录。Flyway 已成功从 v5 升至 v7；5 条现有测试服务已生成默认 GitHub 仓库与构建定义，8 条服务环境关联已生成仅手动发布策略。旧 `service` 字段仍保留，以兼容当前接口；V7 迁移完成时三类执行记录为空，现已由平台接口负责写入。
- 已新增服务级发布配置接口和微服务管理页的“构建配置”入口：可统一维护代码平台、仓库地址、凭据引用、单仓库模块目录、变更路径、构建方式、Dockerfile、镜像仓库及已关联环境的发布策略。接口按项目权限校验，凭据字段只保存引用；后端单元测试和前端构建均已通过，真实登录态接口及浏览器人工交互待后续启动服务后验收。
- 新建微服务已自动创建模拟发布配置：默认代码平台为 GitHub，仓库标识使用服务编码，源码根目录为 `/`，变更路径为 `["/**"]`，构建工作目录和 Docker 构建上下文均为 `.`，Dockerfile 为 `Dockerfile`；每个新关联环境默认采用 `MANUAL_ONLY` 且需要人工确认。2026-10-28 已通过真实接口创建 `release-config-sim` 验证：服务、仓库、构建定义和 `test` 环境策略均返回正确；未生成真实 Token、Webhook 密钥或 Jenkins 凭据。
- 已补齐平台内部执行记录接口：`/release-executions` 下提供构建记录、镜像制品和部署记录的创建、查询及状态回写；构建状态支持 `PENDING → RUNNING → SUCCESS/FAILED/CANCELED`，镜像支持 `PENDING → PUBLISHED/FAILED`，部署支持 `PENDING → RUNNING → SUCCESS/FAILED/CANCELED`。接口校验项目、微服务、环境、发布策略和镜像归属，Webhook 外部事件按仓库和事件 ID 幂等，重复提交同一部署请求返回同一部署记录。2026-10-28 已使用本地 PostgreSQL 测试库完成真实接口联调，构建、镜像和部署三条记录链路均成功；后端 `mvn -q clean test` 共 40 项测试通过；未调用真实 Jenkins、镜像仓库或 K3s。
- 已新增独立 `integration` 适配层：GitHub Webhook HMAC 验签、事件标准化、分支和变更路径匹配；Jenkins 参数化构建 HTTP 客户端及 HMAC 回调；K3s Helm 部署和回滚命令封装。平台在构建记录事务提交后才派发 Jenkins 任务，成功后保存 Job 名称和队列地址；派发失败会以不泄露外部细节的摘要标记构建失败。Jenkins 回调成功且镜像仓库、tag、digest 三项完整时，平台自动创建并发布镜像制品记录。Jenkins 集成默认关闭，所有外部客户端均可替换为测试替身；后端 `mvn -q clean test` 共 47 项测试通过。前端已在微服务行内提供“发布记录”抽屉，分栏展示构建、镜像制品和部署记录，并使用请求版本号防止快速切换服务时旧响应覆盖当前结果；前端 `npm run build` 已通过。当前 V7 模型将一次构建记录绑定一个环境且按仓库事件去重，同一仓库多环境 Webhook 暂按首个匹配目标创建一条构建记录，后续需要明确多环境构建模型后再扩展。服务级 Helm Chart 路径和 Release 名称尚未建模，因此 Jenkinsfile 中 `DEPLOY_ENABLED` 默认关闭，暂不自动部署 K3s，避免误用固定模板部署错误服务。
- 2026-10-28 已在 `/Users/vincent/Projects/AiCode/devops/devops-demo-service` 创建无数据库、缓存和配置中心依赖的最小 Maven 验证服务；包含健康检查、Dockerfile、Jenkins Maven 设置和独立 Helm Chart。`mvn -q clean verify` 与 `helm lint`、`helm template` 均通过。2026-10-29 已创建并推送私有 GitHub 仓库 `V-Vincen/devops-demo-service` 的 `main` 分支。该仓库将用于真实 Jenkins、Nexus、签名回调和 K3s 链路验证；因其为私有仓库，必须先将最小只读 Git SSH 凭据接入通用 Jenkinsfile 的检出步骤，之后才能触发真实构建。Docker 镜像尚未构建。

## 9. 第六阶段：启用 Nacos

Nacos 当前不作为 DevOps 平台启动依赖。只有在业务微服务需要配置中心和服务发现时启用。

### 9.1 关联文档

- [Nacos 部署说明](../infra/k8s/nacos/README.md)
- [端口总表](PORT_INVENTORY.md)
- [项目设计文档](PROJECT_DESIGN.md)

### 9.2 Nacos 部署方式

- 单实例。
- 使用外部 PostgreSQL。
- 使用持久化存储。
- 部署在 `platform-infra` Namespace。
- 开启认证。
- 仅允许内网访问。

### 9.3 配置迁移范围

迁移到 Nacos：

- 业务开关。
- 业务超时时间。
- 服务地址。
- 环境相关的普通配置。

保留在环境变量或 Kubernetes Secret：

- 数据库密码。
- Redis 密码。
- Nacos 密码。
- Token。
- 私钥和证书。
- 平台启动所需的基础连接信息。

### 9.4 配置组织方式

```text
Namespace：dev、test、staging
Group：项目编码
DataId：服务配置文件名
```

## 10. 第七阶段：Redis 业务能力

Redis 当前已作为本地和测试环境基础设施准备，但平台第一期不强制使用。

### 10.1 关联文档

- [Redis 部署说明](../infra/k8s/redis/README.md)
- [端口总表](PORT_INVENTORY.md)
- [项目设计文档](PROJECT_DESIGN.md)

### 10.2 业务接入规划

后续按实际业务接入：

- 缓存。
- Session。
- 分布式锁。
- 幂等控制。
- 临时任务状态。

Key 命名建议：

```text
devops:*
project-a:dev:*
project-a:test:*
```

平台账号和业务项目账号分开，避免不同项目互相读取数据。

## 11. 第八阶段：安全和运维

### 11.1 关联文档

- [Nexus 运维说明](../infra/nexus/OPERATIONS.md)
- [端口总表](PORT_INVENTORY.md)
- [项目记忆](../PROJECT_MEMORY.md)

### 11.2 安全

- 登录认证。
- RBAC 权限控制。
- 项目级权限隔离。
- 环境级权限隔离。
- Jenkins、Nexus、Kubernetes 使用不同账号。
- 敏感配置使用 Secret。
- 对外访问统一使用 HTTPS。
- PostgreSQL、Redis、Nacos 只允许内网访问。

### 11.3 审计

记录以下信息：

- 操作人。
- 操作时间。
- 操作对象。
- 操作类型。
- 操作结果。
- 请求来源。
- 失败原因。

### 11.4 备份

- PostgreSQL 每日备份。
- Nexus 数据目录定期备份。
- Helm values 和 Kubernetes 清单纳入 Git。
- Jenkins 配置定期备份。
- 保留最近 7~30 天备份。

### 11.5 监控

初期关注：

- CPU 使用率。
- 内存使用率。
- 磁盘使用率。
- PostgreSQL 状态。
- Redis 状态。
- Nacos 状态。
- Jenkins 构建状态。
- Kubernetes Pod 状态。
- 服务健康检查。

## 12. 当前执行清单

当前按照以下统一顺序执行：

第二、三、四阶段与 Nexus 清理策略、备份和隔离恢复演练均已完成验收；当前推进第五阶段的双仓库发布模型、平台编排和通用流水线。

### 第二阶段：项目、环境和微服务管理

1. [x] 完善项目详情、修改、停用和删除。
2. [x] 新增环境管理。
   - [x] 新增 `environment` 表和后端接口。
   - [x] 开发环境管理页面。
3. [x] 新增微服务管理。
   - [x] 新增 `service` 表和后端接口。
   - [x] 开发微服务管理页面。
4. [x] 打通项目、环境、微服务关联链路。
5. [x] 补充基础登录和权限。
6. [x] 完成第二阶段最终验收。
   - [x] 后端接口、数据库状态和前端构建验收。
   - [x] 浏览器人工登录、页面跳转和退出登录验收。

### 后续阶段

7. [x] 完成第三阶段：搭建并验收 Nexus。
8. [x] 记录第二阶段前端人工验收结果。
9. [x] 制定 Nexus 清理策略，并完成一致性备份和隔离恢复演练。
10. [x] 完成第四阶段：单节点 K3s、Namespace、Nexus 镜像拉取和 HTTP Ingress 已验收。
11. [~] 第五阶段进行中：本机真实构建、镜像发布、受控部署和 Jenkins 回调已验证；待完成浏览器验收、服务级 Helm 配置管理、权限收敛及 GitHub 外部触发验证。
12. [ ] 开始第六阶段：启用 Nacos。
13. [ ] 开始第七阶段：按实际场景接入 Redis。

## 13. 阶段完成定义

每个阶段必须同时满足以下条件才算完成：

1. 代码或基础设施配置已经提交到项目目录。
2. 关键接口或服务可以实际运行。
3. 正常流程已经验证。
4. 重复执行不会产生错误数据。
5. 失败场景有明确提示。
6. 数据库变更有版本脚本。
7. 关键操作有回滚或恢复方法。
8. 文档已经记录启动方式、配置项和验收结果。

## 14. 第五阶段后续计划与分工

以本节为 V12.1 进度入口。第 8 节早期记录保留对应版本的验收范围。云端开发、迁移和模拟验证使用隔离测试库，真实构建、推镜像与集群操作留在本地。

| 工作项 | 云端进度 | 验收条件与剩余工作 |
|---|---|---|
| 5.1 权限 | 管理员配置环境，项目成员按环境分别授权申请和审批 | 本地核对 Jenkins 账号、审批组及集群 RBAC |
| 5.2 制品复用 | V9 保留历史记录，独立选择发布目标 | 同一摘要跨构建复用，两个环境各自记录结果 |
| 5.3 Webhook | 匹配后按服务去重，保留事件处理记录 | 本地验收真实 GitHub 多模块提交及公共目录规则 |
| 5.4 持续集成 | 构建详情、日志、取消、重试和状态核对已接入 | 本地验证队列权限、超时及回调缺失 |
| 5.5 持续部署 | 按制品、环境发布并查看历史 | 本地确认真实镜像摘要与健康检查 |
| 5.6 审批与回滚 | 平台审批、拒绝、快照、同目标互斥、成功版本回退 | 本地验证拒绝、超时、失败恢复和旧摘要重发 |
| 5.7 制品追溯 | 展示仓库、标签、摘要和构建 ID | 补充跨环境版本对比、保留策略 |
| 5.8 工作台 | 按项目权限统计构建、部署和待审批数量 | 本地核对数据库时区与统计口径 |
| 5.9 运行管理 | [V12.1 只读监控](RUNTIME.md)，支持模拟数据 | 本地验证 K3s，V12.2 再接入运维授权、操作和审计 |
| 5.10 端到端验收 | 待本地执行 | 按 [独立发布说明](../infra/jenkins/README.md) 核对平台、Jenkins、Nexus、K3s |

第五阶段验收后继续 Nacos 和 Redis。发布申请已记录操作人，V10 已增加基础操作审计，配置变更审计和审批人同步仍须补齐。

## 15. 需要后续确认的事项

- 是否采用一台服务器运行全部测试基础设施。
- Nexus 是否单独使用一台服务器。
- GitHub、Gitee 组织和仓库命名规范。
- 公共目录变更策略：仅构建、构建受影响服务、人工选择或忽略。
- 生产环境是否允许 `AUTO_BUILD_MANUAL_DEPLOY`，以及何时启用审批流。
- 测试环境域名和 HTTPS 证书方式。
- 是否需要接入企业微信、钉钉或邮件通知。
- 是否需要优先实现用户登录和权限。

### 术语注解

**Nexus**¹：用于保存 Maven 制品和 Docker 镜像的私服。  
**K3s**²：轻量级 Kubernetes，适合单节点测试环境。  
**Jenkins**³：用于自动构建、测试和部署的持续集成工具。  
**Nacos**⁴：用于微服务配置管理、注册和服务发现。  
**Redis**⁵：用于缓存、分布式锁、Session 和幂等控制。  
**RBAC**⁶：基于角色的权限控制机制。
**Webhook**⁷：代码平台在提交等事件发生时，向 DevOps 平台发送的通知请求。
**镜像 Digest**⁸：容器镜像内容的唯一摘要，用于精确定位和回滚版本。
