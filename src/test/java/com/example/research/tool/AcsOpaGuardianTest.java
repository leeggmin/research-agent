package com.example.research.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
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
import com.example.research.bid.NiaBidParser.BidDetail;
import com.example.research.config.ResearchProperties;
import com.example.research.state.ResearchRunState;
import com.example.research.tool.AcsPolicy.Agent;
import com.example.research.tool.AcsPolicy.Event;
import com.example.research.tool.AcsPolicy.Decision;
import com.example.research.tool.AcsPolicy.Disposition;
import com.example.research.tool.AcsPolicy.Hook;

class AcsOpaGuardianTest {

    private static final String BASE_URL = "http://policy.local";
    private static final String ENDPOINT = BASE_URL + "/v1/data/research_agent/tool_authz/decision";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final AcsOpaGuardian policy = new AcsOpaGuardian(builder.build(), BASE_URL);
    private final Event call = new Event(Hook.TOOL_CALL_REQUEST, "unit-run", Agent.BID, "102", "readBidDocument", "call-1",
            Map.of("bcIdx", "102", "docId", "body", "offset", 0));

    @Test
    void sendsStructuredArgumentsAndMapsExplicitAllow() {
        server.expect(requestTo(ENDPOINT))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.input.hook").value("toolCallRequest"))
                .andExpect(jsonPath("$.input.toolCallId").value("call-1"))
                .andExpect(jsonPath("$.input.runId").value("unit-run"))
                .andExpect(jsonPath("$.input.agent").value("BID"))
                .andExpect(jsonPath("$.input.noticeId").value("102"))
                .andExpect(jsonPath("$.input.tool").value("readBidDocument"))
                .andExpect(jsonPath("$.input.payload.bcIdx").value("102"))
                .andExpect(jsonPath("$.input.payload.offset").value(0))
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
        var tools = new BidTools(state, documents, clock, new ToolExecutor(new AcsGuard(policy)), "102");
        server.expect(requestTo(ENDPOINT))
                .andExpect(jsonPath("$.input.noticeId").value("102"))
                .andExpect(jsonPath("$.input.payload.bcIdx").value("103"))
                .andRespond(withSuccess("{\"result\":{\"allow\":false,\"policyVersion\":\"1\"}}", MediaType.APPLICATION_JSON));

        assertThat(tools.getBidNotice("103").status()).isEqualTo(ToolResult.BLOCKED);
        verifyNoInteractions(documents);
        server.verify();
    }

    @Test
    void sendsToolResultAndEvidenceToOpaBeforePublishing() {
        Clock clock = Clock.systemUTC();
        var state = new ResearchRunState("unit-run", "notice",
                new ResearchProperties.Agent(2, 2, Duration.ofSeconds(30), Duration.ZERO, 1, 1), clock);
        BidDocumentService documents = mock(BidDocumentService.class);
        String url = "https://www.nia.or.kr/notice";
        when(documents.detail("102")).thenReturn(new BidDetail("102", "공고 제목", LocalDate.of(2026, 12, 10),
                "게시 부서", url, "공고 본문", List.of()));
        var tools = new BidTools(state, documents, clock, new ToolExecutor(new AcsGuard(policy)), "102");
        server.expect(requestTo(ENDPOINT))
                .andExpect(jsonPath("$.input.hook").value("toolCallRequest"))
                .andRespond(withSuccess("{\"result\":{\"allow\":true,\"policyVersion\":\"2\"}}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(ENDPOINT))
                .andExpect(jsonPath("$.input.hook").value("toolCallResult"))
                .andExpect(jsonPath("$.input.payload.result.data.bodyPreview").value("공고 본문"))
                .andExpect(jsonPath("$.input.payload.sources[0].url").value(url))
                .andExpect(jsonPath("$.input.payload.sources[0].retrievedAt").exists())
                .andExpect(jsonPath("$.input.payload.observations[0].excerpt").value("공고 본문"))
                .andRespond(withSuccess("{\"result\":{\"allow\":false,\"policyVersion\":\"2\"}}", MediaType.APPLICATION_JSON));

        assertThat(tools.getBidNotice("102").status()).isEqualTo(ToolResult.BLOCKED);
        assertThat(state.sources()).isEmpty();
        assertThat(state.observations()).isEmpty();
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
