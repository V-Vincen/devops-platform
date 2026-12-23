# 2026-11-11 本机流水线验证记录

## 1. 范围与结果

本记录对应用户最初的六步流程，不是实施计划的阶段编号。第 4、5、6 步已完成本机实际验证，不等同于整个第五阶段或生产发布验收。证据来自 Jenkins、平台 API、PostgreSQL、Helm 和 Kubernetes，质量等级 A，已核验。

| 检查 | 实际结果 |
|---|---|
| 第 4 步构建 | Jenkins #14 SUCCESS；私有 SSH 仓库检出、Maven 测试、制品发布、镜像推送和签名回调通过 |
| 第 5 步前置条件 | 集群 Ready；目标命名空间、拉取凭据和部署角色可用；Chart 渲染通过 |
| 第 6 步部署 | Jenkins #17 SUCCESS；Helm Release `devops-demo-service`，版本 3；Pod 1/1 Ready，零重启 |
| 平台构建 | `2120236854307991554` / SUCCESS |
| 平台镜像 | `2120237181509840897` / PUBLISHED |
| 平台部署 | `2120237181551783938` / SUCCESS |
| 镜像一致性 | Pod 实际摘要与平台镜像记录一致 |
| 重复及拒绝路径 | 成功签名回调重复两次均 200；镜像、部署记录各一条；错误签名返回 400 |

构建标签：`1fd5996362155d0504777addfe66ac5bb356da5c`。
镜像摘要：`sha256:ea658728d4dad81db59385f9227ef14e3b767ddd3e0751e3dfab9b41114194e2`。

## 2. 第 4 步：构建、发布与平台回写（已完成）

操作顺序：平台创建构建记录 → 派发 Jenkins Job `devops-platform-server` → SSH 检出测试服务 → Maven 编译、测试和制品发布 → Docker 构建、推送 → 签名回调平台。

| 参数或配置 | 本次使用值 |
|---|---|
| 项目 / 服务 / 环境 ID | `2106642983307026433` / `7348382512533505` / `2106642983999086594` |
| 测试服务仓库 / 分支 | `git@github.com:V-Vincen/devops-demo-service.git` / `refs/heads/main` |
| Git 凭据引用 | `github-devops-demo-service-read`，仅传 ID，私钥由 Jenkins 保存 |
| 构建目录 / Dockerfile / 上下文 | `.` / `Dockerfile` / `.` |
| Maven / Docker 凭据 | `nexus-maven-publish` / `nexus-docker-push` |
| 镜像推送地址 | `host.docker.internal:18082/test/devops-demo-service` |
| 首次构建开关 | `DEPLOY_ENABLED=false`，先单独验收构建 |
| 平台回调 | `http://host.docker.internal:8080/api/v1/integrations/jenkins/callback` |

后端从 `backend/.env.backend` 加载 Jenkins 连接及回调配置，启动时监听 `0.0.0.0`，让 Agent 能通过 `host.docker.internal:8080` 访问。修改环境文件后需要重启后端进程。回调密钥由 Jenkins `devops-jenkins-callback-secret` 与后端受保护配置共同保存，不能放入 Job 参数。

验收结果：#14 首次完成全部构建阶段；#17 再次完成构建并进入部署。平台最终构建为 `SUCCESS`、镜像为 `PUBLISHED`。失败的历史构建保留，不直接修改数据库伪造成功记录。

## 3. 第 5 步：核对部署前置条件（已完成）

1. 确认 Docker Desktop、Jenkins 控制器和 `devops-build` Agent、Nexus、K3s 集群可用；核对后端可接收回调。
2. 在 `devops-test` 创建目标命名空间 `test-1004151001-v2`。从 `test` 复制同名 Role、RoleBinding `jenkins-deployer` 和镜像拉取 Secret `nexus-docker-group` 到目标命名空间；复制时移除来源资源的运行元数据，不输出 Secret 内容。
3. 为 `platform-infra/jenkins-deployer` 申请 `168h` 令牌，同步更新本机 `~/.kube/jenkins-devops-test-kubeconfig` 和 Jenkins `k3s-kubeconfig` 文件凭据。有效期至北京时间 2026-11-18 03:20:19；到期前须同步轮换两处。
4. 使用部署身份验证目标命名空间权限：修改 Deployment 为 `yes`、读取 Secret 为 `no`。使用 `HELM_DRIVER=configmap`，由管理员预建命名空间和拉取凭据，Jenkins 不创建它们。
5. 对 `infra/helm/devops-demo-service` 执行 `helm lint` 和 `helm template`；检查渲染后的命名空间、镜像路径、拉取凭据、端口与探针。

验收结果：节点 Ready，目标命名空间及资源存在，权限符合本次部署需要，Chart 检查通过。推送使用 `18082`，拉取使用 `18084`；两者用途不同，拉取 Secret 中的仓库地址必须匹配 `host.docker.internal:18084`，镜像路径中的 `test/` 必须保留。

## 4. 第 6 步：受控部署与服务验收（已完成）

前置检查通过后，为单次构建填写以下参数并启用部署；本次复用现有部署记录表，没有执行数据库结构调整。

- 集群：`devops-test`，上下文 `k3d-devops-test`。
- 命名空间：`test-1004151001-v2`，继承平台目标环境，未修改数据库结构。
- 镜像推送：`host.docker.internal:18082/test/devops-demo-service`。
- 镜像拉取：`host.docker.internal:18084/test/devops-demo-service`，路径中的 `test/` 必须保留。
- Helm Chart：`infra/helm/devops-demo-service`；Release：`devops-demo-service`。
- 拉取凭据：`nexus-docker-group`；部署身份：`platform-infra/jenkins-deployer`。
- Jenkins 参数：本次显式启用 `DEPLOY_ENABLED=true`，填写 `HELM_CHART_PATH`、`HELM_RELEASE_NAME`、`IMAGE_PULL_REPOSITORY`；平台派发 `K8S_NAMESPACE`。
- 使用 `HELM_DRIVER=configmap`；实测允许修改 Deployment、拒绝读取 Secret；不授予创建命名空间权限。
- 部署镜像使用 `标签@摘要`，避免相同标签重复构建后沿用缓存镜像。

流水线运行后参数默认值恢复为模板定义，`DEPLOY_ENABLED=false`。本次是受控参数部署；平台尚未持久化完整服务级 Helm 定义，也未实现自动部署审批。不要将默认开关改为全局开启。

实际执行：`helm upgrade --install --wait` → 获取 Helm 版本号 → 签名回调登记部署结果 → 检查 Pod、实际镜像摘要¹及服务响应。#17 的 Release 版本为 `3`，Deployment 和 Service 均为 `devops-demo-service-devops-demo-service`。

### 4.1 验证命令与覆盖范围

- 后端：`mvn -q test`，55 项通过，失败和错误均为零；不代表前端或全项目业务回归通过。
- Chart：`helm lint`、`helm template` 通过。
- Jenkins #17 实际运行 `mvn clean verify`、Maven deploy、Docker build/push、`helm upgrade --install --wait`。
- 使用 Python 与 psycopg 只读核对构建、镜像、部署及重复回调后数量；业务写入通过平台 API 和签名回调完成，没有直接重置历史失败记录。
- 健康、就绪、存活及 `/api/demo/message` 均返回 HTTP 200；三个健康响应为 UP。检查通过临时本机端口转发进行，验证后停止转发。
- #15 部署后读取版本号被 Jenkins 沙箱拦截，已记录 FAILED；#16 检查出相同标签缓存问题；#17 固定摘要后通过。保留历史记录用于追溯。

复查接口时可在本机执行：

```sh
kubectl --context k3d-devops-test -n test-1004151001-v2 port-forward service/devops-demo-service-devops-demo-service 18089:8080
curl http://127.0.0.1:18089/actuator/health
curl http://127.0.0.1:18089/actuator/health/readiness
curl http://127.0.0.1:18089/actuator/health/liveness
curl http://127.0.0.1:18089/api/demo/message
```

端口转发需要在单独终端保持运行，验证后按 `Ctrl+C` 停止。本次四个接口均为 HTTP 200，三个健康接口为 `UP`，业务接口消息为 `devops demo service is running`；Pod 为 1/1 Ready、零重启，实际镜像摘要与平台记录一致。

## 5. 遇到的问题与实际解决

以下为本轮联调执行记录汇总；构建编号表示问题出现位置。修复后逐步重试，最终以 #17 验收，不能把后续成功当作旧失败记录已修复。

| 位置 / 现象 | 已确认原因 | 实际处理与验证结果 |
|---|---|---|
| #5～#6 回调失败 | OpenSSL 命令兼容问题、后端仅监听回环地址，随后签名前缀格式错误 | 改用 `openssl dgst -sha256 -hmac`；后端监听 `0.0.0.0`；签名前缀改为 `sha256=`。后续请求能到达平台；命令关闭回显，但密钥仍作为 OpenSSL 进程参数传入，不能宣称完全无进程暴露风险。 |
| #7 回调仍返回 401 | Spring Security 在进入签名校验前要求登录 | 仅允许 POST `/api/v1/integrations/jenkins/callback` 免登录，控制器仍强制验签；补充安全链测试。后续有效签名通过、错误签名返回 400。 |
| #8 SSH 检出失败 | Agent 缺少 GitHub `known_hosts` | 从 GitHub 官方元数据接口通过保留 TLS 校验的请求取得主机公钥，写入 Agent `/root/.ssh/known_hosts`；保持严格主机校验，后续检出成功。容器重建后需恢复。 |
| 平台登录、派发失败 | 本地平台登录凭据失效；参数拦截误把 Git 凭据 ID 当成密钥内容 | 用户更新本地凭据后登录成功，读取响应 `accessToken`；仅精确放行 `GIT_CREDENTIALS_ID`，保留其他敏感参数拦截并补测试，平台派发恢复。 |
| #9 Maven 下载依赖 401 | Nexus 禁用匿名访问，测试阶段未绑定凭据，且业务仓库检出会覆盖 settings | 测试阶段绑定 Maven 凭据，增加 `nexus-public` server；在检出前把平台 settings 保存到 `${WORKSPACE}@tmp/devops-maven-settings.xml`，只保留环境变量引用。后续测试及发布成功。 |
| #10 Docker 登录失败 | Docker 默认尝试 HTTPS，但本机仓库 `18082` 提供 HTTP | 用户确认后备份 Docker 配置，增加 `host.docker.internal:18082` HTTP 例外并重启；解决协议问题，未用于生产配置。 |
| #11～#12 Docker 登录 503 | 系统代理转发本机仓库请求；直连认证 200，同主机名经代理 503 | 备份 Docker Desktop 设置，改用手动代理，沿用 `127.0.0.1:7890` 并把 `host.docker.internal` 加入绕过列表、保留原内网项。系统代理模式下仅填绕过项未生效；调整后登录及外部镜像拉取成功。 |
| #13 Docker COPY 找不到 JAR | `.dockerignore` 排除了整个 `target` | 改为 `target/*` 并放行 `target/devops-demo-service-0.1.0-SNAPSHOT.jar`；提交 `1fd5996` 后 #14 全构建通过。 |
| 部署前命名空间不存在、令牌失效 | 目标环境使用新的命名空间，旧 K3s 令牌到期 | 创建命名空间，补齐部署角色、绑定与拉取 Secret；轮换本机和 Jenkins 令牌。权限及 Chart 检查通过。 |
| 平台缺少部署结果 | 原回调只登记构建和镜像 | 增加部署状态、Release 名称及版本字段；校验完整关联信息，在同一事务中登记构建、镜像与部署，复用现有表。#17 三类记录一致；成功回调重放两次后镜像、部署各一条。 |
| #15 Helm 已安装但任务失败 | `JsonSlurperClassic` 被 Jenkins 脚本沙箱拒绝 | 改用 `helm history --max 1` 配合 `awk` 提取版本号，再通过 `readFile` 读取；下一次通过该阶段，无需扩大沙箱授权。 |
| #16 显示成功但 Pod 使用旧镜像 | 相同提交标签重复推送，`IfNotPresent` 复用旧缓存 | 部署镜像固定为 `repository:tag@digest`；#17 Pod 实际摘要与平台保存摘要一致。 |

## 6. 修改位置与代码交付状态

- [Docker HTTP 例外](/Users/vincent/.docker/daemon.json:10)：仅 `host.docker.internal:18082`。
- [Docker 代理配置](</Users/vincent/Library/Group Containers/group.com.docker/settings-store.json:50>)：沿用本机 `127.0.0.1:7890` 代理，Docker 改为手动模式并绕过本机仓库及原有内网地址。
- [测试服务构建上下文](/Users/vincent/Projects/AiCode/devops/devops-demo-service/.dockerignore:2)：允许镜像构建读取打包 JAR；提交 `1fd5996` 已推送 main，其他原有修改未提交。
- [流水线](/Users/vincent/Projects/AiCode/devops/devops-platform/infra/jenkins/Jenkinsfile.example:20)：部署回调、拉取地址、摘要固定、Helm 版本读取；最新提交 `c38ab79` 已推送 main。
- [回调事件](/Users/vincent/Projects/AiCode/devops/devops-platform/backend/src/main/java/com/vincent/devops/integration/jenkins/JenkinsCallbackEvent.java:15)：增加可选部署字段并保留旧构造方式。
- [回调校验](/Users/vincent/Projects/AiCode/devops/devops-platform/backend/src/main/java/com/vincent/devops/integration/jenkins/JenkinsCallbackVerifier.java:50)：部署结果关联完整镜像、Release 与版本。
- [回调写入](/Users/vincent/Projects/AiCode/devops/devops-platform/backend/src/main/java/com/vincent/devops/integration/jenkins/JenkinsCallbackController.java:33)：构建、镜像及部署登记纳入同一事务；重复回调复用已有记录。
- [控制器测试](/Users/vincent/Projects/AiCode/devops/devops-platform/backend/src/test/java/com/vincent/devops/integration/jenkins/JenkinsCallbackControllerTest.java:26)、[校验测试](/Users/vincent/Projects/AiCode/devops/devops-platform/backend/src/test/java/com/vincent/devops/integration/jenkins/JenkinsCallbackVerifierTest.java:15)：验证部署登记顺序及缺失镜像拒绝路径。
- [Jenkins 说明](/Users/vincent/Projects/AiCode/devops/devops-platform/infra/jenkins/README.md:5)、[实施计划](/Users/vincent/Projects/AiCode/devops/devops-platform/docs/IMPLEMENTATION_PLAN.md:5)：同步最新本机验收状态；早期记录按其原日期解读。

后端相关文件包含本任务之前的未提交改动，本次保留并未自动提交；当前后端运行工作区代码，不能将已推送流水线理解为后端代码也已全部推送。

## 7. 备份、恢复与限制

备份均位于 `/Users/vincent/.codex/backups/`，权限 600：

- `docker--daemon.json--20261111-030208-before-nexus-http.bak`。
- `docker--settings-store.json--20261111-030530-before-local-proxy-bypass.bak`。
- `k3s--jenkins-kubeconfig--20261111-032019-before-token-renewal.bak`。
- `jenkins--k3s-credential--20261111-032019-before-token-renewal.bak`。
- `jenkins--job-config--20261111-032313-before-deploy-verification.bak`。

Docker 恢复需还原对应配置并重启 Docker Desktop，会中断全部本机容器。已过期 K3s 令牌不能恢复使用；当前令牌有效至北京时间 2026-11-18 03:20:19，届时须同步轮换本机 kubeconfig 和 Jenkins 凭据。本次新建命名空间、角色和 Secret；未删除已有资源，应用可在同一命名空间按 Helm 历史回滚，回滚效果未实测。

已知限制：Jenkins `devops-platform` 实际拥有管理员权限、`admin` 缺少 Overall/Read，本次未调整；GitHub known_hosts 仍在 Agent 容器内，重建容器需恢复；Docker 登录会在 Agent 中保存认证配置，尚未配置凭据助手；启动期间探针出现短暂拒绝连接，最终 Ready 且零重启。未覆盖前端浏览器、外网入口、生产发布、故障注入与回滚演练。

## 8. 联调阶段的审查与清单

沿用 security-review、springboot-review 检查本次签名入口、事务及配置边界。执行代码审查、业务测试、数据库变更总清单；相关子清单包括通用质量、Java、Spring Boot、安全、测试代码、接口行为、权限、状态、回归，以及数据库事务、恢复和结果核验。未进行结构迁移，无需执行 DDL；未触发外部接口文档整理清单。普通代码以 Git 差异恢复，高风险配置保留独立备份。

以上为联调阶段的执行记录。本轮仅整理文档、核对实现及链接，未重新构建或部署，未重跑上述测试，也未提交、推送文档。

### 术语注解

**镜像摘要**¹：*镜像内容的唯一校验值；固定该值可确保实际运行的是本次验收的镜像。*
