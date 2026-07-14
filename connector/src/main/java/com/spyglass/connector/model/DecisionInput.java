package com.spyglass.connector.model;

// DecisionInput — the input to the connector (the data coming from BPMN)
public record DecisionInput(
        String policyId,
        String allowedOutcomesCsv,
        Double threshold
) {}


