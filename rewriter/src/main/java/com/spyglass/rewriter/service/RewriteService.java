package com.spyglass.rewriter.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.spyglass.rewriter.config.RewriterProps;
import com.spyglass.rewriter.model.RewritePolicySpec;
import com.spyglass.rewriter.model.RewriteProcessResponse;
import com.spyglass.rewriter.persistence.ProcessEntity;
import io.camunda.zeebe.model.bpmn.Bpmn;
import io.camunda.zeebe.model.bpmn.BpmnModelInstance;
import io.camunda.zeebe.model.bpmn.instance.*;
import io.camunda.zeebe.model.bpmn.instance.Process;
import io.camunda.zeebe.model.bpmn.instance.bpmndi.BpmnDiagram;
import io.camunda.zeebe.model.bpmn.instance.bpmndi.BpmnEdge;
import io.camunda.zeebe.model.bpmn.instance.bpmndi.BpmnPlane;
import io.camunda.zeebe.model.bpmn.instance.bpmndi.BpmnShape;
import io.camunda.zeebe.model.bpmn.instance.dc.Bounds;
import io.camunda.zeebe.model.bpmn.instance.di.Waypoint;
import io.camunda.zeebe.model.bpmn.instance.zeebe.*;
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
    private final PolicyQueryService policyQueryService;
    private final ProcessPersistenceService processPersistenceService;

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

    private void applyTemplateMarker(ServiceTask svc) {
        var el = svc.getDomElement();
        var doc = el.getDocument();

        // гарантируем оба namespace'а
        doc.registerNamespace("zeebe", ZEEBE_NS);
//    doc.registerNamespace("modeler", MODELER_NS);

        // ВАЖНО: указываем ЛОКАЛЬНЫЕ имена атрибутов,
        // а namespace — MODELER_NS
        el.setAttribute(ZEEBE_NS, "modelerTemplate", props.getTemplate().getId());
        el.setAttribute(ZEEBE_NS, "modelerTemplateVersion", String.valueOf(props.getTemplate().getVersion()));

        // ВАЖНО: чтобы иконка появилась на диаграмме без ручного Apply:
        if (props.getTemplate().getIconDataUri() != null && !props.getTemplate().getIconDataUri().isBlank()) {
            el.setAttribute("http://camunda.org/schema/zeebe/1.0", "modelerTemplateIcon", props.getTemplate().getIconDataUri());
        }
    }

    /**
     * Главный метод: вставляет Spyglass-коннектор перед UserTask и настраивает роутинг.
     */
    private String rewrite(String bpmnXml, String userTaskId, String policyId) {
        try {
            BpmnModelInstance model = Bpmn.readModelFromStream(
                    new ByteArrayInputStream(bpmnXml.getBytes(StandardCharsets.UTF_8)));

            ensureZeebeNamespace(model); // важно: чтобы zeebe:* распознавались

            Process process = model.getDefinitions().getRootElements().stream()
                    .filter(Process.class::isInstance).map(Process.class::cast)
                    .findFirst().orElseThrow(() -> new IllegalStateException("No <process> found"));

            UserTask manual = model.getModelElementById(userTaskId);
            if (manual == null) throw new IllegalArgumentException("UserTask id '" + userTaskId + "' not found");

            // Идемпотентность: если уже помечено, выходим как есть
            if (alreadyInjected(manual)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                Bpmn.writeModelToStream(out, model);
                return out.toString(StandardCharsets.UTF_8);
            }

            SequenceFlow inToManual = manual.getIncoming().stream().findFirst()
                    .orElseThrow(() -> new IllegalStateException("UserTask has no incoming flow"));
            FlowNode prev = inToManual.getSource();

            // 1) Гейт сразу ПОСЛЕ manual
            var gwAfter = ensureGatewayRightAfterManual(model, process, manual);

            RewritePolicySpec contextSpec = policyQueryService.getRewritePolicySpec(policyId);

            if (!process.getId().equals(contextSpec.processId())) {
                throw new IllegalArgumentException(
                        "Policy processId mismatch: BPMN processId=" + process.getId()
                                + ", policy processId=" + contextSpec.processId()
                );
            }

            if (!gwAfter.getId().equals(contextSpec.gatewayId())) {
                throw new IllegalArgumentException(
                        "Policy gatewayId mismatch: rewritten gatewayId=" + gwAfter.getId()
                                + ", policy gatewayId=" + contextSpec.gatewayId()
                );
            }

            // 2) Вставка ПЕРЕД manual: ServiceTask (как коннектор) + gateway
            ServiceTask svc = model.newInstance(ServiceTask.class);
            svc.setId(uniqueId(model, props.getNaming().getPrecheckServiceBaseId()));
            svc.setName(props.getNaming().getServiceTaskLabel());

            var gwBefore = model.newInstance(io.camunda.zeebe.model.bpmn.instance.ExclusiveGateway.class);
            gwBefore.setId(uniqueId(model, props.getNaming().getGwInjectedBaseId()));
            gwBefore.setName(props.getNaming().getGwBeforeLabel());

            process.getFlowElements().add(svc);
            process.getFlowElements().add(gwBefore);

            // retarget prev->manual на prev->svc
            inToManual.setTarget(svc);
            manual.getIncoming().remove(inToManual);
            if (!svc.getIncoming().contains(inToManual)) svc.getIncoming().add(inToManual);

            // новые флоу
            SequenceFlow svcToGw = connect(model, process, svc, gwBefore, props.getNaming().getFlowSvcGwId());
            SequenceFlow pass = connect(model, process, gwBefore, gwAfter, props.getNaming().getFlowPassId());
            SequenceFlow fallback = connect(model, process, gwBefore, manual, props.getNaming().getFlowFallbackId());
            gwBefore.setDefault(fallback);

            // 2a) превратить сервис-таск в коннектор (type/io/headers/result)
            makeSpyglassConnector(model, process, svc, gwAfter, policyId, contextSpec);

//            setPassCondition(model, pass, props.connector.passCondition);
//            setPassCondition(model, fallback, props.connector.fallbackCondition);
            setPassCondition(model, pass, "=spyglassAuto = true");
            gwBefore.setDefault(fallback);      // default без condition

            // 3) DI + layout
            updateDi(model, prev, svc, gwBefore, manual, gwAfter,
                    inToManual.getId(), svcToGw.getId(), pass.getId(), fallback.getId());

            // Маркер идемпотентности
            markInjected(model, svc, gwBefore, manual);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Bpmn.writeModelToStream(out, model);
            return out.toString(StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Rewrite failed: " + e.getMessage(), e);
        }
    }

    private boolean alreadyInjected(UserTask manual) {
        ExtensionElements ext = manual.getExtensionElements();
        if (ext == null) return false;

        ZeebeProperties zp = ext.getChildElementsByType(ZeebeProperties.class)
                .stream().findFirst().orElse(null);
        if (zp == null) return false;

        for (ZeebeProperty p : zp.getProperties()) {
            if ("spyglass".equals(p.getName()) && "true".equalsIgnoreCase(p.getValue())) {
                return true;
            }
        }
        return false;
    }

    private ZeebeProperties ensureZeebeProperties(BpmnModelInstance model, BaseElement element) {
        ExtensionElements ext = element.getExtensionElements();
        if (ext == null) {
            ext = model.newInstance(ExtensionElements.class);
            element.setExtensionElements(ext);
        }
        ZeebeProperties props = ext.getChildElementsByType(ZeebeProperties.class)
                .stream().findFirst().orElse(null);
        if (props == null) {
            props = model.newInstance(ZeebeProperties.class);
            ext.addChildElement(props);
        }
        return props;
    }

    private void addZeebeProperty(BpmnModelInstance model, BaseElement element, String name, String value) {
        ZeebeProperties props = ensureZeebeProperties(model, element);
        ZeebeProperty prop = model.newInstance(ZeebeProperty.class);
        prop.setName(name);
        prop.setValue(value);
        props.addChildElement(prop);
    }

    private void ensureZeebeNamespace(BpmnModelInstance model) {
        var dom = model.getDefinitions().getDomElement();
        dom.registerNamespace("zeebe", ZEEBE_NS);
    }

    /**
     * Вставить gateway сразу после manual, если его нет.
     */
    private ExclusiveGateway ensureGatewayRightAfterManual(
            BpmnModelInstance model,
            Process process,
            UserTask manual
    ) {

        // Если gateway уже есть сразу после manual — просто возвращаем его
        Optional<ExclusiveGateway> existing = manual.getOutgoing().stream()
                .map(SequenceFlow::getTarget)
                .filter(ExclusiveGateway.class::isInstance)
                .map(ExclusiveGateway.class::cast)
                .findFirst();

        if (existing.isPresent()) {
            return existing.get();
        }

        // 1. Создаём gateway
        ExclusiveGateway gw = model.newInstance(ExclusiveGateway.class);
        gw.setId(uniqueId(model, props.getNaming().getGwAfterManualBaseId()));
        process.getFlowElements().add(gw);

        // 2. Сохраняем ВСЕ исходящие флоуы manual
        var oldOutgoing = new ArrayList<>(manual.getOutgoing());

        // 3. manual -> gw
        SequenceFlow m2gw = connect(
                model,
                process,
                manual,
                gw,
                uniqueId(model, "flow_manual_gwAfter")
        );

        // 4. Каждый старый flow переподключаем от gw,
        //    СОХРАНЯЯ conditionExpression и default
        for (SequenceFlow oldFlow : oldOutgoing) {
            reconnectPreservingCondition(
                    model,
                    process,
                    gw,
                    oldFlow,
                    oldFlow.getTarget()
            );
        }

        // 5. DI (отрисовка)
        BpmnPlane plane = model.getModelElementsByType(BpmnDiagram.class).stream()
                .findFirst()
                .map(BpmnDiagram::getBpmnPlane)
                .orElse(null);

        if (plane != null) {
            BpmnShape manualSh = findShape(plane, manual.getId()).orElse(null);

            double gap = props.getLayout().getGapX();
            double gwW = props.getLayout().getGateway().getWidth();
            double gwH = props.getLayout().getGateway().getHeight();

            double x = manualSh != null
                    ? manualSh.getBounds().getX() + manualSh.getBounds().getWidth() + gap
                    : 420;
            double y = manualSh != null
                    ? manualSh.getBounds().getY() + 15
                    : 120;

            BpmnShape gwSh = ensureShape(model, plane, gw, x, y, gwW, gwH);

            // manual -> gw
            if (manualSh != null) {
                BpmnEdge edge = ensureEdge(model, plane, m2gw.getId());
                setStraightEdge(
                        model,
                        edge,
                        centerRight(manualSh.getBounds()),
                        centerLeft(gwSh.getBounds())
                );
                relayoutEdgeLabel(model, edge);
            }

            // gw -> все targets
            for (SequenceFlow f : gw.getOutgoing()) {
                FlowNode target = f.getTarget();
                BpmnShape targetSh = findShape(plane, target.getId()).orElse(null);
                if (targetSh != null) {
                    BpmnEdge edge = ensureEdge(model, plane, f.getId());
                    setStraightEdge(
                            model,
                            edge,
                            centerRight(gwSh.getBounds()),
                            centerLeft(targetSh.getBounds())
                    );
                    relayoutEdgeLabel(model, edge);
                }
            }
        }

        return gw;
    }

    /**
     * Настроить ServiceTask как Spyglass connector (type/io/headers/result)
     */
    private void makeSpyglassConnector(
            BpmnModelInstance model,
            Process process,
            ServiceTask svc,
            io.camunda.zeebe.model.bpmn.instance.ExclusiveGateway gwAfter,
            String policyId,
            RewritePolicySpec contextSpec
    ) {

        ExtensionElements ext = Optional.ofNullable(svc.getExtensionElements())
                .orElseGet(() -> {
                    ExtensionElements e = model.newInstance(ExtensionElements.class);
                    svc.setExtensionElements(e);
                    return e;
                });

        ZeebeTaskDefinition taskDef = model.newInstance(ZeebeTaskDefinition.class);
        taskDef.setType(props.getConnector().getType());
        taskDef.setRetries(props.getConnector().getRetries());

        ZeebeIoMapping io = model.newInstance(ZeebeIoMapping.class);

        // inputs
        io.addChildElement(zeebeInput(model, "aiUrl", props.getSpyglassDefaults().getAiUrl()));
        io.addChildElement(zeebeInput(model, "policyId", policyId));

        if (contextSpec.threshold() != null) {
            io.addChildElement(
                    zeebeInput(model, "threshold", String.valueOf(contextSpec.threshold()))
            );
        }

        if (contextSpec.allowedOutcomes() != null && !contextSpec.allowedOutcomes().isEmpty()) {
            String csv = String.join(",", contextSpec.allowedOutcomes());
            io.addChildElement(zeebeInput(model, "allowedOutcomesCsv", csv));
        }

        io.addChildElement(zeebeInput(model, "processId", process.getId()));
        io.addChildElement(zeebeInput(model, "gatewayId", gwAfter.getId()));

        // SAFE MODE: apply patch to root variables ONLY when auto=true
        if (contextSpec.patchKeys() != null) {
            for (String key : contextSpec.patchKeys()) {
                if (key == null || key.isBlank()) {
                    continue;
                }

                String feel =
                        "=if spyglass.auto = true " +
                                "then spyglass.patch." + key +
                                " else " + key;
                io.addChildElement(zeebeOutput(model, feel, key));
            }
        }

        ZeebeTaskHeaders headers = null;
        if (props.getIo().isAddHeaders() || props.getConnector().isUseResultVariableHeader()) {
            headers = model.newInstance(ZeebeTaskHeaders.class);
            if (props.getConnector().isUseResultVariableHeader()) {
                headers.addChildElement(
                        zeebeHeader(model, "resultVariable", props.getConnector().getResultVariable())
                );
            }
            headers.addChildElement(zeebeHeader(model, "X-Feature", "SpyglassV1"));
        }

        ext.addChildElement(taskDef);
        ext.addChildElement(io);
        if (headers != null) {
            ext.addChildElement(headers);
        }

        addZeebeProperty(model, svc, "spyglass", "true");

        io.addChildElement(zeebeOutput(model, "= spyglass.auto", "spyglassAuto"));
        io.addChildElement(zeebeOutput(model, "= spyglass.outcome", "spyglassOutcome"));
        io.addChildElement(zeebeOutput(model, "= spyglass.confidence", "spyglassConfidence"));

        applyTemplateMarker(svc);
    }

    /**
     * FEEL условие на поток
     */
    private void setPassCondition(BpmnModelInstance model, SequenceFlow flow, String feel) {
        ConditionExpression cond = model.newInstance(ConditionExpression.class);
        cond.setTextContent(feel);
        flow.setConditionExpression(cond);
    }

    /**
     * соединить два узла потоком
     */
    private static SequenceFlow connect(BpmnModelInstance model, Process process,
                                        FlowNode src, FlowNode dst, String id) {
        SequenceFlow flow = model.newInstance(SequenceFlow.class);
        flow.setId(id);
        flow.setSource(src);
        flow.setTarget(dst);
        process.getFlowElements().add(flow);
        src.getOutgoing().add(flow);
        dst.getIncoming().add(flow);
        return flow;
    }

    private static String uniqueId(BpmnModelInstance model, String base) {
        String id = base;
        int i = 1;
        while (model.getModelElementById(id) != null) id = base + "_" + (i++);
        return id;
    }

    /* =======================  DI + Layout  ======================= */

    private void updateDi(BpmnModelInstance model,
                          FlowNode prev, ServiceTask svc, io.camunda.zeebe.model.bpmn.instance.ExclusiveGateway gwBefore,
                          UserTask manual, FlowNode gwAfter,
                          String reusedIncomingId, String svcGwId, String passId, String fallbackId) {

        BpmnPlane plane = model.getModelElementsByType(BpmnDiagram.class).stream()
                .findFirst().map(BpmnDiagram::getBpmnPlane).orElse(null);
        if (plane == null) return;

        BpmnShape prevSh = findShape(plane, prev.getId()).orElse(null);
        BpmnShape manualSh = findShape(plane, manual.getId()).orElse(null);
        BpmnShape afterSh = findShape(plane, gwAfter.getId()).orElse(null);

        double gapX = props.getLayout().getGapX();
        double svcW = props.getLayout().getServiceTask().getWidth();
        double svcH = props.getLayout().getServiceTask().getHeight();
        double gwW = props.getLayout().getGateway().getWidth();
        double gwH = props.getLayout().getGateway().getHeight();
        double dropY = props.getLayout().getDropUserTaskY();

        double prevRight = (prevSh != null) ? prevSh.getBounds().getX() + prevSh.getBounds().getWidth() : 200;
        double baseY = (manualSh != null) ? manualSh.getBounds().getY()
                : (prevSh != null ? prevSh.getBounds().getY() : 120);

        // освободить место под [ServiceTask + Gateway]
        double neededWidth = svcW + gapX + gwW;
        double injectionX = prevRight + gapX;
        double delta = neededWidth + gapX;
        shiftElementsRight(plane, injectionX, delta);

        // перечитать shapes после сдвига
        prevSh = findShape(plane, prev.getId()).orElse(prevSh);
        manualSh = findShape(plane, manual.getId()).orElse(manualSh);
        afterSh = findShape(plane, gwAfter.getId()).orElse(afterSh);

        double svcX = prevRight + gapX;
        double svcY = baseY;
        double gwX = svcX + svcW + gapX;
        double gwY = svcY + 15;

        BpmnShape svcSh = ensureShape(model, plane, svc, svcX, svcY, svcW, svcH);
        BpmnShape gwBSh = ensureShape(model, plane, gwBefore, gwX, gwY, gwW, gwH);

        // опустить UserTask
        shiftElementDown(plane, manual, dropY);
        manualSh = findShape(plane, manual.getId()).orElse(manualSh);

        // прямые рёбра
        if (prevSh != null) {
            BpmnEdge edge = ensureEdge(model, plane, reusedIncomingId);
            setStraightEdge(model, edge,
                    centerRight(prevSh.getBounds()), centerLeft(svcSh.getBounds()));
            relayoutEdgeLabel(model, edge);
        }

        {
            BpmnEdge edge = ensureEdge(model, plane, svcGwId);
            setStraightEdge(model, edge,
                    centerRight(svcSh.getBounds()), centerLeft(gwBSh.getBounds()));
            relayoutEdgeLabel(model, edge);
        }

        if (afterSh != null) {
            BpmnEdge edge = ensureEdge(model, plane, passId);
            setStraightEdge(model, edge,
                    centerRight(gwBSh.getBounds()), centerLeft(afterSh.getBounds()));
            relayoutEdgeLabel(model, edge);
        }

        // ломаные вокруг UserTask
        if (manualSh != null) {
            BpmnEdge edge = ensureEdge(model, plane, fallbackId);
            setElbowEdgeVH(model, edge,
                    centerBottom(gwBSh.getBounds()), centerLeft(manualSh.getBounds()), 30);
            relayoutEdgeLabel(model, edge);
        }

        if (manualSh != null && afterSh != null) {
            SequenceFlow manToAfter = manual.getOutgoing().stream()
                    .filter(f -> f.getTarget() == gwAfter).findFirst().orElse(null);
            if (manToAfter != null) {
                BpmnEdge edge = ensureEdge(model, plane, manToAfter.getId());
                setElbowEdgeHV(model, edge,
                        centerRight(manualSh.getBounds()), centerBottom(afterSh.getBounds()), 30);
                relayoutEdgeLabel(model, edge);
            }
        }
    }

    private static Optional<BpmnShape> findShape(BpmnPlane plane, String elementId) {
        return plane.getChildElementsByType(BpmnShape.class).stream()
                .filter(s -> s.getBpmnElement() != null && elementId.equals(s.getBpmnElement().getId()))
                .findFirst();
    }

    private static Optional<BpmnEdge> findEdge(BpmnPlane plane, String flowId) {
        return plane.getChildElementsByType(BpmnEdge.class).stream()
                .filter(e -> e.getBpmnElement() != null && flowId.equals(e.getBpmnElement().getId()))
                .findFirst();
    }

    private static BpmnEdge ensureEdge(BpmnModelInstance model, BpmnPlane plane, String flowId) {
        return findEdge(plane, flowId).orElseGet(() -> {
            BpmnEdge e = model.newInstance(BpmnEdge.class);
            e.setBpmnElement(model.getModelElementById(flowId));
            plane.addChildElement(e);
            return e;
        });
    }

    private static BpmnShape ensureShape(BpmnModelInstance model, BpmnPlane plane,
                                         BaseElement element, double x, double y, double w, double h) {
        BpmnShape shape = findShape(plane, element.getId()).orElse(null);

        if (shape == null) {
            shape = model.newInstance(BpmnShape.class);
            shape.setBpmnElement(element);

            Bounds b = model.newInstance(Bounds.class);
            b.setX(x);
            b.setY(y);
            b.setWidth(w);
            b.setHeight(h);

            shape.setBounds(b);
            plane.addChildElement(shape);
            return shape;
        }

        Bounds b = shape.getBounds();
        if (b == null) {
            b = model.newInstance(Bounds.class);
            shape.setBounds(b);
        }

        b.setX(x);
        b.setY(y);
        b.setWidth(w);
        b.setHeight(h);

        return shape;
    }

    private static void shiftElementsRight(BpmnPlane plane, double thresholdX, double delta) {
        for (BpmnShape shape : plane.getChildElementsByType(BpmnShape.class)) {
            Bounds b = shape.getBounds();
            if (b != null && b.getX() >= thresholdX) {
                shiftShapeWithLabel(shape, delta, 0);
            }
        }

        for (BpmnEdge edge : plane.getChildElementsByType(BpmnEdge.class)) {
            for (Waypoint w : edge.getWaypoints()) {
                if (w.getX() >= thresholdX) {
                    w.setX(w.getX() + delta);
                }
            }

            if (edge.getBpmnLabel() != null && edge.getBpmnLabel().getBounds() != null) {
                Bounds lb = edge.getBpmnLabel().getBounds();
                if (lb.getX() >= thresholdX) {
                    lb.setX(lb.getX() + delta);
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
                    for (Waypoint w : edge.getWaypoints()) {
                        w.setY(w.getY() + deltaY);
                    }
                }
            }
        }
    }

    private static void setStraightEdge(BpmnModelInstance model, BpmnEdge edge, Pt p1, Pt p2) {
        edge.getWaypoints().clear();
        Waypoint w1 = model.newInstance(Waypoint.class);
        w1.setX(p1.x);
        w1.setY(p1.y);
        Waypoint w2 = model.newInstance(Waypoint.class);
        w2.setX(p2.x);
        w2.setY(p2.y);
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
        c.setX(to.x + ((to.x < from.x) ? pad : -pad));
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
        c.setY(to.y + ((to.y < from.y) ? pad : -pad));
        Waypoint d = model.newInstance(Waypoint.class);
        d.setX(to.x);
        d.setY(to.y);
        edge.getWaypoints().add(a);
        edge.getWaypoints().add(b);
        edge.getWaypoints().add(c);
        edge.getWaypoints().add(d);
    }

    private static Pt centerLeft(Bounds b) {
        return new Pt(b.getX(), b.getY() + b.getHeight() / 2);
    }

    private static Pt centerRight(Bounds b) {
        return new Pt(b.getX() + b.getWidth(), b.getY() + b.getHeight() / 2);
    }

    private static Pt centerTop(Bounds b) {
        return new Pt(b.getX() + b.getWidth() / 2, b.getY());
    }

    private static Pt centerBottom(Bounds b) {
        return new Pt(b.getX() + b.getWidth() / 2, b.getY() + b.getHeight());
    }

    private record Pt(double x, double y) {
    }

    /* ---------- Zeebe helper creators ---------- */

    private ZeebeInput zeebeInput(BpmnModelInstance m, String name, String expr) {
        ZeebeInput inp = m.newInstance(ZeebeInput.class);
        inp.setSource(expr);
        inp.setTarget(name);
        return inp;
    }

    private ZeebeOutput zeebeOutput(BpmnModelInstance m, String source, String target) {
        ZeebeOutput out = m.newInstance(ZeebeOutput.class);
        out.setSource(source);
        out.setTarget(target);
        return out;
    }

    private ZeebeHeader zeebeHeader(BpmnModelInstance m, String key, String val) {
        ZeebeHeader h = m.newInstance(ZeebeHeader.class);
        h.setKey(key);
        h.setValue(val);
        return h;
    }

    private void markInjected(BpmnModelInstance model, FlowNode... nodes) {
        for (FlowNode n : nodes) {
            addZeebeProperty(model, n, "spyglass", "true");
        }
    }

    private SequenceFlow reconnectPreservingCondition(
            BpmnModelInstance model,
            Process process,
            ExclusiveGateway gateway,
            SequenceFlow oldFlow,
            FlowNode newTarget
    ) {
        ConditionExpression oldCond = oldFlow.getConditionExpression();
        boolean isDefault = oldFlow.equals(gateway.getDefault());

        // detach old
        oldFlow.getSource().getOutgoing().remove(oldFlow);
        oldFlow.getTarget().getIncoming().remove(oldFlow);
        process.getFlowElements().remove(oldFlow);

        // create new
        SequenceFlow nf = model.newInstance(SequenceFlow.class);
        nf.setId(oldFlow.getId());
        nf.setSource(gateway);
        nf.setTarget(newTarget);

        if (oldCond != null) {
            ConditionExpression ce = model.newInstance(ConditionExpression.class);
            ce.setTextContent(oldCond.getTextContent());
            nf.setConditionExpression(ce);
        }

        process.getFlowElements().add(nf);
        gateway.getOutgoing().add(nf);
        newTarget.getIncoming().add(nf);

        if (isDefault) {
            gateway.setDefault(nf);
        }

        return nf;
    }

    private static void shiftShapeWithLabel(BpmnShape shape, double dx, double dy) {
        if (shape == null || shape.getBounds() == null) {
            return;
        }

        Bounds b = shape.getBounds();
        b.setX(b.getX() + dx);
        b.setY(b.getY() + dy);

        var label = shape.getBpmnLabel();
        if (label != null && label.getBounds() != null) {
            Bounds lb = label.getBounds();
            lb.setX(lb.getX() + dx);
            lb.setY(lb.getY() + dy);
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

        Bounds lb = label.getBounds();
        if (lb == null) {
            lb = model.newInstance(Bounds.class);
            label.setBounds(lb);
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

        double width = lb.getWidth() > 0 ? lb.getWidth() : 90;
        double height = lb.getHeight() > 0 ? lb.getHeight() : 20;

        lb.setX(midX - width / 2.0);
        lb.setY(midY - height - 5);
        lb.setWidth(width);
        lb.setHeight(height);
    }
}

