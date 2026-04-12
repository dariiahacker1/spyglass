package com.spyglass.rewriter.model;

public record RewriteProcessResponse(
        String processKey,
        String policyId,
        String status,
        String rewrittenBpmnXml
) {}