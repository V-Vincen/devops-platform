# V12.1 运行管理

入口为左侧「运行管理」或 `/runtime`。复用现有后端、前端和项目环境表，无需迁移或额外服务。

| DEVOPS_RUNTIME_MODE | 数据范围 |
|---|---|
| disabled（默认） | 不创建集群客户端 |
| mock | 有权访问该项目的成员可查看固定样例，每个环境使用相同样例 |
| kubernetes | 仅管理员可读取一个明确绑定的环境所在的整个命名空间 |

## 本地接入

在可信机器上配置专用只读 kubeconfig。使用独立命名空间，避免暴露其他业务的 Pod 和日志。请勿使用 K3s 管理员凭据。仅通过命名空间 Role 和 RoleBinding 授权以下操作。

| API 组 | 资源 | 动作 |
|---|---|---|
| apps | deployments | list |
| 核心组 | pods、events | list |
| 核心组 | pods/log | get |

后端环境变量示例（将示例值换为自己的环境配置）

```sh
DEVOPS_RUNTIME_MODE=kubernetes
DEVOPS_RUNTIME_ENVIRONMENT=123456789
DEVOPS_RUNTIME_CLUSTER=local-k3s
DEVOPS_RUNTIME_NAMESPACE=mall-test
DEVOPS_RUNTIME_KUBECONFIG=/run/secrets/runtime-kubeconfig
```

环境 ID、集群名称和命名空间必须与平台记录完全一致。客户端使用指定文件的当前上下文。集群名称是平台绑定标识，请另行核对上下文、HTTPS 地址、CA 和只读身份。凭据文件只读挂载，切勿提交到仓库。修改后重启后端。

## 验收与边界

1. mock 模式打开运行管理，核对两个 Deployment、三个 Pod 和一个告警。进入异常 Pod，查看当前和上次日志、过滤及下载。切换环境后应清除原日志。
2. 本地用管理员核对就绪副本、Pod 重启次数和事件。普通成员或未绑定环境应无法读取真实数据。关闭模式后检查页面提示。
3. 可见页面默认每 30 秒刷新，日志页只刷新所选容器。离开页面停止轮询。日志默认 500 行，最多 2000 行，请求限制 256 KiB。下载仅包含本次读取的脱敏文本。敏感字段匹配不能覆盖所有秘密，业务自身也应避免输出凭据。
4. 适用于小规模命名空间。当前读取全部 Deployment、Pod 和核心组事件，事件按时间倒序展示最近 100 条，警告数仅覆盖这些事件。未就绪包含尚未启动或已完成的实例。未采集 CPU、内存、历史趋势，未开放写操作。
