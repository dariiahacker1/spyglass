package com.spyglass.connector;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.spyglass.connector.model.DecisionInput;
import com.spyglass.connector.model.DecisionOutput;
import com.spyglass.connector.model.DecisionRequestDTO;
import com.spyglass.connector.model.DecisionRespDTO;
import com.spyglass.connector.model.PolicyContextSpecDTO;
import io.camunda.connector.api.annotation.OutboundConnector;
import io.camunda.connector.api.outbound.JobContext;
import io.camunda.connector.api.outbound.OutboundConnectorContext;
import io.camunda.connector.api.outbound.OutboundConnectorFunction;
import jakarta.validation.ValidationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Component
@RequiredArgsConstructor
@OutboundConnector(
        name = "Spyglass AI Decision",
        type = "spyglass:ai-decision",
        inputVariables = {
                "aiUrl",
                "policyId",
                "processId",
                "gatewayId",
                "allowedOutcomesCsv",
                "threshold"
        }
)
public class SpyglassConnector implements OutboundConnectorFunction {

    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(120);

    private final WebClient.Builder webClientBuilder;
    private final ObjectMapper objectMapper;

    @Value("${camunda.client.rest-address:http://localhost:8088}")
    private String camundaRestAddress;

    @Override
    public Object execute(OutboundConnectorContext ctx) throws Exception {
        final long startedAt = System.nanoTime();

        final DecisionInput in = ctx.bindVariables(DecisionInput.class);
        final JobContext job = ctx.getJobContext();
//    final WebClient http = webClientBuilder.build();
        final WebClient http = webClientBuilder
                .defaultHeaders(headers ->
                        headers.setBasicAuth("demo", "demo"))
                .build();

        validateInput(in);

        final String policyId = in.policyId();
        final String processId = firstNonBlank(in.processId(), job.getBpmnProcessId());
        final String gatewayId = firstNonBlank(in.gatewayId(), job.getElementId());
        final long processInstanceKey = job.getProcessInstanceKey();

        if (isBlank(processId)) {
            throw new ValidationException("processId must not be empty");
        }

        if (isBlank(gatewayId)) {
            throw new ValidationException("gatewayId must not be empty");
        }

        final long contextSpecStartedAt = System.nanoTime();
        final PolicyContextSpecDTO contextSpec = fetchContextSpec(http, in.aiUrl(), policyId);
        final long contextSpecDurationMs = nanosToMillis(System.nanoTime() - contextSpecStartedAt);

        final List<String> whitelist = contextSpec.variableWhitelist() != null
                ? contextSpec.variableWhitelist()
                : List.of();

        final long variablesStartedAt = System.nanoTime();
        final Map<String, Object> businessVariables =
                fetchVariablesByProcessInstanceKey(http, processInstanceKey, whitelist);
        final long variableFetchDurationMs = nanosToMillis(System.nanoTime() - variablesStartedAt);

        log.debug("Spyglass connector resolved policyId={}, processInstanceKey={}, fetchedVariables={}",
                policyId, processInstanceKey, businessVariables);

        final List<String> requestedOutcomes = parseOutcomesCsv(in.allowedOutcomesCsv());
        final List<String> resolvedOutcomes =
                requestedOutcomes != null ? requestedOutcomes : contextSpec.allowedOutcomes();

        final Double resolvedThreshold =
                in.threshold() != null ? in.threshold() : contextSpec.threshold();

        final DecisionRequestDTO req = new DecisionRequestDTO(
                policyId,
                processId,
                gatewayId,
                processInstanceKey,
                resolvedOutcomes,
                resolvedThreshold,
                businessVariables
        );

        final long decisionStartedAt = System.nanoTime();
        final DecisionRespDTO resp = http.post()
                .uri(in.aiUrl() + "/v1/decision")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(req)
                .retrieve()
                .onStatus(
                        status -> status.is4xxClientError() || status.is5xxServerError(),
                        r -> r.bodyToMono(String.class).map(body ->
                                new IllegalStateException("AI decision API error " + r.statusCode() + ": " + body)
                        )
                )
                .bodyToMono(DecisionRespDTO.class)
                .timeout(HTTP_TIMEOUT)
                .block();
        final long decisionCallDurationMs = nanosToMillis(System.nanoTime() - decisionStartedAt);

        if (resp == null) {
            throw new IllegalStateException("Empty decision response from AI service");
        }

        final Map<String, Object> patch = resp.patch() != null ? resp.patch() : Map.of();

        final long totalDurationMs = nanosToMillis(System.nanoTime() - startedAt);

        log.info(
                "Spyglass timing: processInstanceKey={}, policyId={}, outcome={}, auto={}, confidence={}, " +
                        "contextSpecMs={}, variableFetchMs={}, decisionCallMs={}, aiLatencyMs={}, totalMs={}",
                processInstanceKey,
                policyId,
                resp.outcome(),
                resp.auto(),
                resp.confidence(),
                contextSpecDurationMs,
                variableFetchDurationMs,
                decisionCallDurationMs,
                resp.latencyMs(),
                totalDurationMs
        );

        return new DecisionOutput(
                resp.auto(),
                resp.outcome(),
                resp.confidence(),
                resp.reason(),
                resp.evidence(),
                resp.latencyMs(),
                patch
        );
    }

    private static long nanosToMillis(long nanos) {
        return nanos / 1_000_000;
    }

    private void validateInput(DecisionInput in) {
        if (in.threshold() != null && (in.threshold() < 0 || in.threshold() > 1)) {
            throw new ValidationException("threshold must be 0..1");
        }

        if (isBlank(in.aiUrl())) {
            throw new ValidationException("aiUrl must not be empty");
        }

        if (isBlank(in.policyId())) {
            throw new ValidationException("policyId must not be empty");
        }
    }

    private PolicyContextSpecDTO fetchContextSpec(WebClient http, String aiUrl, String policyId) {
        final PolicyContextSpecDTO spec = http.get()
                .uri(aiUrl + "/v1/policies/" + policyId + "/context-spec")
                .retrieve()
                .onStatus(
                        status -> status.is4xxClientError() || status.is5xxServerError(),
                        r -> r.bodyToMono(String.class).map(body ->
                                new IllegalStateException("Context-spec API error " + r.statusCode() + ": " + body)
                        )
                )
                .bodyToMono(PolicyContextSpecDTO.class)
                .timeout(HTTP_TIMEOUT)
                .block();

        if (spec == null) {
            throw new IllegalStateException("Empty context-spec response");
        }

        return spec;
    }

    private Map<String, Object> fetchVariablesByProcessInstanceKey(
            WebClient http,
            long processInstanceKey,
            List<String> whitelist
    ) {
        if (whitelist == null || whitelist.isEmpty()) {
            log.debug("Spyglass connector whitelist is empty");
            return Map.of();
        }

        final Set<String> allowed = Set.copyOf(whitelist);
        final int maxAttempts = 10;
        final long sleepMs = 400;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            final Map<String, Object> body = Map.of(
                    "filter", Map.of(
                            "processInstanceKey", String.valueOf(processInstanceKey)
                    ),
                    "page", Map.of(
                            "limit", 200
                    )
            );

            log.debug("variables/search attempt={}, processInstanceKey={}, whitelist={}",
                    attempt, processInstanceKey, whitelist);

            final Map<String, Object> response = http.post()
                    .uri(camundaRestAddress + "/v2/variables/search")
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(body)
                    .retrieve()
                    .onStatus(
                            status -> status.is4xxClientError() || status.is5xxServerError(),
                            r -> r.bodyToMono(String.class).map(bodyText ->
                                    new IllegalStateException(
                                            "Camunda variables/search error " + r.statusCode() + ": " + bodyText
                                    )
                            )
                    )
                    .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                    .timeout(HTTP_TIMEOUT)
                    .block();

            final List<Map<String, Object>> items = extractItems(response);

            if (items.isEmpty()) {
                if (attempt < maxAttempts) {
                    sleepQuietly(sleepMs);
                    continue;
                }
                return Map.of();
            }

            final Map<String, Object> result = new LinkedHashMap<>();

            for (Map<String, Object> item : items) {
                final Object rawName = item.get("name");
                final Object rawValue = item.get("value");

                if (!(rawName instanceof String name)) {
                    continue;
                }

                if (!allowed.contains(name)) {
                    continue;
                }

                result.put(name, decodeCamundaValue(rawValue));
            }

            return result;
        }

        return Map.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> extractItems(Map<String, Object> response) {
        if (response == null) {
            return List.of();
        }

        final Object items = response.get("items");
        if (!(items instanceof List<?> rawList)) {
            return List.of();
        }

        return rawList.stream()
                .filter(Map.class::isInstance)
                .map(x -> (Map<String, Object>) x)
                .toList();
    }

    private static List<String> parseOutcomesCsv(String csv) {
        if (csv == null) {
            return null;
        }

        final String s = csv.trim();
        if (s.isEmpty()) {
            return null;
        }

        final List<String> list = Arrays.stream(s.split(","))
                .map(String::trim)
                .filter(x -> !x.isEmpty())
                .distinct()
                .toList();

        return list.isEmpty() ? null : list;
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String firstNonBlank(String first, String second) {
        if (!isBlank(first)) {
            return first;
        }
        return second;
    }

    private Object decodeCamundaValue(Object rawValue) {
        if (!(rawValue instanceof String s)) {
            return rawValue;
        }

        try {
            return objectMapper.readValue(s, Object.class);
        } catch (Exception e) {
            return s;
        }
    }

    private void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for variables/search consistency", e);
        }
    }
}