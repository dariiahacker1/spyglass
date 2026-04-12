package com.spyglass.rewriter.model;

public record ProcessResponse(
        String processKey,
        String name,
        String originalBpmnXml,
        String rewrittenBpmnXml,
        String userTaskId,
        String policyId,
        String status
) {}