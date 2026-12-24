package com.vincent.devops.releaseconfig.controller;

import com.vincent.devops.common.ApiResponse;
import com.vincent.devops.releaseconfig.dto.ReleaseConfigurationResponse;
import com.vincent.devops.releaseconfig.dto.UpdateReleaseConfigurationRequest;
import com.vincent.devops.releaseconfig.service.ReleaseConfigurationService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 项目内微服务的仓库、构建和环境发布策略接口。 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/services/{serviceId}/release-configuration")
public class ReleaseConfigurationController {
    private final ReleaseConfigurationService service;

    private final org.springframework.jdbc.core.JdbcTemplate db;
    private final tools.jackson.databind.json.JsonMapper json;

    public ReleaseConfigurationController(ReleaseConfigurationService service, org.springframework.jdbc.core.JdbcTemplate db,
                                          tools.jackson.databind.json.JsonMapper json) {
        this.db = db;
        this.json = json;
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("@projectAccessService.canRead(authentication, #projectId)")
    public ApiResponse<ReleaseConfigurationResponse> get(@PathVariable Long projectId, @PathVariable Long serviceId) {
        return ApiResponse.ok(service.get(projectId, serviceId));
    }

    @org.springframework.transaction.annotation.Transactional
    @PutMapping
    @PreAuthorize("@projectAccessService.canManageRelease(authentication, #projectId)")
    public ApiResponse<ReleaseConfigurationResponse> update(@PathVariable Long projectId, @PathVariable Long serviceId,
                                                            @Valid @RequestBody UpdateReleaseConfigurationRequest request) {
        var before = auditSnapshot(service.get(projectId, serviceId));
        var updated = service.update(projectId, serviceId, request);
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        db.update("""
                INSERT INTO release_audit(project_id,service_id,target_id,actor,action,outcome,before_config,after_config)
                VALUES (?,?,?,?,'CONFIG','修改发布配置',?::jsonb,?::jsonb)
                """,projectId,serviceId,serviceId,com.vincent.devops.releaseexecution.ReleaseReview.user(auth).username(),
                before,auditSnapshot(updated));
        return ApiResponse.ok(updated);
    }

    private String auditSnapshot(ReleaseConfigurationResponse config) {
        var node = json.valueToTree(config).deepCopy();
        if (node instanceof tools.jackson.databind.node.ObjectNode object) {
            object.remove("credentialReference");
            object.remove("buildCommand");
            object.remove("cloneUrl");
        }
        return json.writeValueAsString(node);
    }
}
