package com.vincent.devops.integration.github;

import com.vincent.devops.common.ApiResponse;
import com.vincent.devops.releaseexecution.ReleaseJournal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** GitHub push Webhook 入口；验签通过后才允许创建平台构建记录。 */
@RestController
@RequestMapping("/api/v1/integrations/github")
public class GitHubWebhookController {
    private final GitHubWebhookVerifier verifier;
    private final GitHubWebhookProcessor processor;
    private final String webhookSecret;
    private final ReleaseJournal journal;

    public GitHubWebhookController(GitHubWebhookVerifier verifier, GitHubWebhookProcessor processor,
                                   @Value("${devops.integration.github.webhook-secret:}") String webhookSecret, ReleaseJournal journal) {
        this.journal = journal;
        this.verifier = verifier;
        this.processor = processor;
        this.webhookSecret = webhookSecret;
    }

    //noinspection HttpHeaderInspection
    @PostMapping("/webhook")
    public ApiResponse<GitHubWebhookProcessResult> webhook(
            @RequestHeader(value = "X-GitHub-Event", required = false) String eventName,
            @RequestHeader(value = "X-GitHub-Delivery", required = false) String deliveryId,
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
            @RequestBody String payload
    ) {
        GitHubWebhookEvent event;
        try {
            event = verifier.verifyAndParse(eventName, deliveryId, signature, payload, webhookSecret);
        } catch (IllegalArgumentException ex) {
            String reason = ex.getMessage() != null && ex.getMessage().startsWith("GitHub push")
                    ? "INVALID_PAYLOAD" : "REJECTED";
            journal.receipt(deliveryId, null, reason, null);
            throw ex;
        }
        try {
            var result = processor.process(event);
            journal.receipt(deliveryId, event.repositoryKey(), result.result(), String.join(",", result.pipelineRunIds()));
            return ApiResponse.ok(result);
        } catch (RuntimeException ex) {
            journal.receipt(deliveryId, event.repositoryKey(), "PROCESS_FAILED", null);
            throw ex;
        }
    }
}
