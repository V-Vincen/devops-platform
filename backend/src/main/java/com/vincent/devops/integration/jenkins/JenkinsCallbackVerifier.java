package com.vincent.devops.integration.jenkins;

import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;

/** 校验 Jenkins 回调签名，避免未授权请求修改平台执行状态。 */
@Component
public class JenkinsCallbackVerifier {
    private static final Set<String> STATUSES = Set.of("PENDING", "RUNNING", "SUCCESS", "FAILED", "CANCELED");
    private final JsonMapper jsonMapper;

    /** 使用 Boot 4 自动装配的 JSON 映射器，避免依赖已不再默认提供的 Jackson 2 Bean。 */
    public JenkinsCallbackVerifier(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public JenkinsCallbackEvent verifyAndParse(String signature, String payload, String secret) {
        verifySignature(signature, payload, secret);
        try {
            JsonNode root = jsonMapper.readTree(payload);
            Long projectId = positiveLong(root.path("projectId"));
            Long serviceId = positiveLong(root.path("serviceId"));
            Long pipelineRunId = positiveLong(root.path("pipelineRunId"));
            String status = text(root.path("status"));
            if (projectId == null || serviceId == null || pipelineRunId == null || status == null
                    || !STATUSES.contains(status)) {
                throw new IllegalArgumentException("Jenkins 回调缺少合法的执行记录标识或状态");
            }
            String imageRepository = text(root.path("imageRepository"));
            String imageTag = text(root.path("imageTag"));
            String imageDigest = text(root.path("imageDigest"));
            boolean containsImageArtifact = imageRepository != null || imageTag != null || imageDigest != null;
            if (containsImageArtifact && (!"SUCCESS".equals(status)
                    || imageRepository == null || imageTag == null || imageDigest == null)) {
                throw new IllegalArgumentException("Jenkins 镜像回调只能在构建成功时提供完整镜像信息");
            }
            if (containsImageArtifact && (!imageDigest.matches("^sha256:[0-9a-fA-F]{64}$")
                    || imageRepository.length() > 500 || imageTag.length() > 255)) {
                throw new IllegalArgumentException("Jenkins 镜像回调中的镜像信息格式不正确");
            }
            String deploymentStatus = text(root.path("deploymentStatus"));
            String releaseName = text(root.path("helmReleaseName"));
            Long revision = positiveLong(root.path("helmRevision"));
            if (revision != null && revision > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Helm 版本超出允许范围");
            }
            if (deploymentStatus != null && (!containsImageArtifact || !"SUCCESS".equals(status)
                    || !Set.of("SUCCESS", "FAILED").contains(deploymentStatus)
                    || releaseName == null || !releaseName.matches("[a-z0-9](?:[a-z0-9.-]{0,51}[a-z0-9])?")
                    || ("SUCCESS".equals(deploymentStatus) && (revision == null || revision > Integer.MAX_VALUE)))) {
                throw new IllegalArgumentException("Jenkins 部署回调必须关联已发布镜像、合法 Release 和版本");
            }
            Long deploymentId = positiveLong(root.path("deploymentId"));
            if (root.has("deploymentId") && (deploymentId == null || containsImageArtifact || deploymentStatus != null
                    || ("SUCCESS".equals(status) && revision == null))) {
                throw new IllegalArgumentException("独立发布回调参数不正确");
            }
            return new JenkinsCallbackEvent(projectId, serviceId, pipelineRunId, status,
                    text(root.path("jobName")), positiveLong(root.path("buildNumber")),
                    text(root.path("buildUrl")), text(root.path("failureSummary")),
                    imageRepository, imageTag, imageDigest, deploymentStatus, releaseName,
                    revision == null ? null : Math.toIntExact(revision), deploymentId);
        } catch (JacksonException exception) {
            throw new IllegalArgumentException("Jenkins 回调请求体不是合法 JSON");
        }
    }

    private static void verifySignature(String signature, String payload, String secret) {
        if (secret == null || secret.isBlank() || signature == null || payload == null || !signature.startsWith("sha256=")) {
            throw new IllegalArgumentException("Jenkins 回调签名缺失或格式不正确");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] expected = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            byte[] actual = HexFormat.of().parseHex(signature.substring("sha256=".length()));
            if (!MessageDigest.isEqual(expected, actual)) {
                throw new IllegalArgumentException("Jenkins 回调签名校验失败");
            }
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalArgumentException("Jenkins 回调签名校验失败");
        }
    }

    private static Long positiveLong(JsonNode node) {
        return node.isIntegralNumber() && node.longValue() > 0 ? node.longValue() : null;
    }

    private static String text(JsonNode node) {
        String value = node.isString() ? node.stringValue() : null;
        return value != null && !value.isBlank() ? value : null;
    }
}
