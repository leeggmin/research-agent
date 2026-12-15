package com.example.research.state;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.ai.chat.metadata.Usage;

import com.example.research.config.ResearchProperties;

/**
 * 한 번의 조사 실행 상태. 도구와 Advisor가 공유하므로 스레드 안전하게 관리한다.
 */
public final class ResearchRunState {

    public enum ToolBudgetDecision {
        GRANTED,
        CALL_LIMIT_REACHED,
        TIME_BUDGET_EXHAUSTED,
        CANCELLED
    }

    private final String runId;
    private final String query;
    private final Clock clock;
    private final Instant startedAt;
    private final Instant toolDeadline;
    private final Instant hardDeadline;
    private final int maxToolCalls;
    private final int maxModelCalls;

    private final AtomicInteger toolCalls = new AtomicInteger();
    private final AtomicInteger rejectedToolCalls = new AtomicInteger();
    private final AtomicInteger modelCalls = new AtomicInteger();
    private final AtomicLong promptTokens = new AtomicLong();
    private final AtomicLong completionTokens = new AtomicLong();
    private final Map<String, Source> sources = new LinkedHashMap<>();
    private final List<ToolCallRecord> toolTrace = new CopyOnWriteArrayList<>();
    private final List<Observation> observations = new CopyOnWriteArrayList<>();
    private volatile boolean cancelled;

    public ResearchRunState(String runId, String query, ResearchProperties.Agent budget, Clock clock) {
        this.runId = runId;
        this.query = query;
        this.clock = clock;
        this.startedAt = clock.instant();
        this.hardDeadline = startedAt.plus(budget.timeout());
        Duration toolWindow = budget.timeout().minus(budget.finalAnswerReserve());
        this.toolDeadline = startedAt.plus(toolWindow.isNegative() ? Duration.ZERO : toolWindow);
        this.maxToolCalls = budget.maxToolCalls();
        this.maxModelCalls = budget.maxModelCalls();
    }

    public ToolBudgetDecision tryAcquireToolCall() {
        ToolBudgetDecision window = checkToolExecutionWindow();
        if (window != ToolBudgetDecision.GRANTED) {
            return window;
        }
        while (true) {
            int current = toolCalls.get();
            if (current >= maxToolCalls) {
                return reject(ToolBudgetDecision.CALL_LIMIT_REACHED);
            }
            if (toolCalls.compareAndSet(current, current + 1)) {
                return ToolBudgetDecision.GRANTED;
            }
        }
    }

    /** 원격 정책 평가 후 실행 시간이 남아 있는지 기존 호출 한도를 다시 차감하지 않고 확인한다. */
    public ToolBudgetDecision checkToolExecutionWindow() {
        if (cancelled || Thread.currentThread().isInterrupted()) {
            return reject(ToolBudgetDecision.CANCELLED);
        }
        if (!clock.instant().isBefore(toolDeadline)) {
            return reject(ToolBudgetDecision.TIME_BUDGET_EXHAUSTED);
        }
        return ToolBudgetDecision.GRANTED;
    }

    private ToolBudgetDecision reject(ToolBudgetDecision decision) {
        rejectedToolCalls.incrementAndGet();
        return decision;
    }

    /** 모델 호출 직전 검사. 한도를 넘었으면 예외로 루프를 중단한다. */
    public void beforeModelCall() {
        if (cancelled || !clock.instant().isBefore(hardDeadline)) {
            throw new AgentLimitExceededException(StopReason.TIMEOUT, "전체 실행 시간 제한에 도달했습니다.");
        }
        if (modelCalls.get() >= maxModelCalls) {
            throw new AgentLimitExceededException(StopReason.MODEL_CALL_LIMIT,
                    "모델 호출 한도(" + maxModelCalls + "회)에 도달했습니다.");
        }
    }

    public void recordModelCall(Usage usage) {
        modelCalls.incrementAndGet();
        if (usage != null) {
            if (usage.getPromptTokens() != null) {
                promptTokens.addAndGet(usage.getPromptTokens());
            }
            if (usage.getCompletionTokens() != null) {
                completionTokens.addAndGet(usage.getCompletionTokens());
            }
        }
    }

    public void recordToolCall(ToolCallRecord record) {
        toolTrace.add(record);
    }

    public void addSource(Source source) {
        synchronized (sources) {
            sources.putIfAbsent(source.url(), source);
        }
    }

    public void addObservation(Observation observation) {
        observations.add(observation);
    }

    public void cancel() {
        this.cancelled = true;
    }

    public boolean isToolBudgetExhausted() {
        return rejectedToolCalls.get() > 0;
    }

    public Duration remainingTime() {
        Duration remaining = Duration.between(clock.instant(), hardDeadline);
        return remaining.isNegative() ? Duration.ZERO : remaining;
    }

    public long elapsedMillis() {
        return Duration.between(startedAt, clock.instant()).toMillis();
    }

    public String runId() {
        return runId;
    }

    public String query() {
        return query;
    }

    public Instant startedAt() {
        return startedAt;
    }

    public int maxToolCalls() {
        return maxToolCalls;
    }

    public int toolCalls() {
        return toolCalls.get();
    }

    public int rejectedToolCalls() {
        return rejectedToolCalls.get();
    }

    public int modelCalls() {
        return modelCalls.get();
    }

    public long promptTokens() {
        return promptTokens.get();
    }

    public long completionTokens() {
        return completionTokens.get();
    }

    public List<Source> sources() {
        synchronized (sources) {
            return List.copyOf(new ArrayList<>(sources.values()));
        }
    }

    public List<ToolCallRecord> toolTrace() {
        return List.copyOf(toolTrace);
    }

    public List<Observation> observations() {
        return List.copyOf(observations);
    }
}
