package com.spyglass.rewriter.model;

import java.time.OffsetDateTime;

public record PolicyResponse(
        String policyId,
        String processId,
        String gatewayId,
        String policyJson,
        OffsetDateTime createdAt
) {}