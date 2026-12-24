package com.vincent.devops.releaseexecution;

import com.vincent.devops.auth.security.DevopsUserPrincipal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class ReleaseJournal {
    private final JdbcTemplate db;

    public ReleaseJournal(JdbcTemplate db) {
        this.db = db;
    }

    public void record(Long project, Long service, Long target, String action, String outcome) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        String actor = auth == null ? "system" :
                auth.getPrincipal() instanceof DevopsUserPrincipal user ? user.username() : auth.getName();
        db.update("""
                INSERT INTO release_audit(project_id,service_id,target_id,actor,action,outcome)
                VALUES (?,?,?,left(?,255),?,?)
                """, project, service, target, actor, action, outcome);
    }

    public void receipt(String delivery, String repo, String outcome, String runs) {
        db.update("""
                INSERT INTO webhook_receipt(delivery_id,repository_key,outcome,matched_runs)
                VALUES (left(?,255),left(?,255),?,left(?,4000))
                """, delivery, repo, outcome, runs);
    }
}
