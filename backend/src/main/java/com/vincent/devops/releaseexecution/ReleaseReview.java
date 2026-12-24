package com.vincent.devops.releaseexecution;

import com.vincent.devops.auth.security.DevopsUserPrincipal;
import com.vincent.devops.auth.security.ProjectAccessService;
import com.vincent.devops.releaseexecution.event.PromotionCreated;
import com.vincent.devops.releaseexecution.event.PromotionReady;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.Objects;

@Service
public class ReleaseReview {
    private final JdbcTemplate db;
    private final JsonMapper json;
    private final ApplicationEventPublisher events;
    private final ReleaseJournal journal;
    private final ProjectAccessService access;

    public ReleaseReview(JdbcTemplate db, JsonMapper json, ApplicationEventPublisher events,
                         ReleaseJournal journal, ProjectAccessService access) {
        this.db = db;
        this.json = json;
        this.events = events;
        this.journal = journal;
        this.access = access;
    }

    public static DevopsUserPrincipal user(Authentication auth) {
        if (auth != null && auth.getPrincipal() instanceof DevopsUserPrincipal u) return u;
        throw new AccessDeniedException("需要登录");
    }

    public boolean allowed(Authentication auth, Long project, Long env, boolean review) {
        if (access.isAdmin(auth)) return true;
        return Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM release_grant g
                  JOIN sys_user_project m ON m.id=g.membership_id AND NOT m.deleted
                  JOIN sys_user u ON u.id=m.user_id AND NOT u.deleted AND u.status='ACTIVE'
                  JOIN environment e ON e.id=g.environment_id AND e.project_id=m.project_id AND NOT e.deleted
                  WHERE m.project_id=? AND m.user_id=? AND g.environment_id=?
                    AND CASE WHEN ? THEN g.can_review ELSE g.can_request END)
                """, Boolean.class, project,user(auth).userId(),env,review));
    }

    // 与插入发布记录同一事务。唯一索引仲裁同服务、同环境的并发请求。
    @EventListener
    public void submitted(PromotionCreated event) {
        var row = db.queryForMap("""
                SELECT d.environment_id,d.requested_by,p.approval_required,p.release_policy,e.cluster_name
                  FROM deployment_record d JOIN service_environment_policy p
                    ON p.service_id=d.service_id AND p.environment_id=d.environment_id AND NOT p.deleted
                  JOIN environment e ON e.id=d.environment_id
                 WHERE d.id=? AND p.status='ACTIVE' AND e.status='ACTIVE' AND NOT e.deleted
                 FOR SHARE OF p,e
                """,event.deploymentId());
        var snapshot = new java.util.LinkedHashMap<String,Object>();
        snapshot.put("parameters",event.parameters());
        snapshot.put("policy",row.get("release_policy"));
        snapshot.put("approvalRequired",row.get("approval_required"));
        snapshot.put("cluster",row.get("cluster_name"));
        boolean waiting = Boolean.TRUE.equals(row.get("approval_required"));
        db.update("UPDATE deployment_record SET review_state=?,release_snapshot=?::jsonb WHERE id=?",
                waiting ? "WAITING" : "EXEMPT",json.writeValueAsString(snapshot),event.deploymentId());
        if (!waiting) events.publishEvent(new PromotionReady(event.projectId(),event.serviceId(),
                event.deploymentId(),event.parameters()));
    }

    @Transactional
    public void decide(Authentication auth, Long project, Long id, boolean approve, String note) {
        var rows = db.queryForList("""
                SELECT service_id, environment_id, requested_by, review_state, status,
                       (release_snapshot->'parameters')::text AS params
                  FROM deployment_record WHERE id=? AND project_id=? AND review_state IS NOT NULL FOR UPDATE
                """,id,project);
        if (rows.isEmpty()) throw new com.vincent.devops.common.ResourceNotFoundException("申请不存在");
        var row = rows.getFirst();
        Long service = (Long) row.get("service_id");
        Long env = (Long) row.get("environment_id");
        String reviewer = user(auth).username();
        if (!allowed(auth,project,env,true) || Objects.equals(row.get("requested_by"),reviewer))
            throw new AccessDeniedException("无审批权限或不能审批自己的申请");
        if (!"WAITING".equals(row.get("review_state")) || !"PENDING".equals(row.get("status")))
            throw new IllegalArgumentException("申请已处理，请刷新");
        if (!approve && note.isBlank()) throw new IllegalArgumentException("请填写拒绝原因");
        if (approve && !Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM deployment_record d JOIN environment e ON e.id=d.environment_id
                  JOIN project p ON p.id=d.project_id JOIN service s ON s.id=d.service_id
                  JOIN service_environment_policy ep ON ep.service_id=s.id AND ep.environment_id=e.id
                  JOIN service_build_spec b ON b.service_id=s.id AND b.project_id=p.id
                  JOIN code_repository r ON r.id=b.repository_id
                  JOIN image_artifact a ON a.id=d.image_artifact_id
                 WHERE d.id=? AND NOT (e.deleted OR p.deleted OR s.deleted OR ep.deleted OR b.deleted OR r.deleted)
                   AND e.status='ACTIVE' AND p.status='ACTIVE' AND s.status='ACTIVE' AND ep.status='ACTIVE'
                   AND b.status='ACTIVE' AND r.status='ACTIVE' AND a.status='PUBLISHED'
                   AND e.namespace=d.target_namespace AND ep.helm_release_name=d.helm_release_name
                   AND ep.helm_chart_path=d.chart_path AND e.cluster_name IS NOT DISTINCT FROM (d.release_snapshot->>'cluster')
                   AND ep.release_policy=d.release_snapshot->>'policy' AND ep.approval_required
                   AND b.image_repository=a.image_repository AND r.clone_url=d.release_snapshot#>>'{parameters,REPOSITORY_URL}'
                   AND nullif(r.credential_reference,'') IS NOT DISTINCT FROM (d.release_snapshot#>>'{parameters,GIT_CREDENTIALS_ID}')
                   AND regexp_replace(r.default_branch,'^refs/heads/','')=regexp_replace(d.release_snapshot#>>'{parameters,GIT_REF}','^refs/heads/',''))
                """, Boolean.class,id))) throw new IllegalArgumentException("目标配置已变更，请拒绝后重新申请");
        String state = approve ? "APPROVED" : "REJECTED";
        db.update("""
                UPDATE deployment_record SET review_state=?,reviewed_by=?,reviewed_at=now(),review_note=?,updated_at=now(),
                    status=CASE WHEN ? THEN 'PENDING' ELSE 'CANCELED' END,
                    finished_at=CASE WHEN ? THEN NULL ELSE now() END WHERE id=?
                """,state,reviewer,note,approve,approve,id);
        journal.record(project,service,id,state,approve ? "审批通过" : "已拒绝");
        if (approve) {
            Map<String,String> params = json.readValue((String) row.get("params"), new TypeReference<Map<String,String>>() {});
            events.publishEvent(new PromotionReady(project,service,id,params));
        }
    }
}
