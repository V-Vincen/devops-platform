package com.vincent.devops.releaseexecution;

import com.vincent.devops.integration.jenkins.JenkinsMonitor;
import com.vincent.devops.releaseexecution.dto.CreatePipelineRunRequest;
import com.vincent.devops.releaseexecution.dto.PipelineRunResponse;
import com.vincent.devops.releaseexecution.dto.UpdatePipelineRunStatusRequest;
import com.vincent.devops.releaseexecution.service.ReleaseExecutionService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Service
@EnableScheduling
public class PipelineOperations {
    private final JdbcTemplate db;
    private final ReleaseExecutionService service;
    private final ReleaseJournal journal;
    private final ObjectProvider<JenkinsMonitor> monitors;

    public PipelineOperations(JdbcTemplate db, ReleaseExecutionService service, ReleaseJournal journal,
                              ObjectProvider<JenkinsMonitor> monitors) {
        this.db = db;
        this.service = service;
        this.journal = journal;
        this.monitors = monitors;
    }

    JenkinsMonitor monitor() {
        var monitor = monitors.getIfAvailable();
        if (monitor == null) throw new IllegalArgumentException("当前环境未接入 Jenkins");
        return monitor;
    }

    @Transactional
    public PipelineRunResponse retry(Long p, Long s, Long id) {
        var old = service.getPipelineRun(p, s, id);
        if (!Set.of("FAILED", "CANCELED").contains(old.status())) {
            throw new IllegalArgumentException("只能重试失败或已取消的构建");
        }
        var run = service.createPipelineRun(p, s, new CreatePipelineRunRequest(Long.valueOf(old.environmentId()),
                "RETRY", null, old.gitRef(), old.commitSha(), old.parameterSnapshot()));
        db.update("UPDATE pipeline_run SET retry_of=? WHERE id=?", id, Long.valueOf(run.id()));
        journal.record(p, s, Long.valueOf(run.id()), "RETRY", "来源构建 " + id);
        return run;
    }

    public void cancel(Long p, Long s, Long id) {
        var run = service.getPipelineRun(p, s, id);
        if (!active(run)) throw new IllegalArgumentException("构建已结束");
        var client = monitor();
        var state = client.inspect(run);
        if (!Set.of("PENDING","RUNNING").contains(state.status())) {
            throw new IllegalArgumentException("任务已结束，请核对状态");
        }
        int changed = db.update("""
                UPDATE pipeline_run SET cancel_requested_at=now()
                WHERE id=? AND status IN ('PENDING','RUNNING')
                AND (cancel_requested_at IS NULL OR cancel_requested_at < now()-interval '1 minute')
                """, id);
        if (changed == 0) throw new IllegalArgumentException("已提交取消或构建已结束");
        try {
            client.cancel(state);
        } catch (RuntimeException ex) {
            journal.record(p, s, id, "CANCEL", "未确认，请核对 Jenkins");
            throw ex;
        }
        journal.record(p, s, id, "CANCEL", "已请求，等待确认");
    }

    private boolean active(PipelineRunResponse run) {
        return "RUNNING".equals(run.status()) || "PENDING".equals(run.status());
    }

    public String sync(Long p, Long s, Long id) {
        var run = service.getPipelineRun(p, s, id);
        if (!active(run)) return "已结束";
        if (monitors.getIfAvailable() == null) return "当前环境未接入 Jenkins";
        String note;
        try {
            var state = monitor().inspect(run);
            String next = state.status();
            if ("PENDING".equals(run.status()) && "SUCCESS".equals(next)) {
                update(p, s, id, "RUNNING", state.number());
            }
            if (!next.equals(run.status()) && !next.equals("PENDING")) {
                update(p, s, id, next, state.number());
                journal.record(p, s, id, "SYNC", run.status() + " → " + next);
            }
            note = "Jenkins · " + state.stage();
        } catch (RuntimeException ex) {
            note = "核对未成功，请检查任务标识、连接和权限";
        }
        db.update("UPDATE pipeline_run SET checked_at=now(),sync_note=? WHERE id=?", note, id);
        return note;
    }

    private void update(Long p, Long s, Long id, String state, Long number) {
        service.updatePipelineRunStatus(p, s, id, new UpdatePipelineRunStatusRequest(
                state, null, number, null, "FAILED".equals(state) ? "Jenkins 返回失败，请查看控制台日志" : null));
    }

    @Scheduled(fixedDelayString = "${devops.pipeline.poll-ms:60000}", initialDelay = 30000)
    public void reconcile() {
        if (monitors.getIfAvailable() == null) return;
        var tasks = db.query("""
                SELECT project_id, service_id, id FROM pipeline_run
                WHERE status IN ('PENDING','RUNNING') AND jenkins_job_name IS NOT NULL
                  AND updated_at < now()-interval '1 minute'
                ORDER BY checked_at NULLS FIRST,id LIMIT 20
                """, (rs,n) -> new long[]{rs.getLong(1),rs.getLong(2),rs.getLong(3)});
        for (var task : tasks) {
            try {
                sync(task[0], task[1], task[2]);
            } catch (RuntimeException ex) {
                db.update("UPDATE pipeline_run SET checked_at=now(),sync_note='记录不可用' WHERE id=?", task[2]);
            }
        }
    }
}
