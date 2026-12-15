package com.example.research.tool;

import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.example.research.config.AgentConfig;

import tools.jackson.databind.JsonNode;

/** In-process Guardian for the ACS-style pre-tool hook. OPA supplies the deterministic decision. */
@Component
final class AcsOpaGuardian implements ToolPolicy {

    private static final String DECISION_PATH = "/v1/data/research_agent/tool_authz/decision";

    private final RestClient client;
    private final String opaBaseUrl;

    AcsOpaGuardian(@Qualifier(AgentConfig.TOOL_POLICY_REST_CLIENT) RestClient client,
            @Value("${research.tool-policy.base-url}") String opaBaseUrl) {
        this.client = client;
        this.opaBaseUrl = opaBaseUrl;
    }

    @Override
    public Decision evaluate(Call call) {
        JsonNode response = client.post()
                .uri(opaBaseUrl + DECISION_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("input", call))
                .retrieve()
                .onStatus(status -> !status.is2xxSuccessful(), (request, result) -> {
                    throw new IllegalStateException("OPA decision request failed");
                })
                .body(JsonNode.class);

        JsonNode result = response == null ? null : response.get("result");
        if (result == null || !result.path("allow").isBoolean() || !result.path("policyVersion").isString()) {
            throw new IllegalStateException("Invalid OPA decision");
        }
        Disposition disposition = result.path("allow").booleanValue() ? Disposition.ALLOW : Disposition.DENY;
        return new Decision(disposition, result.path("policyVersion").stringValue());
    }
}
