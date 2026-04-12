package com.spyglass.rewriter.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PolicyRepository extends JpaRepository<PolicyEntity, UUID> {
    Optional<PolicyEntity> findByPolicyId(String policyId);
    boolean existsByPolicyId(String policyId);
}