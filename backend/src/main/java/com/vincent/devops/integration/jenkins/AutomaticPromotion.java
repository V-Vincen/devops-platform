package com.vincent.devops.integration.jenkins;

import com.vincent.devops.releaseexecution.ReleaseJournal;
import com.vincent.devops.releaseexecution.dto.ImageArtifactResponse;
import com.vincent.devops.releaseexecution.dto.PromotionRequest;
import com.vincent.devops.releaseexecution.service.ReleaseExecutionService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

@Component
@ConditionalOnProperty(name="devops.integration.jenkins.deployment-enabled", havingValue="true")
public class AutomaticPromotion {
    private final ReleaseExecutionService service;
    private final JdbcTemplate db;
    private final ReleaseJournal journal;
    private final TransactionTemplate tx;

    public AutomaticPromotion(ReleaseExecutionService service, JdbcTemplate db, ReleaseJournal journal,
                              org.springframework.transaction.PlatformTransactionManager manager) {
        this.service = service;
        this.db = db;
        this.journal = journal;
        this.tx = new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener
    public void published(ImageArtifactResponse image) {
        Long project = Long.valueOf(image.projectId()), serviceId = Long.valueOf(image.serviceId());
        Long run = Long.valueOf(image.pipelineRunId());
        try {
            tx.executeWithoutResult(status -> {
                var targets = db.queryForList("""
                        SELECT r.environment_id FROM pipeline_run r JOIN service_environment_policy ep
                          ON ep.service_id=r.service_id AND ep.environment_id=r.environment_id
                        WHERE r.id=? AND r.trigger_type='WEBHOOK' AND ep.status='ACTIVE' AND NOT ep.deleted
                          AND ep.release_policy='AUTO_BUILD_AUTO_DEPLOY' AND ep.helm_chart_path IS NOT NULL
                          AND NOT EXISTS (SELECT 1 FROM deployment_record d WHERE d.pipeline_run_id=r.id AND d.environment_id=r.environment_id)
                        """,Long.class,run);
                if (targets.isEmpty()) return;
                var request = new PromotionRequest(UUID.randomUUID().toString(),Long.valueOf(image.id()),targets.getFirst(),null);
                var id = service.promote(project,serviceId,request,"[Webhook]");
                journal.record(project,serviceId,Long.valueOf(id),"AUTO_DEPLOY","已申请");
            });
        } catch (RuntimeException ex) {
            tx.executeWithoutResult(status -> journal.record(project,serviceId,run,"AUTO_DEPLOY","未提交，请核对并发任务和目标策略"));
        }
    }
}
