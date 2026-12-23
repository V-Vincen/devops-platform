package com.vincent.devops.integration.jenkins;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Jenkins 受控调度配置。
 *
 * <p>配置只定义连接与回调地址；用户名、Token 和回调密钥仍应由环境变量提供，不能写入版本库。</p>
 */
@ConfigurationProperties("devops.integration.jenkins")
public record JenkinsIntegrationProperties(
        boolean enabled,
        String baseUrl,
        String username,
        String apiToken,
        String jobName,
        String callbackUrl,
        String callbackSecret
) {
}
