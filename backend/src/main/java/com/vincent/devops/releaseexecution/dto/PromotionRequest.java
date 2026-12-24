package com.vincent.devops.releaseexecution.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Pattern;

/** 调用方只选择已有制品和目标环境，集群、Chart 和镜像均由服务端解析。 */
public record PromotionRequest(@NotNull @Pattern(regexp = "[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}") String requestKey, @NotNull @Positive Long imageArtifactId,
                               @NotNull @Positive Long environmentId, @Positive Long previousDeploymentId) {}
