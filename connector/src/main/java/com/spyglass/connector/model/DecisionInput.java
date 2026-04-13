package com.spyglass.connector.model;

// DecisionInput — the input to the connector (the data coming from BPMN)
public record DecisionInput(
        String processId,
        String gatewayId,
        String allowedOutcomesCsv,
        String aiUrl,
        String policyId,
        Double threshold
) {}


