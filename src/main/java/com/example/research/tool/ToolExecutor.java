package com.example.research.tool;

import java.util.function.Function;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.example.research.service.ExternalApiException;
import com.example.research.state.ResearchRunState;
import com.example.research.state.ResearchRunState.ToolBudgetDecision;
import com.example.research.state.ToolCallRecord;
import com.example.research.state.ToolCallRecord.Outcome;
import com.example.research.tool.ToolPolicy.Agent;
import com.example.research.tool.ToolPolicy.Call;
import com.example.research.tool.ToolPolicy.Decision;
import com.example.research.tool.ToolPolicy.Disposition;

/** 모든 에이전트 도구에 공통으로 적용하는 실행 예산 확인, 호출 기록, 오류 변환. */
@Component
public final class ToolExecutor {

    private static final Logger log = LoggerFactory.getLogger(ToolExecutor.class);

    private final ToolPolicy policy;

    public ToolExecutor(ToolPolicy policy) {
        this.policy = policy;
    }

    public <T> ToolResult<T> execute(ResearchRunState state, Agent agent, String noticeId, String tool,
            Object arguments, String input, Supplier<T> action, Function<T, String> summary) {
        String safeInput = abbreviate(input, 200);
        ToolBudgetDecision decision = state.tryAcquireToolCall();
        if (decision != ToolBudgetDecision.GRANTED) {
            return rejectBudget(state, tool, safeInput, decision);
        }

        long start = System.nanoTime();
        Decision verdict;
        try {
            verdict = policy.evaluate(new Call(state.runId(), agent, noticeId, tool, arguments));
            if (verdict == null) {
                throw new IllegalStateException("Missing policy decision");
            }
        }
        catch (RuntimeException ex) {
            log.warn("[{}] 도구 정책 평가 실패 {} ({})", state.runId(), tool, ex.getClass().getSimpleName());
            return block(state, tool, start, "정책 판단을 확인할 수 없어 도구 호출이 차단되었습니다.");
        }
        log.info("[{}] 도구 정책 판단 {} agent={} decision={} version={}", state.runId(), tool, agent,
                verdict.disposition(), verdict.policyVersion());
        if (verdict.disposition() != Disposition.ALLOW) {
            return block(state, tool, start, "보안 정책에 따라 도구 호출이 차단되었습니다.");
        }
        decision = state.checkToolExecutionWindow();
        if (decision != ToolBudgetDecision.GRANTED) {
            return rejectBudget(state, tool, safeInput, decision);
        }

        start = System.nanoTime();
        try {
            T data = action.get();
            long elapsed = elapsedMillis(start);
            String resultSummary = summary.apply(data);
            state.recordToolCall(new ToolCallRecord(tool, safeInput, Outcome.SUCCESS, elapsed, resultSummary));
            log.info("[{}] 도구 성공 {} {}ms", state.runId(), tool, elapsed);
            int remaining = Math.max(0, state.maxToolCalls() - state.toolCalls());
            return ToolResult.ok(data, "남은 도구 호출 가능 횟수: " + remaining + "회");
        }
        catch (RuntimeException ex) {
            long elapsed = elapsedMillis(start);
            String message = ex instanceof ExternalApiException ? ex.getMessage()
                    : "도구 실행 중 예기치 못한 오류가 발생했습니다 (" + ex.getClass().getSimpleName() + ")";
            state.recordToolCall(new ToolCallRecord(tool, safeInput, Outcome.ERROR, elapsed, message));
            if (ex instanceof ExternalApiException) {
                log.warn("[{}] 도구 실패 {} {}ms", state.runId(), tool, elapsed);
            }
            else {
                log.error("[{}] 도구 오류 {} {}ms ({})", state.runId(), tool, elapsed, ex.getClass().getSimpleName());
            }
            return ToolResult.error(message + " 다른 검색어나 다른 출처를 시도하거나, 확인하지 못한 항목으로 기록하세요.");
        }
    }

    private static <T> ToolResult<T> rejectBudget(ResearchRunState state, String tool, String input,
            ToolBudgetDecision decision) {
        String message = rejectionMessage(state, decision);
        state.recordToolCall(new ToolCallRecord(tool, input, Outcome.REJECTED, 0, message));
        log.info("[{}] 도구 거절 {} ({})", state.runId(), tool, decision);
        return ToolResult.budgetExhausted(message);
    }

    private static <T> ToolResult<T> block(ResearchRunState state, String tool, long start, String message) {
        state.recordToolCall(new ToolCallRecord(tool, "", Outcome.BLOCKED, elapsedMillis(start), message));
        return ToolResult.blocked(message);
    }

    public static String excerpt(String text, int max) {
        if (text == null) {
            return null;
        }
        return abbreviate(text.replaceAll("\\s+", " ").strip(), max);
    }

    private static String rejectionMessage(ResearchRunState state, ToolBudgetDecision decision) {
        String instruction = " 더 이상 도구를 호출하지 말고 지금까지 확보한 정보로 최종 보고서를 작성하세요. "
                + "확인하지 못한 항목은 '미확인'으로 명시하세요.";
        return switch (decision) {
            case CALL_LIMIT_REACHED -> "도구 호출 한도(" + state.maxToolCalls() + "회)에 도달했습니다." + instruction;
            case TIME_BUDGET_EXHAUSTED -> "조사에 할당된 시간을 모두 사용했습니다." + instruction;
            case CANCELLED -> "실행이 중단되었습니다.";
            case GRANTED -> throw new IllegalStateException();
        };
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private static String abbreviate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
