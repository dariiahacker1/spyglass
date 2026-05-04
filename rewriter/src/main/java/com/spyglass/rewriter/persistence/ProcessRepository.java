package com.spyglass.rewriter.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProcessRepository extends JpaRepository<ProcessEntity, UUID> {
    Optional<ProcessEntity> findByProcessKey(String processKey);
    boolean existsByProcessKey(String processKey);
    List<ProcessEntity> findAllByOrderByCreatedAtDesc();
}