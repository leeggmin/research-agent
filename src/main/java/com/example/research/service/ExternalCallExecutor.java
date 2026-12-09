package com.example.research.service;

import java.time.Duration;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import com.example.research.config.ResearchProperties;

/** 외부 API 호출에 제한된 재시도를 적용하고 오류를 {@link ExternalApiException}으로 변환한다. */
@Component
public class ExternalCallExecutor {

    private static final Logger log = LoggerFactory.getLogger(ExternalCallExecutor.class);

    private final int maxRetries;
    private final Duration backoff;

    public ExternalCallExecutor(ResearchProperties properties) {
        this.maxRetries = Math.max(0, properties.http().maxRetries());
        this.backoff = properties.http().retryBackoff();
    }

    public <T> T execute(String operation, Supplier<T> call) {
        int attempt = 0;
        while (true) {
            try {
                return call.get();
            }
            catch (ExternalApiException ex) {
                throw ex;
            }
            catch (RuntimeException ex) {
                if (!isRetryable(ex) || attempt >= maxRetries) {
                    throw translate(operation, ex);
                }
                attempt++;
                log.debug("{} 재시도 {}/{}: {}", operation, attempt, maxRetries, ex.getClass().getSimpleName());
                sleep(backoff.multipliedBy(attempt), operation);
            }
        }
    }

    private static boolean isRetryable(RuntimeException ex) {
        return ex instanceof ResourceAccessException
                || ex instanceof HttpServerErrorException
                || ex instanceof HttpClientErrorException.TooManyRequests;
    }

    private static ExternalApiException translate(String operation, RuntimeException ex) {
        if (ex instanceof RestClientResponseException responseEx) {
            return new ExternalApiException(operation + " 실패: HTTP " + responseEx.getStatusCode().value(), ex);
        }
        if (ex instanceof ResourceAccessException) {
            return new ExternalApiException(operation + " 실패: 네트워크 오류 또는 시간 초과", ex);
        }
        return new ExternalApiException(operation + " 실패: " + ex.getClass().getSimpleName(), ex);
    }

    private static void sleep(Duration duration, String operation) {
        try {
            Thread.sleep(duration);
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ExternalApiException(operation + " 중단됨");
        }
    }
}
