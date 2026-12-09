package com.example.research.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "research")
public record ResearchProperties(
        @DefaultValue Agent agent,
        @DefaultValue WebSearch webSearch,
        @DefaultValue GitHub github,
        @DefaultValue Http http) {

    /**
     * 에이전트 실행 예산.
     *
     * @param finalAnswerReserve 전체 제한 시간 중 최종 보고서 작성을 위해 남겨 두는 시간. 이 시점 이후에는 도구 호출을 거절한다.
     */
    public record Agent(
            @DefaultValue("12") int maxToolCalls,
            @DefaultValue("20") int maxModelCalls,
            @DefaultValue("120s") Duration timeout,
            @DefaultValue("30s") Duration finalAnswerReserve,
            @DefaultValue("4") int maxConcurrentRuns,
            @DefaultValue("100") int maxStoredRuns) {
    }

    public record WebSearch(
            @DefaultValue("https://api.tavily.com") String baseUrl,
            String apiKey,
            @DefaultValue("5") int maxResults) {
    }

    public record GitHub(
            @DefaultValue("https://api.github.com") String baseUrl,
            String token,
            @DefaultValue("5") int maxResults,
            @DefaultValue("12000") int maxFileChars) {
    }

    public record Http(
            @DefaultValue("5s") Duration connectTimeout,
            @DefaultValue("15s") Duration readTimeout,
            @DefaultValue("1") int maxRetries,
            @DefaultValue("500ms") Duration retryBackoff,
            @DefaultValue("8000") int maxPageChars,
            @DefaultValue("2097152") int maxResponseBytes,
            @DefaultValue("5") int maxRedirects,
            @DefaultValue("SpringAIResearchAgent/0.1") String userAgent) {
    }
}
