package com.example.research.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "research")
public record ResearchProperties(
        @DefaultValue Agent agent,
        @DefaultValue History history,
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

    /**
     * 모델에 다시 보내는 이전 도구 결과의 양. 에이전트는 모델을 부를 때마다 앞선 대화를 다시 보내므로, 오래된 도구 결과를 짧게 줄여 호출당
     * 입력 토큰을 제한한다. 애플리케이션이 보관하는 원래 대화는 바뀌지 않는다.
     *
     * @param enabled              사용 여부
     * @param maxToolResponseChars 원문 그대로 보낼 도구 결과의 합계 글자 수. 최신 결과부터 채우고, 넘치는 결과부터는 모두 줄인다. 가장
     *                             최근 도구 결과는 이 값을 넘어도 원문 그대로 보낸다.
     * @param compactedChars       줄인 도구 결과에 남길 앞부분 글자 수
     */
    public record History(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("12000") int maxToolResponseChars,
            @DefaultValue("600") int compactedChars) {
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
