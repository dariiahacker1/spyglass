package com.spyglass.rewriter.model;

import java.util.List;

public record RewritePolicySpec(
        String policyId,
        String processId,
        String gatewayId,
        List<String> variableWhitelist,
        List<String> allowedOutcomes,
        Double threshold,
        List<String> patchKeys,
        List<String> patchRequiredKeys,
        String applyMode
) {}