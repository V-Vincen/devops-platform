package com.vincent.devops.integration;

import com.vincent.devops.integration.github.GitHubWebhookVerifier;
import com.vincent.devops.integration.jenkins.JenkinsCallbackVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/** 验证 Webhook 验签器可直接注入 Boot 4 默认 JSON 映射器。 */
class JsonMapperInjectionTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(JacksonAutoConfiguration.class, VerifierConfiguration.class);

    @Test
    void shouldInjectBootManagedJsonMapperIntoWebhookVerifiers() {
        contextRunner.run(context -> {
            assertNotNull(context.getBean(JsonMapper.class));
            assertNotNull(context.getBean(GitHubWebhookVerifier.class));
            assertNotNull(context.getBean(JenkinsCallbackVerifier.class));
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class VerifierConfiguration {
        @Bean
        GitHubWebhookVerifier gitHubWebhookVerifier(JsonMapper jsonMapper) {
            return new GitHubWebhookVerifier(jsonMapper);
        }

        @Bean
        JenkinsCallbackVerifier jenkinsCallbackVerifier(JsonMapper jsonMapper) {
            return new JenkinsCallbackVerifier(jsonMapper);
        }
    }
}
