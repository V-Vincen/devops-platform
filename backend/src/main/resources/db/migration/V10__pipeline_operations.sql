SET lock_timeout = '5s';
ALTER TABLE pipeline_run
    ADD COLUMN retry_of bigint REFERENCES pipeline_run(id),
    ADD COLUMN checked_at timestamp,
    ADD COLUMN sync_note varchar(200),
    ADD COLUMN cancel_requested_at timestamp;
CREATE UNIQUE INDEX uk_active_retry ON pipeline_run(retry_of)
    WHERE retry_of IS NOT NULL AND status IN ('PENDING','RUNNING');
CREATE INDEX idx_run_poll ON pipeline_run(checked_at NULLS FIRST, id)
    WHERE status IN ('PENDING','RUNNING') AND jenkins_job_name IS NOT NULL;
CREATE TABLE release_audit (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    project_id bigint NOT NULL,
    service_id bigint NOT NULL,
    target_id bigint NOT NULL,
    actor varchar(255) NOT NULL,
    action varchar(40) NOT NULL,
    outcome varchar(200) NOT NULL,
    created_at timestamp NOT NULL DEFAULT now()
);
CREATE INDEX idx_release_audit_target ON release_audit(project_id,service_id,id DESC);
-- 无效签名不能可信地归属到项目。仅管理员可查，不存请求体、签名或凭据。
CREATE TABLE webhook_receipt (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    delivery_id varchar(255),
    repository_key varchar(255),
    outcome varchar(32) NOT NULL,
    matched_runs text,
    created_at timestamp NOT NULL DEFAULT now()
);
