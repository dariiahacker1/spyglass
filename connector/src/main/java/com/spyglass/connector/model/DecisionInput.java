package com.spyglass.connector.model;

// DecisionInput — вход в коннектор (то, что прилетает из BPMN)
public record DecisionInput(
        String processId,
        String gatewayId,
        String allowedOutcomesCsv,
        String aiUrl,
        String policyId,
        Double threshold
) {}


