package com.spyglass.connector.model;

import java.util.List;

public record PolicyContextSpecDTO(
        String policyId,
        String processId,
        String gatewayId,
        List<String> variableWhitelist,
        List<String> allowedOutcomes,
        Double threshold,
        List<String> patchKeys,
        List<String> patchRequiredKeys
) {}