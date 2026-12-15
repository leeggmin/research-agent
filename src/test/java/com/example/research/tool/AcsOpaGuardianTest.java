package com.example.research.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.example.research.bid.BidDocumentService;
import com.example.research.bid.BidTools;
import com.example.research.config.ResearchProperties;
import com.example.research.state.ResearchRunState;
import com.example.research.tool.ToolPolicy.Agent;
import com.example.research.tool.ToolPolicy.Call;
import com.example.research.tool.ToolPolicy.Decision;
import com.example.research.tool.ToolPolicy.Disposition;

class AcsOpaGuardianTest {

    private static final String BASE_URL = "http://policy.local";
    private static final String ENDPOINT = BASE_URL + "/v1/data/research_agent/tool_authz/decision";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final AcsOpaGuardian policy = new AcsOpaGuardian(builder.build(), BASE_URL);
    private final Call call = new Call("unit-run", Agent.BID, "102", "readBidDocument",
            Map.of("bcIdx", "102", "docId", "body", "offset", 0));

    @Test
    void sendsStructuredArgumentsAndMapsExplicitAllow() {
        server.expect(requestTo(ENDPOINT))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.input.runId").value("unit-run"))
                .andExpect(jsonPath("$.input.agent").value("BID"))
                .andExpect(jsonPath("$.input.noticeId").value("102"))
                .andExpect(jsonPath("$.input.tool").value("readBidDocument"))
                .andExpect(jsonPath("$.input.arguments.bcIdx").value("102"))
                .andExpect(jsonPath("$.input.arguments.offset").value(0))
                .andRespond(withSuccess("{\"result\":{\"allow\":true,\"policyVersion\":\"1\"}}", MediaType.APPLICATION_JSON));

        assertThat(policy.evaluate(call)).isEqualTo(new Decision(Disposition.ALLOW, "1"));
        server.verify();
    }

    @Test
    void mapsDenialAndPreventsBidToolFromReadingAnotherNotice() {
        Clock clock = Clock.systemUTC();
        var state = new ResearchRunState("unit-run", "notice",
                new ResearchProperties.Agent(2, 2, Duration.ofSeconds(30), Duration.ZERO, 1, 1), clock);
        BidDocumentService documents = mock(BidDocumentService.class);
        var tools = new BidTools(state, documents, clock, new ToolExecutor(policy), "102");
        server.expect(requestTo(ENDPOINT))
                .andExpect(jsonPath("$.input.noticeId").value("102"))
                .andExpect(jsonPath("$.input.arguments.bcIdx").value("103"))
                .andRespond(withSuccess("{\"result\":{\"allow\":false,\"policyVersion\":\"1\"}}", MediaType.APPLICATION_JSON));

        assertThat(tools.getBidNotice("103").status()).isEqualTo(ToolResult.BLOCKED);
        verifyNoInteractions(documents);
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"result\":{\"allow\":\"true\",\"policyVersion\":\"1\"}}", "{\"result\":{\"allow\":true}}"})
    void neverTreatsMalformedResponsesAsAnAllow(String response) {
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess(response, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> policy.evaluate(call)).isInstanceOf(IllegalStateException.class);
        server.verify();
    }

    @Test
    void failsOnServiceUnavailable() {
        server.expect(requestTo(ENDPOINT)).andRespond(withServiceUnavailable());

        assertThatThrownBy(() -> policy.evaluate(call)).isInstanceOf(IllegalStateException.class);
        server.verify();
    }
}
