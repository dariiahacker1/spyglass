package com.spyglass.rewriter.persistence;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.*;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "policies")
public class PolicyEntity {

    @Id
    @GeneratedValue
    private UUID id;

    @Setter
    @Column(name = "policy_id", nullable = false, unique = true)
    private String policyId;

    @Setter
    @Column(name = "process_id", nullable = false)
    private String processId;

    @Setter
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "policy_json", nullable = false, columnDefinition = "jsonb")
    private JsonNode policyJson;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    public UUID getId() { return id; }
    public String getPolicyId() { return policyId; }

    public String getProcessId() { return processId; }

    public JsonNode getPolicyJson() { return policyJson; }

    public OffsetDateTime getCreatedAt() { return createdAt; }
}