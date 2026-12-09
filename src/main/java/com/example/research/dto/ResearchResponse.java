package com.example.research.dto;

import java.time.Instant;
import java.util.List;

import com.example.research.state.ResearchStatus;
import com.example.research.state.Source;
import com.example.research.state.StopReason;
import com.example.research.state.ToolCallRecord;

/**
 * @param sources             도구로 실제 조회에 성공한 출처
 * @param unverifiedCitations 보고서에 인용되었지만 실제로 조회하지 않은 URL
 * @param toolTrace           도구 호출 기록 (관측용)
 */
public record ResearchResponse(
        String runId,
        ResearchStatus status,
        StopReason stopReason,
        String query,
        String reportMarkdown,
        List<Source> sources,
        List<String> unverifiedCitations,
        List<ToolCallRecord> toolTrace,
        RunMetrics metrics,
        String error,
        Instant startedAt) {
}
