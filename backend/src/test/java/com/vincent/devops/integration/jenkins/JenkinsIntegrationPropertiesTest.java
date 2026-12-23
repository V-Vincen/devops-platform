package com.vincent.devops.integration.jenkins;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 验证 Jenkins 连接配置可由环境属性完整绑定，避免启用集成后读取到空值。 */
class JenkinsIntegrationPropertiesTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(JenkinsIntegrationConfiguration.class)
            .withPropertyValues(
                    "devops.integration.jenkins.enabled=true",
                    "devops.integration.jenkins.base-url=https://jenkins.example.test",
                    "devops.integration.jenkins.username=builder",
                    "devops.integration.jenkins.api-token=token",
                    "devops.integration.jenkins.job-name=platform/build",
                    "devops.integration.jenkins.callback-url=https://platform.example.test/callback",
                    "devops.integration.jenkins.callback-secret=callback-secret"
            );

    @Test
    void shouldBindAllJenkinsIntegrationProperties() {
        contextRunner.run(context -> {
            JenkinsIntegrationProperties properties = context.getBean(JenkinsIntegrationProperties.class);

            assertTrue(properties.enabled());
            assertEquals("https://jenkins.example.test", properties.baseUrl());
            assertEquals("builder", properties.username());
            assertEquals("token", properties.apiToken());
            assertEquals("platform/build", properties.jobName());
            assertEquals("https://platform.example.test/callback", properties.callbackUrl());
            assertEquals("callback-secret", properties.callbackSecret());
        });
    }
}
