SET lock_timeout = '5s';

-- 旧记录保持 NULL，升级前应先排空旧 Job。
ALTER TABLE deployment_record
    ADD COLUMN review_state varchar(16) CHECK (review_state IN ('WAITING','APPROVED','REJECTED','EXEMPT')),
    ADD COLUMN reviewed_by varchar(64),
    ADD COLUMN reviewed_at timestamp,
    ADD COLUMN review_note varchar(500),
    ADD COLUMN release_snapshot jsonb;
CREATE UNIQUE INDEX uk_active_release_target ON deployment_record(service_id,environment_id)
    WHERE review_state IS NOT NULL AND status IN ('PENDING','RUNNING');
CREATE INDEX idx_review_project ON deployment_record(project_id,review_state,created_at DESC)
    WHERE review_state IS NOT NULL;

-- 绑定具体项目授权记录。撤销项目权限后旧授权不再生效。
CREATE TABLE release_grant (
    membership_id bigint REFERENCES sys_user_project(id),
    environment_id bigint REFERENCES environment(id),
    can_request boolean NOT NULL,
    can_review boolean NOT NULL,
    PRIMARY KEY (membership_id,environment_id)
);
ALTER TABLE release_audit ADD COLUMN before_config jsonb, ADD COLUMN after_config jsonb;
