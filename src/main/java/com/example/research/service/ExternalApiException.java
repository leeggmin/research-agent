package com.example.research.service;

/** 외부 API 호출 실패. 메시지는 모델과 사용자에게 그대로 전달되므로 민감 정보를 포함하지 않는다. */
public class ExternalApiException extends RuntimeException {

    public ExternalApiException(String message) {
        super(message);
    }

    public ExternalApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
