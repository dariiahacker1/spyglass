package com.spyglass.rewriter.persistence;

import jakarta.persistence.*;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "processes")
public class ProcessEntity {

    @Id
    @GeneratedValue
    private UUID id;

    @Setter
    @Column(name = "process_key", nullable = false, unique = true)
    private String processKey;

    @Setter
    @Column(nullable = false)
    private String name;

    @Setter
    @Column(name = "original_bpmn_xml", nullable = false, columnDefinition = "text")
    private String originalBpmnXml;

    @Setter
    @Column(name = "rewritten_bpmn_xml", columnDefinition = "text")
    private String rewrittenBpmnXml;

    @Setter
    @Column(name = "user_task_id", nullable = false)
    private String userTaskId;

    @Setter
    @Column(name = "policy_id")
    private String policyId;

    @Setter
    @Column(nullable = false)
    private String status = "DRAFT";

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    public void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        if (updatedAt == null) {
            updatedAt = now;
        }
    }

    @PreUpdate
    public void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }

    public UUID getId() { return id; }
    public String getProcessKey() { return processKey; }

    public String getName() { return name; }

    public String getOriginalBpmnXml() { return originalBpmnXml; }

    public String getRewrittenBpmnXml() { return rewrittenBpmnXml; }

    public String getUserTaskId() { return userTaskId; }

    public String getPolicyId() { return policyId; }

    public String getStatus() { return status; }

    public OffsetDateTime getCreatedAt() { return createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
}