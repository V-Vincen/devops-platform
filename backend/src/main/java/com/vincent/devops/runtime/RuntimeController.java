package com.vincent.devops.runtime;

import com.vincent.devops.common.ApiResponse;
import com.vincent.devops.common.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/v1/projects/{project}/environments/{env}/runtime")
@PreAuthorize("@projectAccessService.canRead(authentication,#project)")
public class RuntimeController {
    record Workload(String name, String image, int ready, int desired) {}
    record Instance(String name, String phase, boolean ready, int restarts, List<String> containers) {}
    record Notice(String time, String type, String target, String reason, String message) {}
    record Snapshot(String mode, List<Workload> workloads, List<Instance> pods, List<Notice> events) {}
    record Target(String cluster, String namespace) {}

    private final JdbcTemplate db;
    private final Optional<ClusterReader> reader;
    private final String mode;

    RuntimeController(JdbcTemplate db, Optional<ClusterReader> reader,
                      @Value("${devops.runtime.mode:disabled}") String mode) {
        this.db = db;
        this.reader = reader;
        this.mode = mode;
    }

    private Target target(Long project, Long env) {
        var rows = db.query("""
                SELECT cluster_name, namespace FROM environment e JOIN project p ON p.id=e.project_id
                WHERE e.id=? AND p.id=? AND NOT e.deleted AND NOT p.deleted
                  AND e.status='ACTIVE' AND p.status='ACTIVE'
                """, (rs, n) -> new Target(rs.getString(1), rs.getString(2)), env, project);
        if (rows.isEmpty()) throw new ResourceNotFoundException("项目或环境不可用");
        return rows.getFirst();
    }

    @GetMapping
    public ApiResponse<Snapshot> snapshot(@PathVariable Long project, @PathVariable Long env) {
        var target = target(project, env);
        if ("mock".equals(mode)) return ApiResponse.ok(demo());
        return ApiResponse.ok(reader.map(r -> r.snapshot(env, target))
                .orElseGet(() -> new Snapshot("disabled", List.of(), List.of(), List.of())));
    }

    @GetMapping("/logs")
    public ApiResponse<String> logs(@PathVariable Long project, @PathVariable Long env,
                                    @RequestParam String pod, @RequestParam String container,
                                    @RequestParam(defaultValue="500") int lines,
                                    @RequestParam(defaultValue="false") boolean previous) {
        var target = target(project, env);
        if (lines < 1 || lines > 2000 || !pod.matches("[a-z0-9][a-z0-9.-]{0,252}")
                || !container.matches("[a-z0-9][a-z0-9-]{0,62}"))
            throw new IllegalArgumentException("容器名称或行数无效");
        if ("mock".equals(mode)) {
            var instance = demo().pods().stream().filter(p -> p.name().equals(pod) && p.containers().contains(container))
                    .findFirst().orElseThrow(() -> new ResourceNotFoundException("实例不存在"));
            if (previous && instance.restarts() == 0) return ApiResponse.ok("");
            String log = "10:23:01 INFO  " + pod + " started\n" + (instance.ready()
                    ? "10:23:02 INFO  Readiness probe passed"
                    : "10:23:05 WARN  Connection timeout\n10:23:08 ERROR Database unavailable password=demo");
            var all = log.lines().toList();
            return ApiResponse.ok(mask(String.join("\n", all.subList(Math.max(0, all.size()-lines), all.size()))));
        }
        return ApiResponse.ok(mask(reader.orElseThrow(() -> new AccessDeniedException("运行监控未开启"))
                .logs(env, target, pod, container, lines, previous)));
    }

    // 丢弃敏感字段所在行的内容，避免带空格或引号的值部分泄露。
    private static final Pattern SENSITIVE = Pattern.compile(
            "(?i)password|passwd|secret|token|authorization|bearer\\s|api[_-]?key|cookie|private key|://[^\\s/]+@");
    static String mask(String text) {
        if (text == null) return "";
        return text.lines().map(line -> SENSITIVE.matcher(line).find() ? "[敏感内容已隐藏]" : line)
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private Snapshot demo() {
        return new Snapshot("mock", List.of(new Workload("gateway", "demo/gateway:v1.2", 1, 1),
                new Workload("order", "demo/order:v2.1", 1, 2)), List.of(
                new Instance("gateway-7d8f9", "Running", true, 0, List.of("gateway")),
                new Instance("order-f8d21", "Running", true, 0, List.of("application")),
                new Instance("order-75bc1", "CrashLoopBackOff", false, 4, List.of("application"))),
                List.of(new Notice("10:23:08", "Warning", "order-75bc1", "BackOff", "容器反复退出，等待重启"),
                        new Notice("10:23:01", "Normal", "gateway-7d8f9", "Started", "容器启动成功")));
    }
}
