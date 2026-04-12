package com.spyglass.rewriter.model;

public record ParsedPolicyMetadata(
        String policyId,
        String processId,
        String gatewayId
) {}