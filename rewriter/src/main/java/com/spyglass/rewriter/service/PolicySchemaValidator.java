package com.spyglass.rewriter.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.*;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class PolicySchemaValidator {

    private final ObjectMapper objectMapper;
    private final JsonSchema schema;

    public PolicySchemaValidator(ObjectMapper objectMapper, ResourceLoader resourceLoader) {
        this.objectMapper = objectMapper;
        this.schema = loadSchema(resourceLoader);
    }

    public JsonNode validate(JsonNode node) {
        try {
            Set<ValidationMessage> errors = schema.validate(node);

            if (!errors.isEmpty()) {
                String message = errors.stream()
                        .limit(20)
                        .map(ValidationMessage::getMessage)
                        .collect(Collectors.joining("; "));
                throw new IllegalArgumentException("Policy schema validation failed: " + message);
            }

            return node;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid policy JSON: " + e.getMessage(), e);
        }
    }

    public JsonNode validateAndReadTree(String policyJson) {
        try {
            JsonNode node = objectMapper.readTree(policyJson);
            Set<ValidationMessage> errors = schema.validate(node);

            if (!errors.isEmpty()) {
                String message = errors.stream()
                        .limit(20)
                        .map(ValidationMessage::getMessage)
                        .collect(Collectors.joining("; "));
                throw new IllegalArgumentException("Policy schema validation failed: " + message);
            }

            return node;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid policy JSON: " + e.getMessage(), e);
        }
    }

    private JsonSchema loadSchema(ResourceLoader resourceLoader) {
        try {
            Resource resource = resourceLoader.getResource("classpath:policy.schema.json");
            try (InputStream is = resource.getInputStream()) {
                JsonNode schemaNode = objectMapper.readTree(is);
                JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
                return factory.getSchema(schemaNode);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Failed to load policy.schema.json", e);
        }
    }
}