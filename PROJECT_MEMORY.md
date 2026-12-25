# DevOps 平台项目记忆

> 文档版本：M1.5<br>
> 更新日期：2026-12-25<br>
> 用途：维护项目稳定事实、关键边界与完整文档索引；不替代实施计划、部署手册和验收记录。

## 1. 文档索引

### 1.1 总览、设计与计划

| 文档 | 内容定位 |
|---|---|
| [README.md](README.md) | 项目技术基线、目录和本地启动入口 |
| [项目记忆](PROJECT_MEMORY.md) | 全量文档索引、稳定事实、关键边界与待推进事项 |
| [实施计划](docs/IMPLEMENTATION_PLAN.md) | 阶段目标、执行顺序、当前状态与验收口径 |
| [项目设计文档](docs/PROJECT_DESIGN.md) | 架构、技术选型、范围和总体约束 |
| [前端开发规范](docs/FRONTEND_GUIDELINES.md) | 工作台设计基线、组件约定、业务边界与评审清单 |
| [工作台实现与隔离回归](docs/WORKBENCH_UI.md) | 当前实现、测试命令和模拟范围 |
| [端口总表](docs/PORT_INVENTORY.md) | 当前端口、监听范围、状态和核验方式 |

### 1.2 本地开发与基础设施

| 文档 | 内容定位 |
|---|---|
| [本地基础依赖说明](infra/local/README.md) | PostgreSQL、Redis 和本地平台启动 |
| [Nexus 部署说明](infra/nexus/README.md) | Nexus 部署、仓库、账号职责与验收 |
| [Nexus 运维说明](infra/nexus/OPERATIONS.md) | 制品清理策略、备份、隔离恢复和回滚原则 |
| [K3s 操作说明](infra/k3s/README.md) | 单节点测试集群、镜像拉取、Ingress 和部署权限 |
| [Jenkins 操作说明](infra/jenkins/README.md) | Jenkins 控制器、插件、凭据规划与流水线验收 |

### 1.3 后续基础设施

| 文档 | 内容定位 |
|---|---|
| [Nacos 部署说明](infra/k8s/nacos/README.md) | 注册发现、配置中心和外部 PostgreSQL 约束 |
| [Redis 部署说明](infra/k8s/redis/README.md) | K3s 内 Redis、持久化、账号与 Key 隔离 |

## 2. 项目定位与边界

- 面向少量开发人员的内部测试环境，提供项目、环境和微服务的管理，以及后续构建、制品管理和部署入口。
- 当前采用模块化单体平台；不以生产级高可用、多集群、灰度发布或完整可观测性平台为本期目标。
- 代码、配置和运行凭据分离：密码、令牌、私钥和证书不得写入版本控制或本文件。
- 本机配置统一入口为 `backend/.env.backend` 和 `infra/.env.infra`，均受 Git 忽略；后端须显式加载，Compose 和基础设施脚本须显式指定文件，详见 [Nexus 运维说明](infra/nexus/OPERATIONS.md)。

## 3. 当前阶段快照

| 阶段 | 状态 | 稳定结论 |
|---|---|---|
| 第一阶段：本地开发闭环 | 已完成 | PostgreSQL、Redis、后端和前端具备本地启动与验证基础。 |
| 第二阶段：项目、环境和微服务管理 | 已完成 | 用户已验收“项目 → 环境 → 微服务”主链路、登录权限和页面交互。 |
| 第三阶段：Nexus | 已完成 | Maven 与 Docker 的发布、拉取、重启持久化及隔离恢复已核验。 |
| 第四阶段：K3s | 已完成 | 单节点测试集群、命名空间、Nexus 拉取和 HTTP Ingress 已核验。 |
| 第五阶段：Jenkins | 进行中 | 旧模板已完成本地真实构建、发布与 K3s 部署。V9 已在云端验证构建与制品分离、跨环境发布记录和签名回调。新版专用任务待本地验收。 |
| 第六阶段：Nacos | 待开始 | 配置已规划，当前本机实例未作为已验收服务运行。 |
| 第七阶段：Redis 业务能力 | 待开始 | Redis 基础依赖可用，业务缓存、锁和幂等等能力尚未接入。 |

## 4. 已核验服务与端口

端口的完整状态和核验方式以 [端口总表](docs/PORT_INVENTORY.md) 为准；下表只保留常用入口。

| 服务 | 访问或连接入口 | 当前状态 |
|---|---|---|
| 平台后端 | `http://127.0.0.1:8080` | 已配置，当前未运行 |
| 平台前端 | `http://127.0.0.1:5173` | 已配置，当前未运行 |
| PostgreSQL | `127.0.0.1:15432` | Docker 运行且健康 |
| Redis | `127.0.0.1:16379` | Docker 运行且健康 |
| Nexus 管理、Maven | `http://127.0.0.1:18081` | Docker 运行且健康 |
| Nexus Docker Hosted | `127.0.0.1:18082` | Docker 运行且健康 |
| Nexus Docker Proxy | `127.0.0.1:18083` | Docker 运行且健康 |
| Nexus Docker Group | `127.0.0.1:18084` | Docker 运行且健康 |
| Jenkins | `http://127.0.0.1:18090` | Docker 运行，登录和持久化已核验 |
| K3s API | `127.0.0.1:16443` | 集群运行，节点 Ready |
| K3s Ingress HTTP | `http://127.0.0.1:18088` | 已核验 |
| K3s Ingress HTTPS | `https://127.0.0.1:18443` | 已映射，证书和域名待配置 |

## 5. 关键关系与权限边界

- Jenkins 使用发布账号向 Nexus 的 Maven Hosted 和 Docker Hosted 发布制品；K3s 使用只读拉取账号从 Docker Group 拉取镜像。
- K3s 中的 Jenkins 部署权限只覆盖 `dev`、`test` 的应用部署资源；不授予读取 Secret、管理 Namespace、节点或其他集群级资源的权限。
- Jenkins 控制器不执行构建、不挂载 Docker Socket；后续构建应使用节点名称标签 `devops-build` 的专用构建 Agent。
- 专用构建 Agent 仅显式启用后才挂载 Docker Socket。该 Socket 等同于 Docker 守护进程的高权限访问，只允许受信任项目的构建任务使用；`devops-build` 已于 2026-10-24 启动并在线。
- 流水线使用 `HELM_DRIVER=configmap` 保存发布记录，避免因 Helm 默认行为而扩大 Jenkins 读取 Secret 的权限。
- 本机 Nexus Docker Hosted 当前使用 HTTP 主机名 `host.docker.internal:18082`；优先改用 TLS。若保留 HTTP，需要单独确认 Docker Desktop 的信任例外。

## 6. 待推进与待确认事项

1. 云端在 cloud-dev 开发和模拟验证，真实 Jenkins、Nexus、K3s 构建部署留在本地。上线前检查临时令牌有效性和账号权限。
2. 在本地按 [Jenkins 操作说明](infra/jenkins/README.md) 验收专用发布 Job、审批、超时和摘要回退。
3. GitHub push 通过平台 Webhook 入口验签。回调地址、密钥和外部 HTTPS 联调须在本地环境验证。
4. 待确认测试环境域名、HTTPS 证书方式及是否允许 Docker Desktop 使用 HTTP 镜像仓库例外。
5. Nacos、Redis 业务能力、安全审计、监控与回滚按实施计划后续阶段推进。

## 7. 维护约定

### 前端基线

- 工作台采用 Vue 3、TypeScript、Vite、Pinia、Vue Router、Axios、Element Plus、Lucide Vue、Vue I18n 和 CSS Variables。版本以 frontend 锁文件为准。
- 沿用 Workbench V1.0 桌面布局。一级导航切换模块，二级栏呈现授权资源，主区与详情分栏协作。默认中文浅色，语言和主题独立保存。
- 新功能优先复用工作台组件和语义变量，保持后端授权与 Runtime 只读边界。设计规则和测试方法分别维护在第 1.1 节索引的两份前端文档中。

### 通用维护

- 新增、修改或停用端口时，同时更新 [端口总表](docs/PORT_INVENTORY.md)。
- 阶段状态、执行顺序和验收结论更新至 [实施计划](docs/IMPLEMENTATION_PLAN.md)；本文件只同步阶段级稳定结论。
- 部署命令、恢复过程、演练证据和临时实施细节留在各自操作说明，不复制到本文件。
- 凭据、受保护配置和备份文件路径不记录密码值；实际值只保存在受保护且受版本控制忽略的位置。

### 术语注解

**Nexus**¹：用于保存 Maven 制品和 Docker 镜像的私服。  
**K3s**²：适合资源有限测试环境的轻量 Kubernetes 发行版。  
**Ingress**³：将集群外 HTTP 或 HTTPS 请求路由到 Kubernetes 服务的入口规则。  
**RBAC**⁴：基于角色的权限控制机制。  
**Jenkins**⁵：用于自动执行构建、测试、制品发布和部署的持续集成工具。  
**Helm**⁶：以可版本化配置安装、升级和回滚 Kubernetes 应用的工具。  
**Webhook**⁷：代码平台在提交事件发生时主动通知 Jenkins 的回调机制。
