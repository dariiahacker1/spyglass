package com.spyglass.rewriter.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.spyglass.rewriter.model.ParsedPolicyMetadata;
import com.spyglass.rewriter.model.RewritePolicySpec;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class PolicyDocumentParser {

    public ParsedPolicyMetadata parseMetadata(JsonNode root) {
        String policyId = requiredText(root, "policyId");

        JsonNode scope = requiredObject(root, "scope");
        String processId = requiredText(scope, "processId");
        String gatewayId = requiredText(scope, "gatewayId");

        return new ParsedPolicyMetadata(policyId, processId, gatewayId);
    }

    public RewritePolicySpec parseRewriteSpec(JsonNode root) {
        ParsedPolicyMetadata meta = parseMetadata(root);

        JsonNode context = requiredObject(root, "context");
        JsonNode decision = requiredObject(root, "decision");
        JsonNode threshold = requiredObject(decision, "threshold");
        JsonNode patch = requiredObject(root, "patch");

        return new RewritePolicySpec(
                meta.policyId(),
                meta.processId(),
                meta.gatewayId(),
                readStringArray(context, "variableWhitelist"),
                readStringArray(decision, "allowedOutcomes"),
                threshold.path("base").isNumber() ? threshold.path("base").asDouble() : null,
                readStringArray(patch, "keys"),
                readStringArray(patch, "requiredKeys"),
                requiredText(patch, "applyMode")
        );
    }

    private JsonNode requiredObject(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isObject()) {
            throw new IllegalArgumentException("Missing or invalid object field: " + field);
        }
        return value;
    }

    private String requiredText(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing or invalid text field: " + field);
        }
        return value.asText();
    }

    private int requiredInt(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isInt()) {
            throw new IllegalArgumentException("Missing or invalid integer field: " + field);
        }
        return value.asInt();
    }

    private List<String> readStringArray(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return List.of();
        }
        if (!value.isArray()) {
            throw new IllegalArgumentException("Field must be an array: " + field);
        }

        List<String> result = new ArrayList<>();
        for (JsonNode item : value) {
            if (!item.isTextual() || item.asText().isBlank()) {
                throw new IllegalArgumentException("Array field contains invalid text item: " + field);
            }
            result.add(item.asText());
        }
        return List.copyOf(result);
    }
}