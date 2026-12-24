package com.vincent.devops.releaseexecution;

import com.vincent.devops.auth.security.ProjectAccessService;
import com.vincent.devops.common.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class ReviewController {
    private final JdbcTemplate db;
    private final ProjectAccessService access;
    private final ReleaseReview review;

    public ReviewController(JdbcTemplate db, ProjectAccessService access, ReleaseReview review) {
        this.db = db;
        this.access = access;
        this.review = review;
    }

    public record Decision(@NotNull Boolean approve, @NotNull @Size(max=500) String note) {}
    public record Grant(@NotNull Boolean request, @NotNull Boolean review) {}

    @GetMapping("/projects/{p}/reviews")
    @PreAuthorize("@projectAccessService.canRead(authentication,#p)")
    public ApiResponse<?> list(@PathVariable Long p, Authentication auth) {
        var rows = db.queryForList("""
                SELECT d.id::text AS id,d.environment_id::text AS env,e.name AS environment,s.service_name AS service,
                    d.requested_by,d.review_state,d.reviewed_by,d.review_note,d.reviewed_at,d.created_at,d.status,
                    d.operation_type,d.chart_path,d.target_namespace,d.helm_release_name,
                    d.release_snapshot#>>'{parameters,IMAGE_REPOSITORY}' AS repository,
                    d.release_snapshot#>>'{parameters,IMAGE_DIGEST}' AS digest,
                    d.release_snapshot#>>'{parameters,IMAGE_TAG}' AS tag,
                    d.release_snapshot#>>'{parameters,GIT_REF}' AS ref,
                    d.release_snapshot->>'cluster' AS cluster,d.release_snapshot->>'policy' AS policy
                  FROM deployment_record d JOIN environment e ON e.id=d.environment_id
                  JOIN service s ON s.id=d.service_id
                 WHERE d.project_id=? AND d.review_state IS NOT NULL
                 ORDER BY (review_state='WAITING') DESC,d.created_at DESC
                """, p);
        var rights = new java.util.HashMap<Long,Boolean>();
        for (var row : rows) {
            boolean allowed = rights.computeIfAbsent(Long.valueOf(row.get("env").toString()), e -> review.allowed(auth,p,e,true));
            row.put("actionable",allowed && "WAITING".equals(row.get("review_state"))
                    && !ReleaseReview.user(auth).username().equals(row.get("requested_by")));
        }
        return ApiResponse.ok(rows);
    }

    @PostMapping("/projects/{p}/reviews/{id}")
    @PreAuthorize("@projectAccessService.canRead(authentication,#p)")
    public ApiResponse<Boolean> decide(@PathVariable Long p, @PathVariable Long id,
                                       @Valid @RequestBody Decision request, Authentication auth) {
        review.decide(auth,p,id,request.approve(),request.note().trim());
        return ApiResponse.ok(true);
    }

    @GetMapping("/projects/{p}/environments/{e}/rights")
    @PreAuthorize("@projectAccessService.canRead(authentication,#p)")
    public ApiResponse<?> rights(@PathVariable Long p,@PathVariable Long e,Authentication auth) {
        return ApiResponse.ok(Map.of("request",review.allowed(auth,p,e,false),"review",review.allowed(auth,p,e,true)));
    }

    @GetMapping("/projects/{p}/environments/{e}/grants")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<?> grants(@PathVariable Long p,@PathVariable Long e) {
        return ApiResponse.ok(db.queryForList("""
                SELECT m.id::text AS id,u.username,u.display_name,coalesce(g.can_request,false) AS request,
                       coalesce(g.can_review,false) AS review
                  FROM sys_user_project m JOIN sys_user u ON u.id=m.user_id
                  JOIN environment e ON e.project_id=m.project_id
                  LEFT JOIN release_grant g ON g.membership_id=m.id AND g.environment_id=e.id
                 WHERE m.project_id=? AND e.id=? AND NOT m.deleted AND NOT e.deleted AND NOT u.deleted
                   AND u.status='ACTIVE' AND u.role='DEVELOPER' ORDER BY u.username
                """,p,e));
    }

    @PutMapping("/projects/{p}/environments/{e}/grants/{m}")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public ApiResponse<Boolean> grant(@PathVariable Long p,@PathVariable Long e,@PathVariable Long m,
                                      @Valid @RequestBody Grant grant, Authentication auth) {
        int count = db.update("""
                WITH scope AS (SELECT m.id FROM sys_user_project m JOIN environment e ON m.project_id=e.project_id
                    WHERE m.id=? AND m.project_id=? AND e.id=? AND NOT m.deleted AND NOT e.deleted FOR UPDATE OF m),
                original AS (SELECT * FROM release_grant WHERE membership_id=? AND environment_id=?),
                saved AS (INSERT INTO release_grant SELECT id,?,?,? FROM scope
                  ON CONFLICT (membership_id,environment_id) DO UPDATE
                  SET can_request=excluded.can_request,can_review=excluded.can_review RETURNING *)
                INSERT INTO release_audit(project_id,service_id,target_id,actor,action,outcome,before_config,after_config)
                SELECT ?,0,?,?, 'GRANT','环境发布授权',(SELECT to_jsonb(original) FROM original),to_jsonb(saved) FROM saved
                """,m,p,e,m,e,e,grant.request(),grant.review(),p,e,ReleaseReview.user(auth).username());
        if (count != 1) throw new IllegalArgumentException("环境与项目成员不匹配");
        return ApiResponse.ok(true);
    }

    @GetMapping("/projects/{p}/configuration-audit")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<?> audit(@PathVariable Long p) {
        return ApiResponse.ok(db.queryForList("""
                SELECT actor,created_at,action,target_id::text AS target,before_config::text AS previous,
                       after_config::text AS current FROM release_audit WHERE project_id=? AND after_config IS NOT NULL
                 ORDER BY id DESC LIMIT 100
                """,p));
    }

    @GetMapping("/dashboard")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<?> dashboard(Authentication auth) {
        return ApiResponse.ok(db.queryForMap("""
                WITH visible AS (SELECT id FROM project p WHERE NOT p.deleted AND
                  (? OR EXISTS (SELECT 1 FROM sys_user_project m WHERE m.project_id=p.id AND m.user_id=? AND NOT m.deleted))),
                runs AS (SELECT * FROM pipeline_run WHERE project_id IN (SELECT id FROM visible) AND created_at>=current_date),
                releases AS (SELECT * FROM deployment_record WHERE project_id IN (SELECT id FROM visible))
                SELECT (SELECT count(*) FROM visible) AS projects,
                    (SELECT count(*) FROM service WHERE NOT deleted AND project_id IN (SELECT id FROM visible)) AS services,
                    (SELECT count(*) FROM environment WHERE NOT deleted AND project_id IN (SELECT id FROM visible)) AS environments,
                    (SELECT count(*) FROM runs) AS builds,
                    (SELECT count(*) FROM runs WHERE status='SUCCESS') AS succeeded,
                    (SELECT count(*) FROM runs WHERE status='FAILED') AS failed,
                    (SELECT count(*) FROM releases WHERE created_at>=current_date AND status='SUCCESS') AS deployed,
                    (SELECT count(*) FROM releases WHERE review_state='WAITING') AS waiting
                """,access.isAdmin(auth),ReleaseReview.user(auth).userId()));
    }
}
