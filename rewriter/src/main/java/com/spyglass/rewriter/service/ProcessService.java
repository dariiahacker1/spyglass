package com.spyglass.rewriter.service;

import com.spyglass.rewriter.persistence.ProcessEntity;
import com.spyglass.rewriter.persistence.ProcessRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ProcessService {

    private final ProcessRepository processRepository;

    @Transactional
    public ProcessEntity saveProcess(
            String processKey,
            String name,
            String originalBpmnXml,
            String userTaskId,
            String policyId
    ) {
        ProcessEntity entity = processRepository.findByProcessKey(processKey)
                .orElseGet(ProcessEntity::new);

        entity.setProcessKey(processKey);
        entity.setName(name);
        entity.setOriginalBpmnXml(originalBpmnXml);
        entity.setUserTaskId(userTaskId);
        entity.setPolicyId(policyId);

        if (entity.getStatus() == null || entity.getStatus().isBlank()) {
            entity.setStatus("DRAFT");
        }

        return processRepository.save(entity);
    }

    public List<ProcessEntity> getAllProcesses() {
        return processRepository.findAllByOrderByCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public ProcessEntity getByProcessKeyOrThrow(String processKey) {
        return processRepository.findByProcessKey(processKey)
                .orElseThrow(() -> new IllegalArgumentException("Process not found: " + processKey));
    }

    @Transactional
    public ProcessEntity saveRewrittenBpmn(String processKey, String rewrittenBpmnXml, String status) {
        ProcessEntity entity = getByProcessKeyOrThrow(processKey);
        entity.setRewrittenBpmnXml(rewrittenBpmnXml);
        entity.setStatus(status);
        return processRepository.save(entity);
    }
}