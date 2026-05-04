package com.spyglass.rewriter.service;

import com.spyglass.rewriter.config.RewriterProps;
import com.spyglass.rewriter.model.RewritePolicySpec;
import com.spyglass.rewriter.model.RewritePreviewResponse;
import com.spyglass.rewriter.model.RewriteProcessResponse;
import com.spyglass.rewriter.persistence.ProcessEntity;
import io.camunda.zeebe.model.bpmn.Bpmn;
import io.camunda.zeebe.model.bpmn.BpmnModelInstance;
import io.camunda.zeebe.model.bpmn.instance.BaseElement;
import io.camunda.zeebe.model.bpmn.instance.ConditionExpression;
import io.camunda.zeebe.model.bpmn.instance.ExclusiveGateway;
import io.camunda.zeebe.model.bpmn.instance.ExtensionElements;
import io.camunda.zeebe.model.bpmn.instance.FlowNode;
import io.camunda.zeebe.model.bpmn.instance.Process;
import io.camunda.zeebe.model.bpmn.instance.SequenceFlow;
import io.camunda.zeebe.model.bpmn.instance.ServiceTask;
import io.camunda.zeebe.model.bpmn.instance.UserTask;
import io.camunda.zeebe.model.bpmn.instance.bpmndi.BpmnDiagram;
import io.camunda.zeebe.model.bpmn.instance.bpmndi.BpmnEdge;
import io.camunda.zeebe.model.bpmn.instance.bpmndi.BpmnPlane;
import io.camunda.zeebe.model.bpmn.instance.bpmndi.BpmnShape;
import io.camunda.zeebe.model.bpmn.instance.dc.Bounds;
import io.camunda.zeebe.model.bpmn.instance.di.Waypoint;
import io.camunda.zeebe.model.bpmn.instance.zeebe.ZeebeHeader;
import io.camunda.zeebe.model.bpmn.instance.zeebe.ZeebeInput;
import io.camunda.zeebe.model.bpmn.instance.zeebe.ZeebeIoMapping;
import io.camunda.zeebe.model.bpmn.instance.zeebe.ZeebeOutput;
import io.camunda.zeebe.model.bpmn.instance.zeebe.ZeebeProperties;
import io.camunda.zeebe.model.bpmn.instance.zeebe.ZeebeProperty;
import io.camunda.zeebe.model.bpmn.instance.zeebe.ZeebeTaskDefinition;
import io.camunda.zeebe.model.bpmn.instance.zeebe.ZeebeTaskHeaders;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class RewriteService {

    private static final String ZEEBE_NS = "http://camunda.org/schema/zeebe/1.0";
    private static final String MODELER_NS = "http://camunda.org/schema/modeler/1.0";

    private final RewriterProps props;
    private final PolicyService policyService;
    private final ProcessService processPersistenceService;

    public RewritePreviewResponse rewritePreview(
            String processKey,
            String name,
            String originalBpmnXml,
            String userTaskId,
            String policyId
    ) {
        if (policyId == null || policyId.isBlank()) {
            throw new IllegalArgumentException("policyId must not be blank");
        }

        if (userTaskId == null || userTaskId.isBlank()) {
            throw new IllegalArgumentException("userTaskId must not be blank");
        }

        if (originalBpmnXml == null || originalBpmnXml.isBlank()) {
            throw new IllegalArgumentException("originalBpmnXml must not be blank");
        }

        String rewrittenBpmnXml = rewrite(originalBpmnXml, userTaskId, policyId);

        return new RewritePreviewResponse(
                processKey,
                name,
                policyId,
                userTaskId,
                originalBpmnXml,
                rewrittenBpmnXml
        );
    }

    public RewriteProcessResponse rewritePersistedProcess(String processKey) {
        ProcessEntity processEntity = processPersistenceService.getByProcessKeyOrThrow(processKey);

        if (processEntity.getPolicyId() == null || processEntity.getPolicyId().isBlank()) {
            throw new IllegalArgumentException("Process has no policyId: " + processKey);
        }

        String rewritten = rewrite(
                processEntity.getOriginalBpmnXml(),
                processEntity.getUserTaskId(),
                processEntity.getPolicyId()
        );

        ProcessEntity updated = processPersistenceService.saveRewrittenBpmn(
                processKey,
                rewritten,
                "REWRITTEN"
        );

        return new RewriteProcessResponse(
                updated.getProcessKey(),
                updated.getPolicyId(),
                updated.getStatus(),
                updated.getRewrittenBpmnXml()
        );
    }

    /**
     * Adds Camunda Modeler template metadata to the injected service task.
     */
    private void applyTemplateMarker(ServiceTask serviceTask) {
        var element = serviceTask.getDomElement();
        var document = element.getDocument();

        document.registerNamespace("zeebe", ZEEBE_NS);
//      document.registerNamespace("modeler", MODELER_NS);

        element.setAttribute(ZEEBE_NS, "modelerTemplate", props.getTemplate().getId());
        element.setAttribute(
                ZEEBE_NS,
                "modelerTemplateVersion",
                String.valueOf(props.getTemplate().getVersion())
        );

        if (props.getTemplate().getIconDataUri() != null
                && !props.getTemplate().getIconDataUri().isBlank()) {
            element.setAttribute(
                    ZEEBE_NS,
                    "modelerTemplateIcon",
                    props.getTemplate().getIconDataUri()
            );
        }
    }

    /**
     * Inserts the Spyglass connector before the target user task and adjusts routing.
     */
    private String rewrite(String bpmnXml, String userTaskId, String policyId) {
        try {
            BpmnModelInstance model = Bpmn.readModelFromStream(
                    new ByteArrayInputStream(bpmnXml.getBytes(StandardCharsets.UTF_8))
            );

            ensureZeebeNamespace(model);

            Process process = model.getDefinitions().getRootElements().stream()
                    .filter(Process.class::isInstance)
                    .map(Process.class::cast)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("No <process> found"));

            UserTask manualTask = model.getModelElementById(userTaskId);
            if (manualTask == null) {
                throw new IllegalArgumentException("UserTask id '" + userTaskId + "' not found");
            }

            // Idempotency: if the task is already marked as injected, return as-is.
            if (alreadyInjected(manualTask)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                Bpmn.writeModelToStream(out, model);
                return out.toString(StandardCharsets.UTF_8);
            }

            SequenceFlow incomingToManual = manualTask.getIncoming().stream()
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("UserTask has no incoming flow"));

            FlowNode previousNode = incomingToManual.getSource();

            // Ensure there is a gateway immediately after the manual task.
            ExclusiveGateway gatewayAfterManual = ensureGatewayRightAfterManual(model, process, manualTask);

            RewritePolicySpec contextSpec = policyService.getRewritePolicySpec(policyId);

            if (!process.getId().equals(contextSpec.processId())) {
                throw new IllegalArgumentException(
                        "Policy processId mismatch: BPMN processId=" + process.getId()
                                + ", policy processId=" + contextSpec.processId()
                );
            }

            if (!gatewayAfterManual.getId().equals(contextSpec.gatewayId())) {
                throw new IllegalArgumentException(
                        "Policy gatewayId mismatch: rewritten gatewayId=" + gatewayAfterManual.getId()
                                + ", policy gatewayId=" + contextSpec.gatewayId()
                );
            }

            // Insert ServiceTask + gateway before the manual task.
            ServiceTask serviceTask = model.newInstance(ServiceTask.class);
            serviceTask.setId(uniqueId(model, props.getNaming().getPrecheckServiceBaseId()));
            serviceTask.setName(props.getNaming().getServiceTaskLabel());

            ExclusiveGateway gatewayBeforeManual = model.newInstance(ExclusiveGateway.class);
            gatewayBeforeManual.setId(uniqueId(model, props.getNaming().getGwInjectedBaseId()));
            gatewayBeforeManual.setName(props.getNaming().getGwBeforeLabel());

            process.getFlowElements().add(serviceTask);
            process.getFlowElements().add(gatewayBeforeManual);

            // Retarget prev -> manual into prev -> serviceTask.
            incomingToManual.setTarget(serviceTask);
            manualTask.getIncoming().remove(incomingToManual);
            if (!serviceTask.getIncoming().contains(incomingToManual)) {
                serviceTask.getIncoming().add(incomingToManual);
            }

            SequenceFlow serviceToGateway = connect(
                    model,
                    process,
                    serviceTask,
                    gatewayBeforeManual,
                    props.getNaming().getFlowSvcGwId()
            );

            SequenceFlow passFlow = connect(
                    model,
                    process,
                    gatewayBeforeManual,
                    gatewayAfterManual,
                    props.getNaming().getFlowPassId()
            );

            SequenceFlow fallbackFlow = connect(
                    model,
                    process,
                    gatewayBeforeManual,
                    manualTask,
                    props.getNaming().getFlowFallbackId()
            );

            gatewayBeforeManual.setDefault(fallbackFlow);

            // Convert the service task into the Spyglass connector.
            makeSpyglassConnector(
                    model,
                    process,
                    serviceTask,
                    gatewayAfterManual,
                    policyId,
                    contextSpec
            );

//          setPassCondition(model, passFlow, props.connector.passCondition);
//          setPassCondition(model, fallbackFlow, props.connector.fallbackCondition);
            setPassCondition(model, passFlow, "=spyglassAuto = true");
            gatewayBeforeManual.setDefault(fallbackFlow);

            // Update diagram layout and edges.
            updateDi(
                    model,
                    previousNode,
                    serviceTask,
                    gatewayBeforeManual,
                    manualTask,
                    gatewayAfterManual,
                    incomingToManual.getId(),
                    serviceToGateway.getId(),
                    passFlow.getId(),
                    fallbackFlow.getId()
            );

            // Mark injected elements for idempotency.
            markInjected(model, serviceTask, gatewayBeforeManual, manualTask);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Bpmn.writeModelToStream(out, model);
            return out.toString(StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Rewrite failed: " + e.getMessage(), e);
        }
    }

    private boolean alreadyInjected(UserTask manualTask) {
        ExtensionElements extensionElements = manualTask.getExtensionElements();
        if (extensionElements == null) {
            return false;
        }

        ZeebeProperties zeebeProperties = extensionElements.getChildElementsByType(ZeebeProperties.class)
                .stream()
                .findFirst()
                .orElse(null);

        if (zeebeProperties == null) {
            return false;
        }

        for (ZeebeProperty property : zeebeProperties.getProperties()) {
            if ("spyglass".equals(property.getName())
                    && "true".equalsIgnoreCase(property.getValue())) {
                return true;
            }
        }

        return false;
    }

    private ZeebeProperties ensureZeebeProperties(BpmnModelInstance model, BaseElement element) {
        ExtensionElements extensionElements = element.getExtensionElements();
        if (extensionElements == null) {
            extensionElements = model.newInstance(ExtensionElements.class);
            element.setExtensionElements(extensionElements);
        }

        ZeebeProperties zeebeProperties = extensionElements.getChildElementsByType(ZeebeProperties.class)
                .stream()
                .findFirst()
                .orElse(null);

        if (zeebeProperties == null) {
            zeebeProperties = model.newInstance(ZeebeProperties.class);
            extensionElements.addChildElement(zeebeProperties);
        }

        return zeebeProperties;
    }

    private void addZeebeProperty(BpmnModelInstance model, BaseElement element, String name, String value) {
        ZeebeProperties zeebeProperties = ensureZeebeProperties(model, element);

        ZeebeProperty property = model.newInstance(ZeebeProperty.class);
        property.setName(name);
        property.setValue(value);

        zeebeProperties.addChildElement(property);
    }

    private void ensureZeebeNamespace(BpmnModelInstance model) {
        model.getDefinitions().getDomElement().registerNamespace("zeebe", ZEEBE_NS);
    }

    /**
     * Ensures that a gateway exists immediately after the manual task.
     * If one already exists, it is reused.
     */
    private ExclusiveGateway ensureGatewayRightAfterManual(
            BpmnModelInstance model,
            Process process,
            UserTask manualTask
    ) {
        Optional<ExclusiveGateway> existingGateway = manualTask.getOutgoing().stream()
                .map(SequenceFlow::getTarget)
                .filter(ExclusiveGateway.class::isInstance)
                .map(ExclusiveGateway.class::cast)
                .findFirst();

        if (existingGateway.isPresent()) {
            return existingGateway.get();
        }

        ExclusiveGateway gateway = model.newInstance(ExclusiveGateway.class);
        gateway.setId(uniqueId(model, props.getNaming().getGwAfterManualBaseId()));
        process.getFlowElements().add(gateway);

        List<SequenceFlow> oldOutgoingFlows = new ArrayList<>(manualTask.getOutgoing());

        SequenceFlow manualToGateway = connect(
                model,
                process,
                manualTask,
                gateway,
                uniqueId(model, "flow_manual_gwAfter")
        );

        for (SequenceFlow oldFlow : oldOutgoingFlows) {
            reconnectPreservingCondition(
                    model,
                    process,
                    gateway,
                    oldFlow,
                    oldFlow.getTarget()
            );
        }

        BpmnPlane plane = model.getModelElementsByType(BpmnDiagram.class).stream()
                .findFirst()
                .map(BpmnDiagram::getBpmnPlane)
                .orElse(null);

        if (plane != null) {
            BpmnShape manualShape = findShape(plane, manualTask.getId()).orElse(null);

            double gap = props.getLayout().getGapX();
            double gatewayWidth = props.getLayout().getGateway().getWidth();
            double gatewayHeight = props.getLayout().getGateway().getHeight();

            double x = manualShape != null
                    ? manualShape.getBounds().getX() + manualShape.getBounds().getWidth() + gap
                    : 420;

            double y = manualShape != null
                    ? manualShape.getBounds().getY() + 15
                    : 120;

            BpmnShape gatewayShape = ensureShape(model, plane, gateway, x, y, gatewayWidth, gatewayHeight);

            if (manualShape != null) {
                BpmnEdge edge = ensureEdge(model, plane, manualToGateway.getId());
                setStraightEdge(
                        model,
                        edge,
                        centerRight(manualShape.getBounds()),
                        centerLeft(gatewayShape.getBounds())
                );
                relayoutEdgeLabel(model, edge);
            }

            for (SequenceFlow outgoingFlow : gateway.getOutgoing()) {
                FlowNode target = outgoingFlow.getTarget();
                BpmnShape targetShape = findShape(plane, target.getId()).orElse(null);
                if (targetShape != null) {
                    BpmnEdge edge = ensureEdge(model, plane, outgoingFlow.getId());
                    setStraightEdge(
                            model,
                            edge,
                            centerRight(gatewayShape.getBounds()),
                            centerLeft(targetShape.getBounds())
                    );
                    relayoutEdgeLabel(model, edge);
                }
            }
        }

        return gateway;
    }

    /**
     * Configures the service task as the Spyglass connector.
     */
    private void makeSpyglassConnector(
            BpmnModelInstance model,
            Process process,
            ServiceTask serviceTask,
            ExclusiveGateway gatewayAfterManual,
            String policyId,
            RewritePolicySpec contextSpec
    ) {
        ExtensionElements extensionElements = Optional.ofNullable(serviceTask.getExtensionElements())
                .orElseGet(() -> {
                    ExtensionElements newExtensionElements = model.newInstance(ExtensionElements.class);
                    serviceTask.setExtensionElements(newExtensionElements);
                    return newExtensionElements;
                });

        ZeebeTaskDefinition taskDefinition = model.newInstance(ZeebeTaskDefinition.class);
        taskDefinition.setType(props.getConnector().getType());
        taskDefinition.setRetries(props.getConnector().getRetries());

        ZeebeIoMapping ioMapping = model.newInstance(ZeebeIoMapping.class);

        ioMapping.addChildElement(zeebeInput(model, "policyId", policyId));

        if (contextSpec.threshold() != null) {
            ioMapping.addChildElement(
                    zeebeInput(model, "threshold", String.valueOf(contextSpec.threshold()))
            );
        }

        if (contextSpec.allowedOutcomes() != null && !contextSpec.allowedOutcomes().isEmpty()) {
            String csv = String.join(",", contextSpec.allowedOutcomes());
            ioMapping.addChildElement(zeebeInput(model, "allowedOutcomesCsv", csv));
        }

        ioMapping.addChildElement(zeebeInput(model, "processId", process.getId()));
        ioMapping.addChildElement(zeebeInput(model, "gatewayId", gatewayAfterManual.getId()));

        String applyMode = contextSpec.applyMode();

        // Patch propagation depends on applyMode:
        // - never: do not write patch values to root variables
        // - onlyIfAutoTrue: write patch only on automatic path
        // - always: write patch whenever a patch value exists (supports pre-fill mode)
        if (contextSpec.patchKeys() != null && !"never".equals(applyMode)) {
            for (String key : contextSpec.patchKeys()) {
                if (key == null || key.isBlank()) {
                    continue;
                }

                String feel;

                if ("always".equals(applyMode)) {
                    feel =
                            "=if spyglass.patch." + key + " != null and spyglass.patch." + key + " != \"\" " +
                                    "then spyglass.patch." + key +
                                    " else " + key;
                } else {
                    // default / onlyIfAutoTrue
                    feel =
                            "=if spyglass.auto = true " +
                                    "then spyglass.patch." + key +
                                    " else " + key;
                }

                ioMapping.addChildElement(zeebeOutput(model, feel, key));
            }
        }

//        // Safe mode: apply the patch to root variables only when auto=true.
//        if (contextSpec.patchKeys() != null) {
//            for (String key : contextSpec.patchKeys()) {
//                if (key == null || key.isBlank()) {
//                    continue;
//                }
//
//                String feel =
//                        "=if spyglass.auto = true " +
//                                "then spyglass.patch." + key +
//                                " else " + key;
//
//                ioMapping.addChildElement(zeebeOutput(model, feel, key));
//            }
//        }

        ZeebeTaskHeaders taskHeaders = null;
        if (props.getIo().isAddHeaders() || props.getConnector().isUseResultVariableHeader()) {
            taskHeaders = model.newInstance(ZeebeTaskHeaders.class);

            if (props.getConnector().isUseResultVariableHeader()) {
                taskHeaders.addChildElement(
                        zeebeHeader(
                                model,
                                "resultVariable",
                                props.getConnector().getResultVariable()
                        )
                );
            }

            taskHeaders.addChildElement(zeebeHeader(model, "X-Feature", "SpyglassV1"));
        }

        extensionElements.addChildElement(taskDefinition);
        extensionElements.addChildElement(ioMapping);

        if (taskHeaders != null) {
            extensionElements.addChildElement(taskHeaders);
        }

        ioMapping.addChildElement(zeebeOutput(model, "= spyglass.auto", "spyglassAuto"));
        ioMapping.addChildElement(zeebeOutput(model, "= spyglass.outcome", "spyglassOutcome"));
        ioMapping.addChildElement(zeebeOutput(model, "= spyglass.confidence", "spyglassConfidence"));

        applyTemplateMarker(serviceTask);
    }

    /**
     * Sets a FEEL condition expression on a sequence flow.
     */
    private void setPassCondition(BpmnModelInstance model, SequenceFlow flow, String feel) {
        ConditionExpression conditionExpression = model.newInstance(ConditionExpression.class);
        conditionExpression.setTextContent(feel);
        flow.setConditionExpression(conditionExpression);
    }

    /**
     * Connects two flow nodes with a sequence flow.
     */
    private static SequenceFlow connect(
            BpmnModelInstance model,
            Process process,
            FlowNode source,
            FlowNode target,
            String id
    ) {
        SequenceFlow flow = model.newInstance(SequenceFlow.class);
        flow.setId(id);
        flow.setSource(source);
        flow.setTarget(target);

        process.getFlowElements().add(flow);
        source.getOutgoing().add(flow);
        target.getIncoming().add(flow);

        return flow;
    }

    private static String uniqueId(BpmnModelInstance model, String base) {
        String id = base;
        int index = 1;

        while (model.getModelElementById(id) != null) {
            id = base + "_" + index++;
        }

        return id;
    }

    /* ================= Diagram Interchange / Layout ================= */

    private void updateDi(
            BpmnModelInstance model,
            FlowNode previousNode,
            ServiceTask serviceTask,
            ExclusiveGateway gatewayBeforeManual,
            UserTask manualTask,
            FlowNode gatewayAfterManual,
            String reusedIncomingId,
            String serviceToGatewayId,
            String passId,
            String fallbackId
    ) {
        BpmnPlane plane = model.getModelElementsByType(BpmnDiagram.class).stream()
                .findFirst()
                .map(BpmnDiagram::getBpmnPlane)
                .orElse(null);

        if (plane == null) {
            return;
        }

        BpmnShape previousShape = findShape(plane, previousNode.getId()).orElse(null);
        BpmnShape manualShape = findShape(plane, manualTask.getId()).orElse(null);
        BpmnShape afterShape = findShape(plane, gatewayAfterManual.getId()).orElse(null);

        double gapX = props.getLayout().getGapX();
        double serviceWidth = props.getLayout().getServiceTask().getWidth();
        double serviceHeight = props.getLayout().getServiceTask().getHeight();
        double gatewayWidth = props.getLayout().getGateway().getWidth();
        double gatewayHeight = props.getLayout().getGateway().getHeight();
        double dropUserTaskY = props.getLayout().getDropUserTaskY();

        double previousRight = previousShape != null
                ? previousShape.getBounds().getX() + previousShape.getBounds().getWidth()
                : 200;

        double baseY = manualShape != null
                ? manualShape.getBounds().getY()
                : (previousShape != null ? previousShape.getBounds().getY() : 120);

        // Make room for [ServiceTask + Gateway].
        double neededWidth = serviceWidth + gapX + gatewayWidth;
        double injectionX = previousRight + gapX;
        double delta = neededWidth + gapX;

        shiftElementsRight(plane, injectionX, delta);

        previousShape = findShape(plane, previousNode.getId()).orElse(previousShape);
        manualShape = findShape(plane, manualTask.getId()).orElse(manualShape);
        afterShape = findShape(plane, gatewayAfterManual.getId()).orElse(afterShape);

        double serviceX = previousRight + gapX;
        double serviceY = baseY;
        double gatewayX = serviceX + serviceWidth + gapX;
        double gatewayY = serviceY + 15;

        BpmnShape serviceShape = ensureShape(
                model,
                plane,
                serviceTask,
                serviceX,
                serviceY,
                serviceWidth,
                serviceHeight
        );

        BpmnShape gatewayBeforeShape = ensureShape(
                model,
                plane,
                gatewayBeforeManual,
                gatewayX,
                gatewayY,
                gatewayWidth,
                gatewayHeight
        );

        // Drop the user task down visually.
        shiftElementDown(plane, manualTask, dropUserTaskY);
        manualShape = findShape(plane, manualTask.getId()).orElse(manualShape);

        if (previousShape != null) {
            BpmnEdge edge = ensureEdge(model, plane, reusedIncomingId);
            setStraightEdge(
                    model,
                    edge,
                    centerRight(previousShape.getBounds()),
                    centerLeft(serviceShape.getBounds())
            );
            relayoutEdgeLabel(model, edge);
        }

        {
            BpmnEdge edge = ensureEdge(model, plane, serviceToGatewayId);
            setStraightEdge(
                    model,
                    edge,
                    centerRight(serviceShape.getBounds()),
                    centerLeft(gatewayBeforeShape.getBounds())
            );
            relayoutEdgeLabel(model, edge);
        }

        if (afterShape != null) {
            BpmnEdge edge = ensureEdge(model, plane, passId);
            setStraightEdge(
                    model,
                    edge,
                    centerRight(gatewayBeforeShape.getBounds()),
                    centerLeft(afterShape.getBounds())
            );
            relayoutEdgeLabel(model, edge);
        }

        // Draw the fallback path around the user task.
        if (manualShape != null) {
            BpmnEdge edge = ensureEdge(model, plane, fallbackId);
            setElbowEdgeVH(
                    model,
                    edge,
                    centerBottom(gatewayBeforeShape.getBounds()),
                    centerLeft(manualShape.getBounds()),
                    30
            );
            relayoutEdgeLabel(model, edge);
        }

        if (manualShape != null && afterShape != null) {
            SequenceFlow manualToAfter = manualTask.getOutgoing().stream()
                    .filter(flow -> flow.getTarget() == gatewayAfterManual)
                    .findFirst()
                    .orElse(null);

            if (manualToAfter != null) {
                BpmnEdge edge = ensureEdge(model, plane, manualToAfter.getId());
                setElbowEdgeHV(
                        model,
                        edge,
                        centerRight(manualShape.getBounds()),
                        centerBottom(afterShape.getBounds()),
                        30
                );
                relayoutEdgeLabel(model, edge);
            }
        }
    }

    private static Optional<BpmnShape> findShape(BpmnPlane plane, String elementId) {
        return plane.getChildElementsByType(BpmnShape.class).stream()
                .filter(shape -> shape.getBpmnElement() != null
                        && elementId.equals(shape.getBpmnElement().getId()))
                .findFirst();
    }

    private static Optional<BpmnEdge> findEdge(BpmnPlane plane, String flowId) {
        return plane.getChildElementsByType(BpmnEdge.class).stream()
                .filter(edge -> edge.getBpmnElement() != null
                        && flowId.equals(edge.getBpmnElement().getId()))
                .findFirst();
    }

    private static BpmnEdge ensureEdge(BpmnModelInstance model, BpmnPlane plane, String flowId) {
        return findEdge(plane, flowId).orElseGet(() -> {
            BpmnEdge edge = model.newInstance(BpmnEdge.class);
            edge.setBpmnElement(model.getModelElementById(flowId));
            plane.addChildElement(edge);
            return edge;
        });
    }

    private static BpmnShape ensureShape(
            BpmnModelInstance model,
            BpmnPlane plane,
            BaseElement element,
            double x,
            double y,
            double width,
            double height
    ) {
        BpmnShape shape = findShape(plane, element.getId()).orElse(null);

        if (shape == null) {
            shape = model.newInstance(BpmnShape.class);
            shape.setBpmnElement(element);

            Bounds bounds = model.newInstance(Bounds.class);
            bounds.setX(x);
            bounds.setY(y);
            bounds.setWidth(width);
            bounds.setHeight(height);

            shape.setBounds(bounds);

            if (element instanceof ExclusiveGateway) {
                shape.setMarkerVisible(true);
            }

            plane.addChildElement(shape);
            return shape;
        }

        Bounds bounds = shape.getBounds();
        if (bounds == null) {
            bounds = model.newInstance(Bounds.class);
            shape.setBounds(bounds);
        }

        bounds.setX(x);
        bounds.setY(y);
        bounds.setWidth(width);
        bounds.setHeight(height);

        if (element instanceof ExclusiveGateway) {
            shape.setMarkerVisible(true);
        }

        return shape;
    }

    private static void shiftElementsRight(BpmnPlane plane, double thresholdX, double delta) {
        for (BpmnShape shape : plane.getChildElementsByType(BpmnShape.class)) {
            Bounds bounds = shape.getBounds();
            if (bounds != null && bounds.getX() >= thresholdX) {
                shiftShapeWithLabel(shape, delta, 0);
            }
        }

        for (BpmnEdge edge : plane.getChildElementsByType(BpmnEdge.class)) {
            for (Waypoint waypoint : edge.getWaypoints()) {
                if (waypoint.getX() >= thresholdX) {
                    waypoint.setX(waypoint.getX() + delta);
                }
            }

            if (edge.getBpmnLabel() != null && edge.getBpmnLabel().getBounds() != null) {
                Bounds labelBounds = edge.getBpmnLabel().getBounds();
                if (labelBounds.getX() >= thresholdX) {
                    labelBounds.setX(labelBounds.getX() + delta);
                }
            }
        }
    }

    private static void shiftElementDown(BpmnPlane plane, BaseElement element, double deltaY) {
        BpmnShape shape = findShape(plane, element.getId()).orElse(null);
        if (shape != null) {
            shiftShapeWithLabel(shape, 0, deltaY);
        }

        for (BpmnEdge edge : plane.getChildElementsByType(BpmnEdge.class)) {
            if (edge.getBpmnElement() instanceof SequenceFlow flow) {
                if (flow.getSource() == element || flow.getTarget() == element) {
                    for (Waypoint waypoint : edge.getWaypoints()) {
                        waypoint.setY(waypoint.getY() + deltaY);
                    }
                }
            }
        }
    }

    private static void setStraightEdge(BpmnModelInstance model, BpmnEdge edge, Pt from, Pt to) {
        edge.getWaypoints().clear();

        Waypoint w1 = model.newInstance(Waypoint.class);
        w1.setX(from.x);
        w1.setY(from.y);

        Waypoint w2 = model.newInstance(Waypoint.class);
        w2.setX(to.x);
        w2.setY(to.y);

        edge.getWaypoints().add(w1);
        edge.getWaypoints().add(w2);
    }

    private static void setElbowEdgeVH(BpmnModelInstance model, BpmnEdge edge, Pt from, Pt to, double pad) {
        edge.getWaypoints().clear();

        Waypoint a = model.newInstance(Waypoint.class);
        a.setX(from.x);
        a.setY(from.y);

        Waypoint b = model.newInstance(Waypoint.class);
        b.setX(from.x);
        b.setY(to.y);

        Waypoint c = model.newInstance(Waypoint.class);
        c.setX(to.x + (to.x < from.x ? pad : -pad));
        c.setY(to.y);

        Waypoint d = model.newInstance(Waypoint.class);
        d.setX(to.x);
        d.setY(to.y);

        edge.getWaypoints().add(a);
        edge.getWaypoints().add(b);
        edge.getWaypoints().add(c);
        edge.getWaypoints().add(d);
    }

    private static void setElbowEdgeHV(BpmnModelInstance model, BpmnEdge edge, Pt from, Pt to, double pad) {
        edge.getWaypoints().clear();

        Waypoint a = model.newInstance(Waypoint.class);
        a.setX(from.x);
        a.setY(from.y);

        Waypoint b = model.newInstance(Waypoint.class);
        b.setX(to.x);
        b.setY(from.y);

        Waypoint c = model.newInstance(Waypoint.class);
        c.setX(to.x);
        c.setY(to.y + (to.y < from.y ? pad : -pad));

        Waypoint d = model.newInstance(Waypoint.class);
        d.setX(to.x);
        d.setY(to.y);

        edge.getWaypoints().add(a);
        edge.getWaypoints().add(b);
        edge.getWaypoints().add(c);
        edge.getWaypoints().add(d);
    }

    private static Pt centerLeft(Bounds bounds) {
        return new Pt(bounds.getX(), bounds.getY() + bounds.getHeight() / 2);
    }

    private static Pt centerRight(Bounds bounds) {
        return new Pt(bounds.getX() + bounds.getWidth(), bounds.getY() + bounds.getHeight() / 2);
    }

    private static Pt centerTop(Bounds bounds) {
        return new Pt(bounds.getX() + bounds.getWidth() / 2, bounds.getY());
    }

    private static Pt centerBottom(Bounds bounds) {
        return new Pt(bounds.getX() + bounds.getWidth() / 2, bounds.getY() + bounds.getHeight());
    }

    private record Pt(double x, double y) {
    }

    /* ---------- Zeebe helper creators ---------- */

    private ZeebeInput zeebeInput(BpmnModelInstance model, String name, String expression) {
        ZeebeInput input = model.newInstance(ZeebeInput.class);
        input.setSource(expression);
        input.setTarget(name);
        return input;
    }

    private ZeebeOutput zeebeOutput(BpmnModelInstance model, String source, String target) {
        ZeebeOutput output = model.newInstance(ZeebeOutput.class);
        output.setSource(source);
        output.setTarget(target);
        return output;
    }

    private ZeebeHeader zeebeHeader(BpmnModelInstance model, String key, String value) {
        ZeebeHeader header = model.newInstance(ZeebeHeader.class);
        header.setKey(key);
        header.setValue(value);
        return header;
    }

    private void markInjected(BpmnModelInstance model, FlowNode... nodes) {
        for (FlowNode node : nodes) {
            addZeebeProperty(model, node, "spyglass", "true");
        }
    }

    private SequenceFlow reconnectPreservingCondition(
            BpmnModelInstance model,
            Process process,
            ExclusiveGateway gateway,
            SequenceFlow oldFlow,
            FlowNode newTarget
    ) {
        ConditionExpression oldCondition = oldFlow.getConditionExpression();
        boolean isDefault = oldFlow.equals(gateway.getDefault());

        oldFlow.getSource().getOutgoing().remove(oldFlow);
        oldFlow.getTarget().getIncoming().remove(oldFlow);
        process.getFlowElements().remove(oldFlow);

        SequenceFlow newFlow = model.newInstance(SequenceFlow.class);
        newFlow.setId(oldFlow.getId());
        newFlow.setSource(gateway);
        newFlow.setTarget(newTarget);

        if (oldCondition != null) {
            ConditionExpression copiedCondition = model.newInstance(ConditionExpression.class);
            copiedCondition.setTextContent(oldCondition.getTextContent());
            newFlow.setConditionExpression(copiedCondition);
        }

        process.getFlowElements().add(newFlow);
        gateway.getOutgoing().add(newFlow);
        newTarget.getIncoming().add(newFlow);

        if (isDefault) {
            gateway.setDefault(newFlow);
        }

        return newFlow;
    }

    private static void shiftShapeWithLabel(BpmnShape shape, double dx, double dy) {
        if (shape == null || shape.getBounds() == null) {
            return;
        }

        Bounds bounds = shape.getBounds();
        bounds.setX(bounds.getX() + dx);
        bounds.setY(bounds.getY() + dy);

        var label = shape.getBpmnLabel();
        if (label != null && label.getBounds() != null) {
            Bounds labelBounds = label.getBounds();
            labelBounds.setX(labelBounds.getX() + dx);
            labelBounds.setY(labelBounds.getY() + dy);
        }
    }

    private static void relayoutEdgeLabel(BpmnModelInstance model, BpmnEdge edge) {
        if (edge == null) {
            return;
        }

        var label = edge.getBpmnLabel();
        if (label == null) {
            return;
        }

        Bounds labelBounds = label.getBounds();
        if (labelBounds == null) {
            labelBounds = model.newInstance(Bounds.class);
            label.setBounds(labelBounds);
        }

        List<Waypoint> waypoints = new ArrayList<>(edge.getWaypoints());
        if (waypoints.size() < 2) {
            return;
        }

        Waypoint a;
        Waypoint b;

        if (waypoints.size() == 2) {
            a = waypoints.get(0);
            b = waypoints.get(1);
        } else {
            int mid = Math.max(0, (waypoints.size() / 2) - 1);
            a = waypoints.get(mid);
            b = waypoints.get(mid + 1);
        }

        double midX = (a.getX() + b.getX()) / 2.0;
        double midY = (a.getY() + b.getY()) / 2.0;

        double width = labelBounds.getWidth() > 0 ? labelBounds.getWidth() : 90;
        double height = labelBounds.getHeight() > 0 ? labelBounds.getHeight() : 20;

        labelBounds.setX(midX - width / 2.0);
        labelBounds.setY(midY - height - 5);
        labelBounds.setWidth(width);
        labelBounds.setHeight(height);
    }
}