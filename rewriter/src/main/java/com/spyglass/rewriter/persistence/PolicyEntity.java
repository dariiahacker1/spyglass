package com.spyglass.rewriter.persistence;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.*;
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

    @Column(name = "policy_id", nullable = false, unique = true)
    private String policyId;

    @Column(name = "process_id", nullable = false)
    private String processId;

    @Column(name = "gateway_id", nullable = false)
    private String gatewayId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "policy_json", nullable = false, columnDefinition = "jsonb")
    private JsonNode policyJson;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    public UUID getId() { return id; }
    public String getPolicyId() { return policyId; }
    public void setPolicyId(String policyId) { this.policyId = policyId; }
    public String getProcessId() { return processId; }
    public void setProcessId(String processId) { this.processId = processId; }
    public String getGatewayId() { return gatewayId; }
    public void setGatewayId(String gatewayId) { this.gatewayId = gatewayId; }
    public JsonNode getPolicyJson() { return policyJson; }
    public void setPolicyJson(JsonNode policyJson) { this.policyJson = policyJson; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
}