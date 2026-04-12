package com.spyglass.rewriter.model;

import jakarta.validation.constraints.NotBlank;

public record CreatePolicyRequest(
        @NotBlank(message = "policyJson is required")
        String policyJson
) {}