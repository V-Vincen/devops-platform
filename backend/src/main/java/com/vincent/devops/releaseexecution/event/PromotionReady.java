package com.vincent.devops.releaseexecution.event;

import java.util.Map;

/** 仅审批通过或明确豁免后派发。 */
public record PromotionReady(Long projectId, Long serviceId, Long deploymentId, Map<String,String> parameters) {}
