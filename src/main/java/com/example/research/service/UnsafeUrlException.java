package com.example.research.service;

/** SSRF 방지 정책에 의해 차단된 URL. */
public class UnsafeUrlException extends ExternalApiException {

    public UnsafeUrlException(String message) {
        super(message);
    }
}
