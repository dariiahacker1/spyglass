package com.spyglass.rewriter.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.spyglass.rewriter.model.*;
import com.spyglass.rewriter.persistence.PolicyEntity;
import com.spyglass.rewriter.persistence.ProcessEntity;
import com.spyglass.rewriter.service.PolicyService;
import com.spyglass.rewriter.service.ProcessService;
import com.spyglass.rewriter.service.RewriteService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequiredArgsConstructor
@Validated
public class RewriteController {

    private final PolicyService policyService;
    private final ProcessService processService;
    private final RewriteService rewriteService;
    private final ObjectMapper objectMapper;

    /**
     * Health-check endpoint for the rewriter service.
     */
    @GetMapping("/health")
    public String health() {
        return "OK";
    }

    /**
     * Saves a policy JSON document sent as application/json.
     * Intended for programmatic API clients that send the policy content inline.
     */
    @PostMapping(value = "/api/v1/policies", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PolicyResponse createPolicyFromJson(@Valid @RequestBody CreatePolicyRequest request) {
        PolicyEntity entity = policyService.savePolicy(request.policyJson());
        return toPolicyResponse(entity);
    }

    /**
     * Saves a policy JSON document uploaded as multipart/form-data.
     * Intended for UI clients and manual uploads of raw .json policy files.
     */
    @PostMapping(value = "/api/v1/policies", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public PolicyResponse createPolicyFromFile(@RequestPart("file") MultipartFile file) {
        String policyJson = readRequiredUtf8File(file, "policy file");
        PolicyEntity entity = policyService.savePolicy(policyJson);
        return toPolicyResponse(entity);
    }

    /**
     * Returns a previously saved policy by policyId.
     */
    @GetMapping("/api/v1/policies/{policyId}")
    public PolicyResponse getPolicy(@PathVariable @NotBlank String policyId) {
        PolicyEntity entity = policyService.getPolicyEntity(policyId);
        return toPolicyResponse(entity);
    }

    /**
     * Saves the original BPMN process sent as application/json.
     * At this stage the process is stored as DRAFT and is not rewritten yet.
     */
    @PostMapping(value = "/api/v1/processes", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ProcessResponse createProcessFromJson(@Valid @RequestBody CreateProcessRequest request) {
        ProcessEntity entity = processService.saveProcess(
                request.processKey(),
                request.name(),
                request.originalBpmnXml(),
                request.userTaskId(),
                request.policyId()
        );
        return toProcessResponse(entity);
    }

    /**
     * Saves the original BPMN process uploaded as multipart/form-data.
     * The BPMN XML is read from the uploaded file, while process metadata is provided
     * as separate multipart fields.
     */
    @PostMapping(value = "/api/v1/processes", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ProcessResponse createProcessFromFile(
            @RequestPart("file") MultipartFile file,
            @RequestPart("processKey") String processKey,
            @RequestPart("name") String name,
            @RequestPart("userTaskId") String userTaskId,
            @RequestPart("policyId") String policyId
    ) {
        String originalBpmnXml = readRequiredUtf8File(file, "BPMN file");

        ProcessEntity entity = processService.saveProcess(
                processKey,
                name,
                originalBpmnXml,
                userTaskId,
                policyId
        );
        return toProcessResponse(entity);
    }

    @GetMapping("/api/v1/processes")
    public List<ProcessResponse> getProcesses() {
        return processService.getAllProcesses().stream()
                .map(this::toProcessResponse)
                .toList();
    }

    /**
     * Returns a process by processKey, including original and rewritten BPMN XML.
     */
    @GetMapping("/api/v1/processes/{processKey}")
    public ProcessResponse getProcess(@PathVariable @NotBlank String processKey) {
        ProcessEntity entity = processService.getByProcessKeyOrThrow(processKey);
        return toProcessResponse(entity);
    }

    /**
     * Rewrites the original BPMN stored in PostgreSQL and saves the rewritten BPMN
     * back to the same process row.
     */
    @PostMapping("/api/v1/processes/{processKey}/rewrite")
    public RewriteProcessResponse rewriteProcess(@PathVariable @NotBlank String processKey) {
        return rewriteService.rewritePersistedProcess(processKey);
    }

    @PostMapping(value = "/api/v1/processes/rewrite-preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public RewritePreviewResponse rewritePreview(
            @RequestPart("file") MultipartFile file,
            @RequestPart("processKey") String processKey,
            @RequestPart("name") String name,
            @RequestPart("userTaskId") String userTaskId,
            @RequestPart("policyId") String policyId
    ) {
        String originalBpmnXml = readRequiredUtf8File(file, "BPMN file");

        return rewriteService.rewritePreview(
                processKey,
                name,
                originalBpmnXml,
                userTaskId,
                policyId
        );
    }

    private String readRequiredUtf8File(MultipartFile file, String fileDescription) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded " + fileDescription + " is empty");
        }

        try {
            return new String(file.getBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to read uploaded " + fileDescription, e);
        }
    }

    private ProcessResponse toProcessResponse(ProcessEntity entity) {
        return new ProcessResponse(
                entity.getProcessKey(),
                entity.getName(),
                entity.getOriginalBpmnXml(),
                entity.getRewrittenBpmnXml(),
                entity.getUserTaskId(),
                entity.getPolicyId(),
                entity.getStatus()
        );
    }

    private PolicyResponse toPolicyResponse(PolicyEntity entity) {
        try {
            return new PolicyResponse(
                    entity.getPolicyId(),
                    entity.getProcessId(),
                    entity.getGatewayId(),
                    objectMapper.writeValueAsString(entity.getPolicyJson()),
                    entity.getCreatedAt()
            );
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize policyJson", e);
        }
    }
}