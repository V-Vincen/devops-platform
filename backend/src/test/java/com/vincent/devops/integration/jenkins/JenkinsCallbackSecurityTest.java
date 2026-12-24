package com.vincent.devops.integration.jenkins;

import com.vincent.devops.auth.security.AuthTokenFilter;
import com.vincent.devops.auth.security.AuthTokenStore;
import com.vincent.devops.auth.security.SecurityConfig;
import com.vincent.devops.common.GlobalExceptionHandler;
import com.vincent.devops.releaseexecution.service.ReleaseExecutionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import jakarta.servlet.Filter;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import com.vincent.devops.integration.github.GitHubWebhookController;
import com.vincent.devops.integration.github.GitHubWebhookProcessor;
import com.vincent.devops.integration.github.GitHubWebhookVerifier;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 通过真实安全过滤链和验签器验证回调免登录的范围，持久化服务由隔离替身替代。 */
@SpringJUnitConfig(JenkinsCallbackSecurityTest.TestConfiguration.class)
@WebAppConfiguration
class JenkinsCallbackSecurityTest {
    private static final String URL = "/api/v1/integrations/jenkins/callback";
    private static final String SECRET = "isolated-test-callback-secret";
    private static final String PAYLOAD = "{\"projectId\":1,\"serviceId\":2,\"pipelineRunId\":3,\"status\":\"RUNNING\"}";
    @Autowired private WebApplicationContext context;
    @Autowired private ReleaseExecutionService service;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        reset(service);
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
    }

    @Test
    void signedCallbackCanRunWithoutLoginAndRepeat() throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = "sha256=" + HexFormat.of().formatHex(mac.doFinal(PAYLOAD.getBytes(StandardCharsets.UTF_8)));
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(URL).contentType("application/json").content(PAYLOAD)
                    .header("X-DevOps-Signature", signature)).andExpect(status().isOk());
        }
        verify(service, times(2)).updatePipelineRunStatus(eq(1L), eq(2L), eq(3L), any());
    }

    @Test
    void missingInvalidAndTamperedSignaturesCannotWrite() throws Exception {
        mvc.perform(post(URL).contentType("application/json").content(PAYLOAD)).andExpect(status().isBadRequest());
        mvc.perform(post(URL).contentType("application/json").content(PAYLOAD)
                .header("X-DevOps-Signature", "sha256=" + "0".repeat(64))).andExpect(status().isBadRequest());
        mvc.perform(post(URL).contentType("application/json").content(PAYLOAD)
                .header("X-DevOps-Signature", "sha256=invalid")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void otherMethodsAndBusinessEndpointsStillRequireLogin() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mvc.perform(delete(URL)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/projects")).andExpect(status().isUnauthorized());
        mvc.perform(post(URL + "/other").contentType("application/json").content(PAYLOAD))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void githubPushRequiresSignatureWithoutLogin() throws Exception {
        String url = "/api/v1/integrations/github/webhook";
        String body = """
                {"repository":{"full_name":"test/app"},"ref":"refs/heads/main","after":"abc"}
                """;
        var processor = context.getBean(GitHubWebhookProcessor.class);
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(post(url).header("X-GitHub-Event", "push").header("X-GitHub-Delivery", "test")
                .contentType("application/json").content(body)).andExpect(status().isBadRequest());
        verifyNoInteractions(processor);
        when(processor.process(any())).thenReturn(new com.vincent.devops.integration.github.GitHubWebhookProcessResult(
                "test", java.util.List.of(), "IGNORED"));
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        mvc.perform(post(url).header("X-GitHub-Event", "push").header("X-GitHub-Delivery", "test")
                .header("X-Hub-Signature-256", signature)
                .contentType("application/json").content(body)).andExpect(status().isOk());
        verify(processor).process(any());
    }

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, AuthTokenFilter.class, JenkinsCallbackController.class,
            JenkinsCallbackVerifier.class, GlobalExceptionHandler.class})
    static class TestConfiguration {
        @Bean GitHubWebhookProcessor processor() { return mock(GitHubWebhookProcessor.class); }
        @Bean GitHubWebhookController github(GitHubWebhookProcessor processor, JsonMapper mapper) {
            return new GitHubWebhookController(new GitHubWebhookVerifier(mapper), processor, SECRET,
                    mock(com.vincent.devops.releaseexecution.ReleaseJournal.class));
        }
        @Bean AuthTokenStore tokenStore() { return mock(AuthTokenStore.class); }
        @Bean ReleaseExecutionService service() { return mock(ReleaseExecutionService.class); }
        @Bean JsonMapper jsonMapper() { return JsonMapper.builder().build(); }
        @Bean JenkinsIntegrationProperties properties() {
            return new JenkinsIntegrationProperties(false, "", "", "", "", "", SECRET);
        }
    }
}
