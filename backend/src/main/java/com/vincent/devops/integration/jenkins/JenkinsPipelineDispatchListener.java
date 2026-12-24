package com.vincent.devops.integration.jenkins;

import com.vincent.devops.environment.domain.EnvironmentEntity;
import com.vincent.devops.environment.service.EnvironmentService;
import com.vincent.devops.releaseconfig.dto.ReleaseConfigurationResponse;
import com.vincent.devops.releaseconfig.service.ReleaseConfigurationService;
import com.vincent.devops.releaseexecution.dto.PipelineRunResponse;
import com.vincent.devops.releaseexecution.dto.UpdatePipelineRunStatusRequest;
import com.vincent.devops.releaseexecution.event.PipelineRunCreatedEvent;
import com.vincent.devops.releaseexecution.service.ReleaseExecutionService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 在构建记录提交后调度 Jenkins。
 *
 * <p>调度失败被记录为构建失败而不是抛回创建接口，调用方始终可以从平台查询到失败原因；
 * 调度未启用时保持 PENDING，支持人工或后续执行器接管。</p>
 */
@Component
public class JenkinsPipelineDispatchListener {
    private final boolean deploymentEnabled;
    private final JenkinsBuildDispatcher dispatcher;
    private final ReleaseExecutionService releaseExecutionService;
    private final ReleaseConfigurationService releaseConfigurationService;
    private final EnvironmentService environmentService;

    public JenkinsPipelineDispatchListener(JenkinsBuildDispatcher dispatcher,
                                           ReleaseExecutionService releaseExecutionService,
                                           ReleaseConfigurationService releaseConfigurationService,
                                           EnvironmentService environmentService,
            @org.springframework.beans.factory.annotation.Value("${devops.integration.jenkins.deployment-enabled:false}") boolean deploymentEnabled) {
        this.deploymentEnabled = deploymentEnabled;
        this.dispatcher = dispatcher;
        this.releaseExecutionService = releaseExecutionService;
        this.releaseConfigurationService = releaseConfigurationService;
        this.environmentService = environmentService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void onPipelineRunCreated(PipelineRunCreatedEvent event) {
        if (!dispatcher.isEnabled()) {
            return;
        }
        PipelineRunResponse run = releaseExecutionService.getPipelineRun(event.projectId(), event.serviceId(), event.pipelineRunId());
        if (!"PENDING".equals(run.status())) {
            return;
        }
        JenkinsBuildTriggerResult result;
        try {
            ReleaseConfigurationResponse configuration = releaseConfigurationService.get(event.projectId(), event.serviceId());
            EnvironmentEntity environment = environmentService.get(event.projectId(), event.environmentId());
            result = dispatcher.dispatch(buildParameters(event, run, configuration, environment));
        } catch (RuntimeException exception) {
            releaseExecutionService.updatePipelineRunStatus(event.projectId(), event.serviceId(), event.pipelineRunId(),
                    new UpdatePipelineRunStatusRequest("FAILED", safeJobName(), null, null,
                            "Jenkins 构建触发失败，请检查 Jenkins 连接、Job 配置和回调地址"));
            return;
        }
        releaseExecutionService.updatePipelineRunStatus(event.projectId(), event.serviceId(), event.pipelineRunId(),
                new UpdatePipelineRunStatusRequest("PENDING", dispatcher.jobName(), null, result.queueUrl(), null));
    }

    private Map<String, String> buildParameters(PipelineRunCreatedEvent event, PipelineRunResponse run,
                                                        ReleaseConfigurationResponse configuration, EnvironmentEntity environment) {
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("PROJECT_ID", event.projectId().toString());
        parameters.put("SERVICE_ID", event.serviceId().toString());
        parameters.put("PIPELINE_RUN_ID", event.pipelineRunId().toString());
        parameters.put("REPOSITORY_URL", configuration.cloneUrl());
        if (configuration.credentialReference() != null && !configuration.credentialReference().isBlank()) {
            parameters.put("GIT_CREDENTIALS_ID", configuration.credentialReference());
        }
        parameters.put("GIT_REF", run.gitRef().startsWith("refs/") ? run.gitRef() : "refs/heads/" + run.gitRef());
        if (run.commitSha() != null && !run.commitSha().isBlank()) {
            parameters.put("COMMIT_SHA", run.commitSha());
        }
        parameters.put("BUILD_TYPE", configuration.buildType());
        parameters.put("BUILD_WORKDIR", configuration.buildWorkdir());
        parameters.put("DOCKERFILE_PATH", configuration.dockerfilePath());
        parameters.put("DOCKER_CONTEXT_PATH", configuration.dockerContextPath());
        parameters.put("IMAGE_REPOSITORY", configuration.imageRepository());
        parameters.put("ENVIRONMENT_CODE", environment.getCode());
        if (environment.getNamespace() != null && !environment.getNamespace().isBlank()) {
            parameters.put("K8S_NAMESPACE", environment.getNamespace());
        }
        parameters.put("DEPLOY_ENABLED", "false");
        if (!"WEBHOOK".equals(run.triggerType()) || !deploymentEnabled || !"ACTIVE".equals(environment.getStatus())) {
            return parameters;
        }
        configuration.environmentPolicies().stream()
                .filter(p -> event.environmentId().toString().equals(p.environmentId()))
                .filter(p -> "ACTIVE".equals(p.status()) && "AUTO_BUILD_AUTO_DEPLOY".equals(p.releasePolicy()))
                .filter(p -> p.helmChartPath() != null && p.helmReleaseName() != null)
                .filter(p -> parameters.containsKey("K8S_NAMESPACE"))
                .findFirst().ifPresent(p -> {
                    parameters.put("HELM_CHART_PATH", p.helmChartPath());
                    parameters.put("HELM_RELEASE_NAME", p.helmReleaseName());
                    parameters.put("APPROVAL_REQUIRED", Boolean.toString(p.approvalRequired()));
                    parameters.put("DEPLOY_ENABLED", "true");
                });
        return parameters;
    }

    private String safeJobName() {
        try {
            return dispatcher.jobName();
        } catch (RuntimeException exception) {
            return null;
        }
    }
}
