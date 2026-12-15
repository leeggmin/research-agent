package com.example.research.state;

public record ToolCallRecord(String tool, String input, Outcome outcome, long durationMs, String message) {

    public enum Outcome {
        SUCCESS,
        ERROR,
        BLOCKED,
        /** 호출 한도 또는 시간 예산 초과로 실행하지 않음 */
        REJECTED
    }
}
