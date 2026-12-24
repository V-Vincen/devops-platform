package com.vincent.devops.integration.jenkins;

import com.vincent.devops.releaseexecution.dto.UpdateDeploymentStatusRequest;
import com.vincent.devops.releaseexecution.event.PromotionReady;
import com.vincent.devops.releaseexecution.service.ReleaseExecutionService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

/** 只允许显式配置的独立发布 Job 消费制品，禁止回退到构建 Job。 */
@Component
public class PromotionListener {
    private final JenkinsBuildDispatcher dispatcher;
    private final ReleaseExecutionService service;
    private final boolean enabled;
    private final String job;

    public PromotionListener(JenkinsBuildDispatcher dispatcher, ReleaseExecutionService service,
                             @Value("${devops.integration.jenkins.deployment-enabled:false}") boolean enabled,
                             @Value("${devops.integration.jenkins.promotion-job:}") String job) {
        this.dispatcher = dispatcher;
        this.service = service;
        this.enabled = enabled;
        this.job = job;
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void dispatch(PromotionReady event) {
        if (!enabled || !dispatcher.isEnabled() || job.isBlank()) {
            service.updateDeploymentStatus(event.projectId(), event.serviceId(), event.deploymentId(),
                    new UpdateDeploymentStatusRequest("CANCELED", null, "未启用 Jenkins 发布或未配置独立发布任务"));
            return;
        }
        try {
            if (job.equals(dispatcher.jobName())) throw new IllegalStateException("发布 Job 必须独立");
            dispatcher.dispatch(job, event.parameters());
        } catch (RuntimeException ex) {
            service.updateDeploymentStatus(event.projectId(), event.serviceId(), event.deploymentId(),
                    new UpdateDeploymentStatusRequest("FAILED", null, "发布任务派发异常，请先核对 Jenkins 队列"));
        }
    }
}
