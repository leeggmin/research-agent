package com.example.research.dto;

public record RunMetrics(
        long durationMs,
        int modelCalls,
        int toolCalls,
        int rejectedToolCalls,
        long promptTokens,
        long completionTokens,
        long totalTokens) {
}
