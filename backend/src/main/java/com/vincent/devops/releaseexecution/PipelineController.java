package com.vincent.devops.releaseexecution;

import com.vincent.devops.common.ApiResponse;
import com.vincent.devops.releaseexecution.dto.PipelineRunResponse;
import com.vincent.devops.releaseexecution.service.ReleaseExecutionService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class PipelineController {
    private static final String BASE = "/projects/{p}/services/{s}/release-executions";
    private static final String RUN = BASE + "/pipeline-runs/{id}";
    private static final String ADMIN = "@projectAccessService.canManageRelease(authentication,#p)";
    private final JdbcTemplate db;
    private final PipelineOperations ops;
    private final ReleaseExecutionService service;

    public PipelineController(JdbcTemplate db, PipelineOperations ops, ReleaseExecutionService service) {
        this.db = db;
        this.ops = ops;
        this.service = service;
    }

    @GetMapping(RUN + "/details")
    @PreAuthorize("@projectAccessService.canRead(authentication,#p)")
    public ApiResponse<?> details(@PathVariable Long p, @PathVariable Long s, @PathVariable Long id) {
        var run = service.getPipelineRun(p,s,id);
        var extra = db.queryForMap("""
                SELECT retry_of::text AS parent, checked_at AS checked, sync_note AS note,
                       cancel_requested_at AS cancellation,
                       greatest(0,extract(epoch from coalesce(finished_at,localtimestamp)-coalesce(started_at,queued_at))::bigint) AS seconds,
                       status IN ('PENDING','RUNNING') AND queued_at < localtimestamp-interval '90 minutes' AS overdue
                FROM pipeline_run WHERE id=? AND project_id=? AND service_id=?
                """, id,p,s);
        extra.put("run", run);
        return ApiResponse.ok(extra);
    }

    @GetMapping(RUN + "/console")
    @PreAuthorize(ADMIN)
    public ApiResponse<?> console(@PathVariable Long p, @PathVariable Long s, @PathVariable Long id) {
        var run = service.getPipelineRun(p,s,id);
        var client = ops.monitor();
        var state = client.inspect(run);
        return ApiResponse.ok(Map.of("text", client.log(state), "stages", client.stages(state)));
    }

    @PostMapping(RUN + "/retry")
    @PreAuthorize(ADMIN)
    public ApiResponse<PipelineRunResponse> retry(@PathVariable Long p, @PathVariable Long s, @PathVariable Long id) {
        return ApiResponse.ok(ops.retry(p,s,id));
    }

    @PostMapping(RUN + "/cancel")
    @PreAuthorize(ADMIN)
    public ApiResponse<String> cancel(@PathVariable Long p, @PathVariable Long s, @PathVariable Long id) {
        ops.cancel(p,s,id);
        return ApiResponse.ok("取消已请求，等待 Jenkins 确认");
    }

    @PostMapping(RUN + "/sync")
    @PreAuthorize(ADMIN)
    public ApiResponse<String> sync(@PathVariable Long p, @PathVariable Long s, @PathVariable Long id) {
        return ApiResponse.ok(ops.sync(p,s,id));
    }

    @GetMapping(BASE + "/audit")
    @PreAuthorize(ADMIN)
    public ApiResponse<List<Map<String,Object>>> audit(@PathVariable Long p, @PathVariable Long s) {
        return ApiResponse.ok(db.queryForList("""
                SELECT created_at,actor,action,target_id::text AS target,outcome FROM release_audit
                 WHERE project_id=? AND service_id=? ORDER BY id DESC LIMIT 100
                """,p,s));
    }

    @GetMapping("/integrations/github/receipts")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<List<Map<String,Object>>> receipts() {
        return ApiResponse.ok(db.queryForList("""
                SELECT created_at,delivery_id,repository_key,outcome,matched_runs FROM webhook_receipt ORDER BY id DESC LIMIT 100
                """));
    }
}
