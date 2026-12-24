-- 保留历史构建的来源环境，发布目标以 deployment_record 为准。
COMMENT ON COLUMN pipeline_run.environment_id IS '构建来源环境，不限制制品后续发布范围';
DROP INDEX uk_pipeline_run_repository_external_event;
CREATE UNIQUE INDEX uk_run_service_event ON pipeline_run(repository_id, service_id, external_event_id)
    WHERE external_event_id IS NOT NULL;
DROP INDEX uk_image_artifact_repository_digest;
CREATE UNIQUE INDEX uk_artifact_run_digest ON image_artifact(pipeline_run_id, image_repository, image_digest);
CREATE INDEX idx_artifact_digest ON image_artifact(image_repository, image_digest);

ALTER TABLE deployment_record
    ADD COLUMN request_key uuid,
    ADD COLUMN requested_by text,
    ADD COLUMN target_namespace text,
    ADD COLUMN chart_path text;
CREATE UNIQUE INDEX uk_deployment_request ON deployment_record(service_id, request_key);
CREATE INDEX idx_deployment_environment ON deployment_record(service_id, environment_id, created_at DESC);
