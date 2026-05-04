package com.spyglass.rewriter.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.spyglass.rewriter.model.ParsedPolicyMetadata;
import com.spyglass.rewriter.model.RewritePolicySpec;
import com.spyglass.rewriter.persistence.PolicyEntity;
import com.spyglass.rewriter.persistence.PolicyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PolicyService {

    private final PolicyRepository policyRepository;
    private final PolicySchemaValidator policySchemaValidator;
    private final PolicyDocumentParser policyDocumentParser;

    @Transactional
    public PolicyEntity savePolicy(String policyJson) {
        JsonNode root = policySchemaValidator.validateAndReadTree(policyJson);
        ParsedPolicyMetadata metadata = policyDocumentParser.parseMetadata(root);

        PolicyEntity entity = policyRepository.findByPolicyId(metadata.policyId())
                .orElseGet(PolicyEntity::new);

        entity.setPolicyId(metadata.policyId());
        entity.setProcessId(metadata.processId());
        entity.setGatewayId(metadata.gatewayId());
        entity.setPolicyJson(root);

        return policyRepository.save(entity);
    }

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