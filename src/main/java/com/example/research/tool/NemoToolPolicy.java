package com.example.research.tool;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import com.example.research.config.AgentConfig;

import tools.jackson.databind.JsonNode;

/** Consults the local Python service running the NeMo Guardrails SDK. */
@Component
final class NemoToolPolicy implements ToolPolicy {

    private final RestClient client;
    private final String guardrailsBaseUrl;

    NemoToolPolicy(@Qualifier(AgentConfig.TOOL_POLICY_REST_CLIENT) RestClient client,
            @Value("${research.tool-policy.base-url}") String guardrailsBaseUrl) {
        this.client = client;
        this.guardrailsBaseUrl = guardrailsBaseUrl;
    }

    @Override
    public Decision evaluate(Call call) {
        JsonNode response = client.post()
                .uri(guardrailsBaseUrl + "/tool-check")
                .contentType(MediaType.APPLICATION_JSON)
                .body(call)
                .retrieve()
                .onStatus(status -> !status.is2xxSuccessful(), (request, result) -> {
                    throw new IllegalStateException("NeMo check request failed");
                })
                .body(JsonNode.class);

        if (response == null || !response.path("allow").isBoolean() || !response.path("policyVersion").isString()) {
            throw new IllegalStateException("Invalid NeMo decision");
        }
        Disposition disposition = response.path("allow").booleanValue() ? Disposition.ALLOW : Disposition.DENY;
        return new Decision(disposition, response.path("policyVersion").stringValue());
    }
}
