package com.spyglass.rewriter.model;

public record RewritePreviewResponse(
        String processKey,
        String name,
        String policyId,
        String userTaskId,
        String originalBpmnXml,
        String rewrittenBpmnXml
) {
}
