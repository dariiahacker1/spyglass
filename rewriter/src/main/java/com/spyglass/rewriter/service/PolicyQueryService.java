package com.spyglass.rewriter.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.spyglass.rewriter.model.RewritePolicySpec;
import com.spyglass.rewriter.persistence.PolicyEntity;
import com.spyglass.rewriter.persistence.PolicyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PolicyQueryService {

    private final PolicyRepository policyRepository;
    private final PolicySchemaValidator policySchemaValidator;
    private final PolicyDocumentParser policyDocumentParser;

    public RewritePolicySpec getRewritePolicySpec(String policyId) {
        PolicyEntity entity = getPolicyEntity(policyId);
        JsonNode root = policySchemaValidator.validate(entity.getPolicyJson());
        return policyDocumentParser.parseRewriteSpec(root);
    }

    public PolicyEntity getPolicyEntity(String policyId) {
        return policyRepository.findByPolicyId(policyId)
                .orElseThrow(() -> new IllegalArgumentException("Policy not found: " + policyId));
    }
}