package com.spyglass.connector.model;

import java.util.List;
import java.util.Map;

public record DecisionRequestDTO(
        String policyId,
        String processId,
        String gatewayId,
        Long processInstanceKey,
        List<String> allowedOutcomes,
        Double threshold,
        Map<String, Object> variables
) {}
