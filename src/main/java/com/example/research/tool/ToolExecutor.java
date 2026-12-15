package com.example.research.tool;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.example.research.service.ExternalApiException;
import com.example.research.state.Observation;
import com.example.research.state.ResearchRunState;
import com.example.research.state.ResearchRunState.ToolBudgetDecision;
import com.example.research.state.Source;
import com.example.research.state.ToolCallRecord;
import com.example.research.state.ToolCallRecord.Outcome;
import com.example.research.tool.AcsPolicy.Agent;
import com.example.research.tool.AcsPolicy.Event;
import com.example.research.tool.AcsPolicy.Hook;

/** 모든 에이전트 도구에 공통으로 적용하는 실행 예산 확인, ACS 정책 집행, 호출 기록. */
@Component
public final class ToolExecutor {

    private static final Logger log = LoggerFactory.getLogger(ToolExecutor.class);

    private final AcsGuard guard;

    public ToolExecutor(AcsGuard guard) {
        this.guard = guard;
    }

    /** Evidence stays local to the tool call until its result is allowed. */
    public record Output<T>(T data, List<Source> sources, List<Observation> observations) {
    }

    private record ResultPayload(ToolResult<?> result, List<Source> sources, List<Observation> observations) {
    }

    public <T> ToolResult<T> execute(ResearchRunState state, Agent agent, String noticeId, String tool,
            Object arguments, String input, Supplier<Output<T>> action, Function<T, String> summary) {
        String safeInput = abbreviate(input, 200);
        ToolBudgetDecision decision = state.tryAcquireToolCall();
        if (decision != ToolBudgetDecision.GRANTED) {
            return rejectBudget(state, tool, safeInput, decision);
        }

        long start = System.nanoTime();
        String callId = UUID.randomUUID().toString();
        if (!guard.allows(new Event(Hook.TOOL_CALL_REQUEST, state.runId(), agent, noticeId, tool, callId, arguments))) {
            return block(state, tool, start, "보안 정책에 따라 도구 호출이 차단되었습니다.");
        }
        decision = state.checkToolExecutionWindow();
        if (decision != ToolBudgetDecision.GRANTED) {
            return rejectBudget(state, tool, safeInput, decision);
        }

        Output<T> output;
        String resultSummary;
        ToolResult<T> result;
        Outcome outcome;
        try {
            output = action.get();
            resultSummary = summary.apply(output.data());
            int remaining = Math.max(0, state.maxToolCalls() - state.toolCalls());
            result = ToolResult.ok(output.data(), "남은 도구 호출 가능 횟수: " + remaining + "회");
            outcome = Outcome.SUCCESS;
        }
        catch (RuntimeException ex) {
            resultSummary = ex instanceof ExternalApiException ? ex.getMessage()
                    : "도구 실행 중 예기치 못한 오류가 발생했습니다 (" + ex.getClass().getSimpleName() + ")";
            log.warn("[{}] 도구 실패 {} ({})", state.runId(), tool, ex.getClass().getSimpleName());
            result = ToolResult.error(resultSummary + " 다른 검색어나 다른 출처를 시도하거나, 확인하지 못한 항목으로 기록하세요.");
            output = new Output<>(null, List.of(), List.of());
            outcome = Outcome.ERROR;
        }

        ResultPayload payload = new ResultPayload(result, output.sources(), output.observations());
        if (!guard.allows(new Event(Hook.TOOL_CALL_RESULT, state.runId(), agent, noticeId, tool, callId, payload))) {
            return block(state, tool, start, "보안 정책에 따라 도구 결과가 차단되었습니다.");
        }

        output.sources().forEach(state::addSource);
        output.observations().forEach(state::addObservation);
        long elapsed = elapsedMillis(start);
        state.recordToolCall(new ToolCallRecord(tool, safeInput, outcome, elapsed, resultSummary));
        log.info("[{}] 도구 처리 {} outcome={} {}ms", state.runId(), tool, outcome, elapsed);
        return result;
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
