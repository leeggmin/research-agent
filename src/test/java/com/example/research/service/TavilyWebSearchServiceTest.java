package com.example.research.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.example.research.config.ResearchProperties;
import com.example.research.service.WebSearchService.SearchHit;

class TavilyWebSearchServiceTest {

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final ResearchProperties properties = new ResearchProperties(
            new ResearchProperties.Agent(12, 20, Duration.ofSeconds(30), Duration.ZERO, 4, 10),
            new ResearchProperties.History(true, 12_000, 600),
            new ResearchProperties.WebSearch("https://tavily.test", "key", 5),
            new ResearchProperties.GitHub("http://unused", null, 5, 1000),
            new ResearchProperties.Http(Duration.ofSeconds(1), Duration.ofSeconds(1), 0, Duration.ZERO, 1000, 1000, 1, "test"));
    private final TavilyWebSearchService service = new TavilyWebSearchService(builder.build(),
            new ExternalCallExecutor(properties), properties);

    @Test
    void sendsTimeRangeAndReturnsPublishedDate() {
        server.expect(requestTo("https://tavily.test/search"))
                .andExpect(jsonPath("$.time_range").value("day"))
                .andExpect(jsonPath("$.include_published_date").value(true))
                .andRespond(withSuccess("""
                        {"results":[{"title":"Release","url":"https://example.com/r","content":"요약",
                          "published_date":"Wed, 09 Dec 2026 10:00:00 GMT"}]}
                        """, MediaType.APPLICATION_JSON));

        List<SearchHit> hits = service.search("Spring AI release", 5, "Day");

        assertThat(hits).containsExactly(
                new SearchHit("Release", "https://example.com/r", "요약", "Wed, 09 Dec 2026 10:00:00 GMT"));
        server.verify();
    }

    @Test
    void omitsTimeRangeWhenNotRequested() {
        server.expect(requestTo("https://tavily.test/search"))
                .andExpect(jsonPath("$.time_range").doesNotExist())
                .andExpect(jsonPath("$.include_published_date").value(false))
                .andRespond(withSuccess("{\"results\":[]}", MediaType.APPLICATION_JSON));

        assertThat(service.search("Spring AI", 5, null)).isEmpty();
        server.verify();
    }

    @Test
    void rejectsUnsupportedTimeRangeWithoutCallingApi() {
        assertThatThrownBy(() -> service.search("Spring AI", 5, "24h")).isInstanceOf(ExternalApiException.class)
                .hasMessageContaining("timeRange");
        server.verify();
    }
}
