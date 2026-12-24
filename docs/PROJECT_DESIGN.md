# 轻量级自建 DevOps 平台项目设计文档

## 1. 项目定位

本项目面向少量开发人员的内部测试场景，目标是用较少的基础设施完成多套微服务项目的构建、镜像管理、配置管理、测试环境部署、日志查看和版本回滚。

本期不追求生产级高可用，不建设多集群、灰度发布和完整可观测性平台。

## 2. 已确认方案

| 分类 | 方案 |
|---|---|
| 前端 | Vue 3、TypeScript、Vite、Element Plus、Pinia、ECharts |
| 后端 | Spring Boot 3.5.x、JDK 25、Maven 3.9.x |
| ORM | MyBatis-Plus、MyBatis |
| 数据库 | PostgreSQL、Flyway |
| 连接池 | Druid |
| 配置中心 | Nacos |
| 服务发现 | Nacos |
| 缓存和共享能力 | Redis |
| 制品仓库 | Nexus Repository |
| 持续集成 | Jenkins |
| 代码仓库 | GitHub、Gitee；同时支持每个服务独立仓库和单仓库多模块 |
| 容器编排 | K3s/Kubernetes、Helm |
| 认证授权 | Spring Security 或 Sa-Token，第一期先保留扩展点 |

Nacos 用于业务微服务的注册发现和配置管理；Kubernetes 负责 Pod 调度、Service 网络和健康检查。Redis 作为平台基础设施提供给后续微服务使用，但不是 DevOps 平台 MVP 的强制启动依赖。

## 3. 总体架构

```text
GitHub / Gitee
  │ Webhook
  ▼
DevOps 平台
  ├── 验证事件签名
  ├── 识别仓库、分支和变更文件
  ├── 匹配受影响的微服务与环境发布策略
  └── 触发或查询 Jenkins 构建
          │
          ▼
Jenkins
  ├── Maven 构建
  ├── 单元测试
  ├── Docker 镜像构建
  ├── 推送 Nexus
  └── Helm 部署 K3s
          │
          ▼
      K3s 集群
      ├── DevOps 平台
      ├── Nacos
      ├── Redis
      └── 多套测试微服务

Nexus Repository
  ├── maven-releases
  ├── maven-snapshots
  ├── maven-public
  ├── docker-hosted
  └── docker-group

PostgreSQL
  ├── devops_platform
  ├── nexus
  └── nacos
```

## 4. 前期基础设施准备

### 4.1 资源规划

推荐使用两类节点：

```text
DevOps/K3s 节点：8 vCPU / 16 GB RAM
Nexus 节点：2~4 vCPU / 8 GB RAM / 160 GB SSD
```

Nacos 和 Redis 运行在 K3s 的 `platform-infra` Namespace 中。若必须单机运行，建议至少 12 vCPU、24 GB RAM、300 GB SSD；8 vCPU、16 GB RAM 仅适合低并发验证。

### 4.2 PostgreSQL

建立独立数据库和账号：

```text
devops_platform / devops_user
nexus           / nexus_user
nacos           / nacos_user
```

不同系统不能共用业务 Schema。所有结构变更通过 Flyway 或官方 Schema 管理。

### 4.3 Nexus Repository

Maven 仓库：

```text
maven-releases
maven-snapshots
maven-central
maven-public
```

Docker 仓库：

```text
docker-hosted
docker-proxy
docker-group
```

Jenkins 推送到 `docker-hosted`，K3s 从 `docker-group` 拉取。所有访问使用 HTTPS，并为 Jenkins 和 K3s 分配不同的最小权限账号。

### 4.4 Nacos

测试环境采用单实例、外部 PostgreSQL、持久化卷。生产级部署再扩展为集群。

建议隔离：

```text
Namespace：dev、test
Group：项目编码
DataId：服务配置文件名
```

Nacos 应仅在内网访问。Nacos 2/3 版本涉及 HTTP/API 和 gRPC 端口，实际部署时必须按锁定版本放行 8848、9848、9849 以及对应控制台端口。

### 4.5 Redis

测试环境采用单实例和 PVC，不启用 Sentinel 或 Redis Cluster。Redis 主要用于：

- 业务微服务缓存
- Session
- 分布式锁
- 幂等控制
- 临时任务状态

Redis 不作为核心业务数据的唯一存储。Key 使用项目和环境前缀，例如：

```text
devops:*
project-a:dev:*
project-a:test:*
```

平台第一期可以不使用 Redis；后续启用缓存或分布式锁时，通过 `devops:*` 前缀和独立 ACL 用户隔离。

### 4.6 K3s、Jenkins、GitHub 和 Gitee

K3s 提供测试集群，Jenkins 负责执行构建和部署；DevOps 平台负责统一接收 GitHub、Gitee 的 Webhook、校验来源、识别受影响服务并决定是否触发流水线。Jenkins 是执行器，不保存项目级发布规则的唯一事实来源。

代码组织同时支持以下两种模式：

1. 独立仓库：一个微服务关联一个代码仓库，任意符合分支规则的提交只影响该服务。
2. 单仓库多模块：多个微服务关联同一个代码仓库，每个服务通过源码根目录和变更路径规则识别自身改动。

共享仓库中的公共目录变更不得默认自动部署全部服务。仓库必须显式配置公共代码变更策略：仅构建、构建受影响服务、要求人工选择或忽略；生产环境默认要求人工部署。

## 5. 项目开发实施

### 5.1 后端模块

```text
devops-common       # 统一响应、异常、分页和工具
devops-system       # 用户、角色和权限
devops-project      # 项目管理
devops-environment  # 环境和 Namespace 管理
devops-repository   # GitHub/Gitee 仓库、凭据引用和事件标准化
devops-service      # 微服务管理
devops-pipeline     # 构建请求、Jenkins 编排和构建记录
devops-registry     # Nexus 制品和镜像
devops-deployment   # 环境发布策略、Helm/Kubernetes 部署和部署记录
devops-nacos        # Nacos 配置和服务状态
devops-redis        # Redis 可选缓存、锁和幂等能力
devops-audit        # 操作审计
```

第一期采用模块化单体，不拆分多个平台微服务。

### 5.2 前端页面

```text
登录页
工作台
项目管理
服务管理
环境管理
代码仓库管理
构建定义与发布策略
流水线和构建日志
部署记录和回滚
镜像管理
Nacos 配置管理
Nacos/Redis 基础设施状态
用户、角色和权限
审计日志
```

### 5.3 核心数据表

```text
sys_user
sys_role
sys_permission
project
environment
code_repository
service
service_build_spec
service_environment_policy
pipeline_run
registry_repository
image_artifact
deployment
deployment_revision
nacos_namespace_binding
nacos_config_release
audit_log
```

`code_repository` 保存代码平台类型、规范化仓库标识、地址、默认分支和凭据引用；不保存 Token、私钥或 Webhook 密钥明文。`service` 关联一个代码仓库；`service_build_spec` 保存服务在仓库中的源码根目录、变更路径、构建工作目录、构建方式、Dockerfile 路径和镜像构建上下文。

独立仓库服务的源码根目录默认为 `/`，变更路径默认为整个仓库；单仓库多模块服务必须填写模块目录及变更路径。部署版本保存镜像 Digest，不只保存 `latest`，保证可以准确回滚。

### 5.4 标准流水线

```text
平台接收手动请求或代码提交事件
  ↓
校验项目、服务、环境与发布策略
  ↓
创建构建记录并触发 Jenkins
  ↓
Checkout
  ↓
Maven 编译和测试
  ↓
发布 Maven 制品
  ↓
构建 Docker 镜像
  ↓
推送 Nexus
  ↓
Helm 校验
  ↓
部署 K3s
  ↓
检查 Nacos 注册
  ↓
检查 Redis 连接
  ↓
健康检查
  ↓
回写平台状态
```

发布策略仅使用以下固定值，避免每个服务自行组合规则：

| 策略 | 提交代码后的处理 | 适用场景 |
|---|---|---|
| `MANUAL_ONLY` | 不自动构建或部署，由用户手动触发 | 生产环境或高风险服务 |
| `AUTO_BUILD_MANUAL_DEPLOY` | 自动构建版本，人工选择版本部署 | 测试环境 |
| `AUTO_BUILD_AUTO_DEPLOY` | 自动构建并部署 | 开发环境 |

平台向 Jenkins 传递项目、服务、环境、提交号和构建定义引用等参数；Jenkins 完成后以受签名的回调更新构建记录、镜像版本和部署记录。构建与部署均以平台记录为准，Jenkins 页面仅作为执行日志的补充入口。

### 5.5 配置管理

敏感配置使用 Kubernetes Secret；普通配置可以由 Nacos 管理。配置发布必须保存版本、发布人、发布时间和回滚版本。

平台后端的数据库地址、Redis 地址和 Nacos 地址通过环境变量提供，避免平台启动时依赖 Nacos 获取自身连接地址。

GitHub/Gitee 访问令牌、私钥和 Webhook 密钥只能保存为受保护凭据的引用；平台数据库、前端响应、审计日志和 Jenkins 控制台参数不得回显其真实值。Webhook 必须验证签名、事件类型、仓库标识和目标分支，并对同一事件投递保持幂等。

### V9 构建、制品与发布边界

同一 GitHub 事件先匹配分支和变更路径，再按服务去重。每个服务选择首个符合条件的环境作为构建来源，保留 V8 兼容字段。自动部署仅适用于该来源环境的自动部署策略，其他目标通过发布中心明确选择。手动构建仅生成制品。

一次构建可对应多条制品记录，同一摘要允许在不同构建复用。独立发布入口为服务下的 `release-executions/promotions`。客户端提交 requestKey、imageArtifactId、environmentId 和可选的 previousDeploymentId。平台验证项目、服务、环境策略和制品归属，并保存申请人、命名空间、Chart、Release。每次新操作生成一个 UUID，网络重试沿用原 UUID。

独立发布必须由管理员发起。专用 Jenkins Job 按摘要发布，签名回调关联 deploymentId 和 pipelineRunId，不改写原构建。回滚选择同一环境及 Release 下的成功制品版本。历史 Chart 快照、丢失的制品及部署回调自动补偿和跨环境并行自动发布尚未实现。

### V10 构建运维

管理员可按服务核对、停止及重试构建。项目成员可读构建详情。服务端仅连接受信配置中的 Jenkins，验证任务参数与运行 ID 一致。重试创建新记录，通过 retry_of 关联来源，并以部分唯一索引限制同一来源的并发重试。签名回调优先，定时轮询补充构建状态，连接错误不改变终态。Jenkins 模板执行超时控制，平台对超过 90 分钟的活动构建提示人工核对。

release_audit 保存操作账号、动作、目标、结果和时间。webhook_receipt 记录每次请求的投递标识和处理结果，未通过校验的请求不关联项目，不保存请求正文和签名。管理员可查询全平台事件。日志按需代理，不在平台数据库持久化。边界及验收见 [Jenkins 说明](../infra/jenkins/README.md)。

### V11 发布审批与审计

平台管理员通过环境授权分别授予申请权和审批权。项目成员须同时拥有有效项目关系和目标环境权限。管理员也不能审批自己的申请。服务的环境策略决定是否需要平台审批，拒绝必须说明原因。

申请与参数快照在同一事务写入。快照包含镜像、Git 引用、Chart 路径、集群、命名空间和 Helm Release 等参数，不保存 Chart 文件内容。审批时复核目标配置，发生变化时拒绝原申请并重新申请。服务发布配置和环境授权变更记录前后值，配置审计省略凭据引用、仓库地址和构建命令。

数据库唯一索引限制同一服务同一环境仅有一条 V11 待处理或运行中任务。拒绝会取消任务。通过或免审批后，事务提交才触发独立发布任务。工作台按项目可见范围汇总，待审批数包含本人提交的申请。

## 6. 本期范围

### 必须完成

- 基础工程和本地启动方式
- PostgreSQL、Nexus、Nacos、Redis 环境模板
- 用户和项目基础管理
- 服务和环境管理
- 代码仓库管理，支持 GitHub/Gitee、独立仓库和单仓库多模块
- 服务构建定义与环境发布策略
- 平台统一触发 Jenkins 构建，并接收构建与部署状态回写
- 镜像推送和 K3s 部署
- Nacos 配置绑定
- 部署状态、日志和回滚
- 基础审计

### 暂不完成

- 多集群高可用
- Nacos 集群
- Redis Sentinel/Cluster
- Harbor
- 灰度发布
- Prometheus、Grafana、SkyWalking
- 完整生产级认证中心

## 7. 验收标准

1. Maven 能从 Nexus 下载依赖并发布内部包。
2. GitHub 或 Gitee 的有效提交事件可以被平台验签、去重并识别目标仓库。
3. 独立仓库中 Express 的提交只触发 Express；单仓库中 `services/express/**` 的提交只触发 Express。
4. 公共目录变更严格按仓库已配置策略处理，不得默认自动部署生产环境。
5. 平台可以手动触发指定服务在指定环境的构建或部署。
6. Jenkins 可以接收平台参数、执行构建并将状态回写平台。
7. 镜像能推送到 Nexus，并被 K3s 拉取。
8. 微服务能注册到 Nacos 并加载配置。
9. 微服务能连接 Redis。
10. 平台能创建项目、服务和环境。
11. 平台能查看构建和部署状态。
12. 平台能查看 Pod 日志和部署事件。
13. 平台能按镜像 Digest 回滚。
14. 配置变更和部署操作可审计。

## 8. 后续迭代

后续根据实际并发和维护成本增加：

- Nacos 集群
- Redis 高可用
- 镜像安全扫描
- Prometheus/Grafana
- 灰度发布
- 多集群管理
- 生产环境权限和审批流
