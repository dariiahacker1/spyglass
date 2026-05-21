package com.spyglass.connector;

import com.fasterxml.jackson.annotation.JsonProperty;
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
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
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

    @Value("${spyglass.ai.base-url:http://localhost:8085}")
    private String aiBaseUrl;

    @Value("${camunda.client.rest-address:http://localhost:8088}")
    private String camundaRestAddress;

    @Value("${camunda.client.auth.method:basic}")
    private String camundaAuthMethod;

    @Value("${camunda.client.auth.username:demo}")
    private String camundaUsername;

    @Value("${camunda.client.auth.password:demo}")
    private String camundaPassword;

    @Value("${camunda.client.auth.client-id:}")
    private String camundaClientId;

    @Value("${camunda.client.auth.client-secret:}")
    private String camundaClientSecret;

    @Value("${camunda.client.auth.token-url:}")
    private String camundaTokenUrl;

    @Value("${camunda.client.auth.audience:}")
    private String camundaAudience;

    private volatile String cachedCamundaAccessToken;
    private volatile long cachedCamundaAccessTokenExpiresAtMs;

    @Override
    public Object execute(OutboundConnectorContext ctx) throws Exception {
        final long startedAt = System.nanoTime();

        final DecisionInput in = ctx.bindVariables(DecisionInput.class);
        final JobContext job = ctx.getJobContext();

        final WebClient aiHttp = webClientBuilder.build();
        final WebClient camundaHttp = buildCamundaWebClient();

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

        final String aiUrl = normalizeBaseUrl(aiBaseUrl);

        final long contextSpecStartedAt = System.nanoTime();
        final PolicyContextSpecDTO contextSpec = fetchContextSpec(aiHttp, aiUrl, policyId);
        final long contextSpecDurationMs = nanosToMillis(System.nanoTime() - contextSpecStartedAt);

        final List<String> whitelist = contextSpec.variableWhitelist() != null
                ? contextSpec.variableWhitelist()
                : List.of();

        final long variablesStartedAt = System.nanoTime();
        final Map<String, Object> businessVariables =
                fetchVariablesByProcessInstanceKey(camundaHttp, processInstanceKey, whitelist);
        final long variableFetchDurationMs = nanosToMillis(System.nanoTime() - variablesStartedAt);

        log.debug(
                "Spyglass connector resolved policyId={}, processInstanceKey={}, fetchedVariables={}",
                policyId,
                processInstanceKey,
                businessVariables
        );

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
        final DecisionRespDTO resp = aiHttp.post()
                .uri(aiUrl + "/api/v1/decision")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(req)
                .retrieve()
                .onStatus(
                        status -> status.is4xxClientError() || status.is5xxServerError(),
                        r -> r.bodyToMono(String.class).map(body ->
                                new IllegalStateException(
                                        "AI decision API error " + r.statusCode() + ": " + body
                                )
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

    private WebClient buildCamundaWebClient() {
        final WebClient.Builder builder = webClientBuilder.clone();

        if ("basic".equalsIgnoreCase(camundaAuthMethod)) {
            builder.defaultHeaders(headers ->
                    headers.setBasicAuth(camundaUsername, camundaPassword)
            );
            return builder.build();
        }

        if ("oidc".equalsIgnoreCase(camundaAuthMethod)) {
            builder.defaultHeaders(headers -> headers.setBearerAuth(getCamundaAccessToken()));
            return builder.build();
        }

        if ("none".equalsIgnoreCase(camundaAuthMethod)) {
            return builder.build();
        }

        throw new ValidationException("Unsupported Camunda authentication method: " + camundaAuthMethod);
    }

    private String getCamundaAccessToken() {
        long now = System.currentTimeMillis();

        if (cachedCamundaAccessToken != null && now < cachedCamundaAccessTokenExpiresAtMs) {
            return cachedCamundaAccessToken;
        }

        synchronized (this) {
            now = System.currentTimeMillis();

            if (cachedCamundaAccessToken != null && now < cachedCamundaAccessTokenExpiresAtMs) {
                return cachedCamundaAccessToken;
            }

            if (isBlank(camundaClientId) || isBlank(camundaClientSecret) || isBlank(camundaTokenUrl)) {
                throw new ValidationException(
                        "Camunda OIDC authentication requires client-id, client-secret and token-url"
                );
            }

            final MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "client_credentials");
            form.add("client_id", camundaClientId);
            form.add("client_secret", camundaClientSecret);

            if (!isBlank(camundaAudience)) {
                form.add("audience", camundaAudience);
            }

            final TokenResponse response = webClientBuilder.build()
                    .post()
                    .uri(camundaTokenUrl)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .bodyValue(form)
                    .retrieve()
                    .onStatus(
                            status -> status.is4xxClientError() || status.is5xxServerError(),
                            r -> r.bodyToMono(String.class).map(body ->
                                    new IllegalStateException(
                                            "Camunda OIDC token request failed " + r.statusCode() + ": " + body
                                    )
                            )
                    )
                    .bodyToMono(TokenResponse.class)
                    .timeout(HTTP_TIMEOUT)
                    .block();

            if (response == null || isBlank(response.accessToken())) {
                throw new IllegalStateException("Empty Camunda OIDC token response");
            }

            final long expiresInSeconds = response.expiresIn() != null
                    ? response.expiresIn()
                    : 300;

            cachedCamundaAccessToken = response.accessToken();
            cachedCamundaAccessTokenExpiresAtMs =
                    now + Math.max(30, expiresInSeconds - 30) * 1000;

            return cachedCamundaAccessToken;
        }
    }

    private PolicyContextSpecDTO fetchContextSpec(WebClient http, String aiUrl, String policyId) {
        final PolicyContextSpecDTO spec = http.get()
                .uri(aiUrl + "/api/v1/policies/" + policyId + "/context-spec")
                .retrieve()
                .onStatus(
                        status -> status.is4xxClientError() || status.is5xxServerError(),
                        r -> r.bodyToMono(String.class).map(body ->
                                new IllegalStateException(
                                        "Context-spec API error " + r.statusCode() + ": " + body
                                )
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

        final String camundaUrl = normalizeBaseUrl(camundaRestAddress);

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            final Map<String, Object> body = Map.of(
                    "filter", Map.of(
                            "processInstanceKey", String.valueOf(processInstanceKey)
                    ),
                    "page", Map.of(
                            "limit", 200
                    )
            );

            log.debug(
                    "variables/search attempt={}, processInstanceKey={}, whitelist={}",
                    attempt,
                    processInstanceKey,
                    whitelist
            );

            final Map<String, Object> response = http.post()
                    .uri(camundaUrl + "/v2/variables/search")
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

    private void validateInput(DecisionInput in) {
        if (in.threshold() != null && (in.threshold() < 0 || in.threshold() > 1)) {
            throw new ValidationException("threshold must be 0..1");
        }

        if (isBlank(in.policyId())) {
            throw new ValidationException("policyId must not be empty");
        }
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

    private static long nanosToMillis(long nanos) {
        return nanos / 1_000_000;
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

    private static String normalizeBaseUrl(String url) {
        if (isBlank(url)) {
            throw new ValidationException("Base URL must not be empty");
        }

        String normalized = url.trim();

        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }

        return normalized;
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

    private record TokenResponse(
            @JsonProperty("access_token")
            String accessToken,

            @JsonProperty("expires_in")
            Long expiresIn
    ) {
    }
}