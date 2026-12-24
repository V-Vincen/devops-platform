ALTER TABLE service_environment_policy
    ADD COLUMN helm_chart_path varchar(500),
    ADD COLUMN helm_release_name varchar(53),
    ADD CONSTRAINT helm_pair CHECK ((helm_chart_path IS NULL) = (helm_release_name IS NULL));
