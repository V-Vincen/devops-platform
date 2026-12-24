package com.vincent.devops.releaseexecution.event;

import java.util.Map;

public record PromotionCreated(Long projectId, Long serviceId, Long deploymentId, Map<String, String> parameters) {}
