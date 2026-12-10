package com.example.research.config;

import java.net.http.HttpClient;
import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.example.research.bid.NiaBidProperties;
import com.example.research.trend.TrendProperties;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ ResearchProperties.class, TrendProperties.class, NiaBidProperties.class })
public class AgentConfig {

    public static final String API_REST_CLIENT = "apiRestClient";
    public static final String WEB_PAGE_REST_CLIENT = "webPageRestClient";

    @Bean
    ChatClient researchChatClient(ChatClient.Builder builder) {
        return builder.build();
    }

    @Bean(destroyMethod = "close")
    ExecutorService researchAgentExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** 검색 API, GitHub API 등 신뢰된 고정 호스트용 클라이언트. */
    @Bean
    @Qualifier(API_REST_CLIENT)
    RestClient apiRestClient(RestClient.Builder builder, ResearchProperties properties) {
        return builder.clone()
                .requestFactory(requestFactory(properties.http(), HttpClient.Redirect.NORMAL))
                .defaultHeader("User-Agent", properties.http().userAgent())
                .build();
    }

    /** 임의 웹 문서 조회용 클라이언트. SSRF 검증을 위해 리디렉션은 애플리케이션에서 직접 처리한다. */
    @Bean
    @Qualifier(WEB_PAGE_REST_CLIENT)
    RestClient webPageRestClient(RestClient.Builder builder, ResearchProperties properties) {
        return builder.clone()
                .requestFactory(requestFactory(properties.http(), HttpClient.Redirect.NEVER))
                .defaultHeader("User-Agent", properties.http().userAgent())
                .build();
    }

    private static JdkClientHttpRequestFactory requestFactory(ResearchProperties.Http http, HttpClient.Redirect redirect) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(http.connectTimeout())
                .followRedirects(redirect)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(http.readTimeout());
        return factory;
    }
}
