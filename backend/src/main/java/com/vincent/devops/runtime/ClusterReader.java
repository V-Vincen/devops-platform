package com.vincent.devops.runtime;

import com.vincent.devops.runtime.RuntimeController.*;
import io.fabric8.kubernetes.api.model.*;
import io.fabric8.kubernetes.client.*;
import io.fabric8.kubernetes.client.Config;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;

import java.io.File;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

@Component
@ConditionalOnProperty(name="devops.runtime.mode", havingValue="kubernetes")
@PreAuthorize("hasRole('ADMIN')")
public class ClusterReader {
    private final KubernetesClient client;
    private final Long environment;
    private final Target binding;

    ClusterReader(@Value("${devops.runtime.environment}") Long environment,
                  @Value("${devops.runtime.cluster}") String cluster,
                  @Value("${devops.runtime.namespace}") String namespace,
                  @Value("${devops.runtime.kubeconfig}") String file) {
        this.environment = environment;
        binding = new Target(cluster, namespace);
        Config config = Config.fromKubeconfig(new File(file));
        if (cluster.isBlank() || !namespace.matches("[a-z0-9][a-z0-9-]{0,62}")
                || config.isTrustCerts() || !config.getMasterUrl().startsWith("https://"))
            throw new IllegalArgumentException("请配置有效的命名空间和可信 HTTPS 集群");
        config.setRequestTimeout(3000);
        config.setConnectionTimeout(2000);
        config.setRequestRetryBackoffLimit(0);
        client = new KubernetesClientBuilder().withConfig(config).build();
    }

    @PreDestroy
    void close() { client.close(); }

    private String namespace(Long env, Target target) {
        if (!environment.equals(env) || !binding.equals(target))
            throw new AccessDeniedException("环境未绑定");
        return binding.namespace();
    }

    public Snapshot snapshot(Long env, Target target) {
        String ns = namespace(env, target);
        try {
            var workloads = client.apps().deployments().inNamespace(ns).list().getItems().stream()
                    .map(d -> new Workload(d.getMetadata().getName(),
                            String.join(", ", d.getSpec().getTemplate().getSpec().getContainers().stream()
                                    .map(Container::getImage).toList()),
                            d.getStatus() == null ? 0 : Objects.requireNonNullElse(d.getStatus().getReadyReplicas(), 0),
                            Objects.requireNonNullElse(d.getSpec().getReplicas(), 1))).toList();
            var pods = client.pods().inNamespace(ns).list().getItems().stream().map(ClusterReader::pod).toList();
            var events = client.v1().events().inNamespace(ns).list().getItems().stream()
                    .map(e -> new Notice(Objects.toString(e.getLastTimestamp(), e.getMetadata().getCreationTimestamp()),
                            e.getType(), e.getInvolvedObject() == null ? "" : e.getInvolvedObject().getName(),
                            e.getReason(), RuntimeController.mask(e.getMessage())))
                    .sorted(Comparator.comparing(Notice::time, Comparator.nullsLast(Comparator.reverseOrder())))
                    .limit(100).toList();
            return new Snapshot("kubernetes", workloads, pods, events);
        } catch (KubernetesClientException ex) {
            throw new IllegalArgumentException("读取集群失败，请检查连接与只读权限");
        }
    }

    static Instance pod(Pod pod) {
        PodStatus status = pod.getStatus() == null ? new PodStatus() : pod.getStatus();
        List<ContainerStatus> states = Objects.requireNonNullElse(status.getContainerStatuses(), List.of());
        boolean ready = status.getConditions() != null && status.getConditions().stream()
                .anyMatch(c -> "Ready".equals(c.getType()) && "True".equals(c.getStatus()));
        String phase = states.stream().map(ContainerStatus::getState).filter(Objects::nonNull)
                .map(ContainerState::getWaiting).filter(Objects::nonNull)
                .map(ContainerStateWaiting::getReason).filter(Objects::nonNull).findFirst()
                .orElse(Objects.toString(status.getPhase(), "Unknown"));
        return new Instance(pod.getMetadata().getName(), phase, ready,
                states.stream().mapToInt(s -> Objects.requireNonNullElse(s.getRestartCount(), 0)).sum(),
                pod.getSpec().getContainers().stream().map(Container::getName).toList());
    }

    public String logs(Long env, Target target, String pod, String container, int lines, boolean previous) {
        String ns = namespace(env, target);
        try {
            // Fabric8 DSL 不能同时串联 terminated 和 limitBytes，使用同一只读客户端请求日志端点。
            return client.raw("/api/v1/namespaces/" + ns + "/pods/" + pod + "/log?container=" + container
                    + "&previous=" + previous + "&tailLines=" + lines + "&limitBytes=262144");
        } catch (KubernetesClientException ex) {
            throw new IllegalArgumentException("日志暂不可用，请核对容器、重启记录和日志权限");
        }
    }
}
