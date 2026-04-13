package com.spyglass.connector.model;

import java.util.List;
import java.util.Map;

// DecisionRespDTO — response from the AI service
public record DecisionRespDTO(
        boolean auto,
        String outcome,
        double confidence,
        String reason,
        List<Map<String, Object>> evidence,
        int latencyMs,
        Map<String, Object> patch
) {}