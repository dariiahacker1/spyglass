package com.spyglass.rewriter.model;

import jakarta.validation.constraints.NotBlank;

public record CreateProcessRequest(
        @NotBlank(message = "processKey is required")
        String processKey,

        @NotBlank(message = "name is required")
        String name,

        @NotBlank(message = "originalBpmnXml is required")
        String originalBpmnXml,

        @NotBlank(message = "userTaskId is required")
        String userTaskId,

        @NotBlank(message = "policyId is required")
        String policyId
) {}