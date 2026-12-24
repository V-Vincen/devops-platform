package com.vincent.devops.releaseexecution.controller;

import com.vincent.devops.releaseexecution.dto.PromotionRequest;
import com.vincent.devops.common.ApiResponse;
import com.vincent.devops.releaseexecution.ReleaseJournal;
import com.vincent.devops.releaseexecution.ReleaseReview;
import org.springframework.security.core.Authentication;
import com.vincent.devops.releaseexecution.dto.CreateDeploymentRequest;
import com.vincent.devops.releaseexecution.dto.CreateImageArtifactRequest;
import com.vincent.devops.releaseexecution.dto.CreatePipelineRunRequest;
import com.vincent.devops.releaseexecution.dto.DeploymentResponse;
import com.vincent.devops.releaseexecution.dto.ImageArtifactResponse;
import com.vincent.devops.releaseexecution.dto.PipelineRunResponse;
import com.vincent.devops.releaseexecution.dto.UpdateDeploymentStatusRequest;
import com.vincent.devops.releaseexecution.dto.UpdateImageArtifactStatusRequest;
import com.vincent.devops.releaseexecution.dto.UpdatePipelineRunStatusRequest;
import com.vincent.devops.releaseexecution.service.ReleaseExecutionService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 平台内部执行记录接口；不直接暴露 Jenkins、镜像仓库或 K3s 客户端。 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/services/{serviceId}/release-executions")
public class ReleaseExecutionController {
    private final ReleaseExecutionService service;
    private final ReleaseJournal journal;
    private final ReleaseReview review;

    public ReleaseExecutionController(ReleaseExecutionService service, ReleaseJournal journal, ReleaseReview review) {
        this.review = review;
        this.journal = journal;
        this.service = service;
    }

    @org.springframework.transaction.annotation.Transactional
    @PostMapping("/pipeline-runs")
    @PreAuthorize("@projectAccessService.canManageRelease(authentication, #projectId)")
    public ApiResponse<PipelineRunResponse> createPipelineRun(@PathVariable Long projectId, @PathVariable Long serviceId,
                                                               @Valid @RequestBody CreatePipelineRunRequest request) {
        if (!"MANUAL".equals(request.triggerType()) || request.externalEventId() != null) {
            throw new IllegalArgumentException("请通过对应入口重试或提交外部事件");
        }
        var run = service.createPipelineRun(projectId, serviceId, request);
        journal.record(projectId, serviceId, Long.valueOf(run.id()), "BUILD", "已提交");
        return ApiResponse.ok(run);
    }

    @GetMapping("/pipeline-runs")
    @PreAuthorize("@projectAccessService.canRead(authentication, #projectId)")
    public ApiResponse<List<PipelineRunResponse>> listPipelineRuns(@PathVariable Long projectId, @PathVariable Long serviceId,
                                                                   @RequestParam(required = false) String status) {
        return ApiResponse.ok(service.listPipelineRuns(projectId, serviceId, status));
    }

    @GetMapping("/pipeline-runs/{pipelineRunId}")
    @PreAuthorize("@projectAccessService.canRead(authentication, #projectId)")
    public ApiResponse<PipelineRunResponse> getPipelineRun(@PathVariable Long projectId, @PathVariable Long serviceId,
                                                           @PathVariable Long pipelineRunId) {
        return ApiResponse.ok(service.getPipelineRun(projectId, serviceId, pipelineRunId));
    }

    @PatchMapping("/pipeline-runs/{pipelineRunId}/status")
    @PreAuthorize("@projectAccessService.canManageRelease(authentication, #projectId)")
    public ApiResponse<PipelineRunResponse> updatePipelineRunStatus(
            @PathVariable Long projectId, @PathVariable Long serviceId, @PathVariable Long pipelineRunId,
            @Valid @RequestBody UpdatePipelineRunStatusRequest request
    ) {
        return ApiResponse.ok(service.updatePipelineRunStatus(projectId, serviceId, pipelineRunId, request));
    }

    @PostMapping("/pipeline-runs/{pipelineRunId}/image-artifacts")
    @PreAuthorize("@projectAccessService.canManageRelease(authentication, #projectId)")
    public ApiResponse<ImageArtifactResponse> createImageArtifact(
            @PathVariable Long projectId, @PathVariable Long serviceId, @PathVariable Long pipelineRunId,
            @Valid @RequestBody CreateImageArtifactRequest request
    ) {
        return ApiResponse.ok(service.createImageArtifact(projectId, serviceId, pipelineRunId, request));
    }

    @GetMapping("/image-artifacts")
    @PreAuthorize("@projectAccessService.canRead(authentication, #projectId)")
    public ApiResponse<List<ImageArtifactResponse>> listImageArtifacts(@PathVariable Long projectId, @PathVariable Long serviceId) {
        return ApiResponse.ok(service.listImageArtifacts(projectId, serviceId));
    }

    @PatchMapping("/image-artifacts/{imageArtifactId}/status")
    @PreAuthorize("@projectAccessService.canManageRelease(authentication, #projectId)")
    public ApiResponse<ImageArtifactResponse> updateImageArtifactStatus(
            @PathVariable Long projectId, @PathVariable Long serviceId, @PathVariable Long imageArtifactId,
            @Valid @RequestBody UpdateImageArtifactStatusRequest request
    ) {
        return ApiResponse.ok(service.updateImageArtifactStatus(projectId, serviceId, imageArtifactId, request));
    }

    @PostMapping("/pipeline-runs/{pipelineRunId}/deployments")
    @PreAuthorize("@projectAccessService.canManageRelease(authentication, #projectId)")
    public ApiResponse<DeploymentResponse> createDeployment(
            @PathVariable Long projectId, @PathVariable Long serviceId, @PathVariable Long pipelineRunId,
            @Valid @RequestBody CreateDeploymentRequest request
    ) {
        return ApiResponse.ok(service.createDeployment(projectId, serviceId, pipelineRunId, request));
    }

    @GetMapping("/deployments")
    @PreAuthorize("@projectAccessService.canRead(authentication, #projectId)")
    public ApiResponse<List<DeploymentResponse>> listDeployments(@PathVariable Long projectId, @PathVariable Long serviceId) {
        return ApiResponse.ok(service.listDeployments(projectId, serviceId));
    }

    @PatchMapping("/deployments/{deploymentId}/status")
    @PreAuthorize("@projectAccessService.canManageRelease(authentication, #projectId)")
    public ApiResponse<DeploymentResponse> updateDeploymentStatus(
            @PathVariable Long projectId, @PathVariable Long serviceId, @PathVariable Long deploymentId,
            @Valid @RequestBody UpdateDeploymentStatusRequest request
    ) {
        return ApiResponse.ok(service.updateDeploymentStatus(projectId, serviceId, deploymentId, request));
    }

    @org.springframework.transaction.annotation.Transactional
    @PostMapping("/promotions")
    @PreAuthorize("@projectAccessService.canRead(authentication, #projectId)")
    public ApiResponse<String> promote(@PathVariable Long projectId, @PathVariable Long serviceId,
                                       @Valid @RequestBody PromotionRequest request, Authentication principal) {
        if (!review.allowed(principal,projectId,request.environmentId(),false)) {
            throw new org.springframework.security.access.AccessDeniedException("无目标环境发布权限");
        }
        var id = service.promote(projectId, serviceId, request, ReleaseReview.user(principal).username());
        journal.record(projectId, serviceId, Long.valueOf(id), request.previousDeploymentId() == null ? "DEPLOY" : "ROLLBACK", "已登记");
        return ApiResponse.ok(id);
    }
}
