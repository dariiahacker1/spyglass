package com.spyglass.rewriter.model;

import java.time.OffsetDateTime;

public record PolicyResponse(
        String policyId,
        String processId,
        String policyJson,
        OffsetDateTime createdAt
) {}