package com.example.research.service;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.example.research.config.AgentConfig;
import com.example.research.config.ResearchProperties;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Tavily Search API 기반 웹 검색 (https://docs.tavily.com). */
@Service
public class TavilyWebSearchService implements WebSearchService {

    public static final Set<String> TIME_RANGES = Set.of("day", "week", "month", "year");

    private final RestClient restClient;
    private final ExternalCallExecutor executor;
    private final ResearchProperties.WebSearch properties;

    public TavilyWebSearchService(@Qualifier(AgentConfig.API_REST_CLIENT) RestClient restClient,
            ExternalCallExecutor executor, ResearchProperties properties) {
        this.restClient = restClient;
        this.executor = executor;
        this.properties = properties.webSearch();
    }

    @Override
    public List<SearchHit> search(String query, int maxResults, String timeRange) {
        if (query == null || query.isBlank()) {
            throw new ExternalApiException("검색어가 비어 있습니다.");
        }
        String range = timeRange == null || timeRange.isBlank() ? null : timeRange.strip().toLowerCase(Locale.ROOT);
        if (range != null && !TIME_RANGES.contains(range)) {
            throw new ExternalApiException("timeRange는 day, week, month, year 중 하나이거나 생략해야 합니다.");
        }
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            throw new ExternalApiException("웹 검색 API 키(TAVILY_API_KEY)가 설정되지 않아 웹 검색을 사용할 수 없습니다.");
        }
        TavilyRequest request = new TavilyRequest(query.strip(), Math.clamp(maxResults, 1, 10), "basic", false, range,
                range != null);
        TavilyResponse response = executor.execute("웹 검색", () -> restClient.post()
                .uri(properties.baseUrl() + "/search")
                .contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + properties.apiKey())
                .body(request)
                .retrieve()
                .body(TavilyResponse.class));
        if (response == null || response.results() == null) {
            return List.of();
        }
        return response.results().stream()
                .filter(r -> r.url() != null)
                .map(r -> new SearchHit(r.title(), r.url(), r.content(), r.publishedDate()))
                .toList();
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record TavilyRequest(
            String query,
            @JsonProperty("max_results") int maxResults,
            @JsonProperty("search_depth") String searchDepth,
            @JsonProperty("include_answer") boolean includeAnswer,
            @JsonProperty("time_range") String timeRange,
            @JsonProperty("include_published_date") boolean includePublishedDate) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TavilyResponse(List<TavilyResult> results) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TavilyResult(String title, String url, String content,
            @JsonProperty("published_date") String publishedDate) {
    }
}
