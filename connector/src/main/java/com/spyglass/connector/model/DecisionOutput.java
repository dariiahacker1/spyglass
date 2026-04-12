package com.spyglass.connector.model;

import java.util.List;
import java.util.Map;

// DecisionOutput — то, что вернёт коннектор Zeebe
public record DecisionOutput(
        boolean auto,
        String outcome,
        double confidence,
        String reason,
        List<Map<String, Object>> evidence,
        int latencyMs,
        Map<String, Object> patch
) {}