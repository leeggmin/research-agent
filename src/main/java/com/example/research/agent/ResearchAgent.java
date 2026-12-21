package com.example.research.agent;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import com.example.research.config.ResearchProperties;
import com.example.research.dto.ResearchResponse;
import com.example.research.dto.RunMetrics;
import com.example.research.service.ReportService;
import com.example.research.service.ReportService.FinalReport;
import com.example.research.state.AgentLimitExceededException;
import com.example.research.state.ResearchRunRepository;
import com.example.research.state.ResearchRunState;
import com.example.research.state.ResearchStatus;
import com.example.research.state.StopReason;
import com.example.research.state.ToolCallRecord;
<<<<<<< HEAD
import com.example.research.tool.AcsGuard;
import com.example.research.tool.AcsPolicy.Agent;
import com.example.research.tool.AcsPolicy.Event;
import com.example.research.tool.AcsPolicy.Hook;
=======
import com.example.research.tool.GuardedToolCallback;
>>>>>>> a0682fd69f4248149c517fbf347aa3f7335ace72
import com.example.research.tool.ResearchToolsFactory;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * V1 도구 기반 단일 에이전트. LLM이 도구 선택과 반복 여부를 결정하고(Spring AI ToolCallingAdvisor 루프), 애플리케이션은 호출 한도·시간
 * 제한·오류 처리와 결과 정리를 책임진다.
 */
@Service
public class ResearchAgent {

    private static final Logger log = LoggerFactory.getLogger(ResearchAgent.class);
    private static final Pattern SECRET = Pattern.compile("(sk-[A-Za-z0-9_\\-]{6,}|Bearer\\s+\\S+|gh[pousr]_[A-Za-z0-9]{6,})");

    private final ChatClient chatClient;
    private final ResearchToolsFactory toolsFactory;
    private final ReportService reportService;
    private final ResearchRunRepository repository;
    private final ResearchProperties properties;
    private final ExecutorService executor;
    private final MeterRegistry meterRegistry;
    private final Clock clock;
    private final Resource systemPrompt;
    private final Semaphore runPermits;
<<<<<<< HEAD
    private final AcsGuard guard;
=======
    private final ToolHistoryCompactor compactor;
    private static final ToolHistoryCompactor NO_COMPACTION = new ToolHistoryCompactor(null);
>>>>>>> a0682fd69f4248149c517fbf347aa3f7335ace72

    public ResearchAgent(ChatClient chatClient, ResearchToolsFactory toolsFactory, ReportService reportService,
            ResearchRunRepository repository, ResearchProperties properties,
            @Qualifier("researchAgentExecutor") ExecutorService executor, MeterRegistry meterRegistry, Clock clock,
            @Value("classpath:prompts/research-agent-system.st") Resource systemPrompt, AcsGuard guard) {
        this.chatClient = chatClient;
        this.toolsFactory = toolsFactory;
        this.reportService = reportService;
        this.repository = repository;
        this.properties = properties;
        this.executor = executor;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
        this.systemPrompt = systemPrompt;
        this.guard = guard;
        this.runPermits = new Semaphore(Math.max(1, properties.agent().maxConcurrentRuns()));
        this.compactor = new ToolHistoryCompactor(properties.history());
    }

    public ResearchResponse research(String query) {
        return run(query, new AgentTask(systemPrompt, Agent.RESEARCH, null, toolsFactory::create));
    }

    /**
     * 같은 실행 제어(예산, 시간 제한, 결과 정리)로 다른 지침과 도구를 쓰는 작업을 실행한다.
     *
     * @param task 시스템 지침 템플릿({@code maxToolCalls}, {@code today} 사용 가능)과 실행 상태를 받아 도구 객체를 만드는 함수
     */
    public ResearchResponse run(String query, AgentTask task) {
        if (!runPermits.tryAcquire()) {
            throw new TooManyConcurrentRunsException(properties.agent().maxConcurrentRuns());
        }
        try {
            return execute(query.strip(), task);
        }
        finally {
            runPermits.release();
        }
    }

    private ResearchResponse execute(String query, AgentTask task) {
        String runId = "research-" + UUID.randomUUID().toString().substring(0, 13);
        ResearchRunState state = new ResearchRunState(runId, query, budget(task), clock);
        log.info("[{}] 조사 시작 (maxToolCalls={}, timeout={})", runId, state.maxToolCalls(), properties.agent().timeout());

        if (!guard.allows(new Event(Hook.USER_MESSAGE, runId, task.agent(), task.noticeId(), null, null, query))) {
            return finish(blockedResponse(state, "보안 정책에 따라 요청이 차단되었습니다."));
        }

        Future<ChatResponse> future = executor.submit(() -> chatClient.prompt()
                .system(s -> s.text(task.systemPrompt())
                        .params(task.systemParams())
                        .param("maxToolCalls", state.maxToolCalls())
                        .param("today", LocalDate.now(clock).toString()))
                .user(task.context() == null ? query : query + "\n\n" + task.context().apply(state))
                .tools((Object[]) GuardedToolCallback.wrap(state, task.tools().apply(state)))
                .advisors(new AgentGuardAdvisor(state, task.compactHistory() ? compactor : NO_COMPACTION))
                .call()
                .chatResponse());

        ChatResponse chatResponse = null;
        StopReason stopReason = null;
        String reason = null;
        String error = null;
        try {
            chatResponse = future.get(state.remainingTime().toMillis(), TimeUnit.MILLISECONDS);
        }
        catch (TimeoutException ex) {
            state.cancel();
            future.cancel(true);
            stopReason = StopReason.TIMEOUT;
            reason = "전체 실행 시간 제한(" + properties.agent().timeout().toSeconds() + "초)에 도달했습니다.";
        }
        catch (ExecutionException ex) {
            AgentLimitExceededException limit = findLimitException(ex.getCause());
            if (limit != null) {
                stopReason = limit.reason();
                reason = limit.getMessage();
            }
            else {
                stopReason = StopReason.ERROR;
                error = sanitize(ex.getCause());
                reason = "모델 호출 중 오류가 발생했습니다.";
                log.error("[{}] 조사 실패", runId, ex.getCause());
            }
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            state.cancel();
            future.cancel(true);
            stopReason = StopReason.ERROR;
            reason = error = "요청 처리 스레드가 중단되었습니다.";
        }

        String reportText = extractText(chatResponse);
        if (reportText != null && task.renderer() != null) {
            reportText = task.renderer().apply(reportText);
        }
        ResearchStatus status;
        FinalReport report;
        if (stopReason == null && reportText != null) {
            stopReason = state.isToolBudgetExhausted() ? StopReason.TOOL_BUDGET_EXHAUSTED : StopReason.FINISHED;
            String notice = stopReason == StopReason.TOOL_BUDGET_EXHAUSTED
                    ? "도구 사용 예산을 소진한 상태에서 작성된 보고서입니다. 일부 항목은 추가 확인이 필요할 수 있습니다."
                    : null;
            report = reportService.finalizeReport(state, reportText, notice);
            status = stopReason == StopReason.FINISHED ? ResearchStatus.COMPLETED : ResearchStatus.PARTIAL;
        }
        else {
            if (stopReason == null) {
                stopReason = StopReason.ERROR;
                reason = error = "모델이 빈 응답을 반환했습니다.";
            }
            report = reportService.buildPartialReport(state, reason);
            status = stopReason == StopReason.ERROR ? ResearchStatus.FAILED : ResearchStatus.PARTIAL;
        }

        ResearchResponse response = new ResearchResponse(runId, status, stopReason, query, report.markdown(),
                state.sources(), report.unverifiedCitations(), state.toolTrace(), metrics(state), error, state.startedAt());
        if (!guard.allows(new Event(Hook.AGENT_RESPONSE, runId, task.agent(), task.noticeId(), null, null, response))) {
            return finish(blockedResponse(state, "보안 정책에 따라 보고서 전달이 차단되었습니다."));
        }
        return finish(response);
    }

    private static ResearchResponse blockedResponse(ResearchRunState state, String message) {
        return new ResearchResponse(state.runId(), ResearchStatus.FAILED, StopReason.POLICY_BLOCKED, "", message,
                List.of(), List.of(), List.of(), metrics(state), message, state.startedAt());
    }

    private static RunMetrics metrics(ResearchRunState state) {
        return new RunMetrics(state.elapsedMillis(), state.modelCalls(), state.toolCalls(), state.rejectedToolCalls(),
                state.promptTokens(), state.completionTokens(), state.promptTokens() + state.completionTokens());
    }

    private ResearchResponse finish(ResearchResponse response) {
        repository.save(response);
        recordMetrics(response);
        RunMetrics metrics = response.metrics();
        log.info("[{}] 조사 종료 status={} stopReason={} durationMs={} modelCalls={} toolCalls={} rejected={} tokens={}",
                response.runId(), response.status(), response.stopReason(), metrics.durationMs(), metrics.modelCalls(),
                metrics.toolCalls(), metrics.rejectedToolCalls(), metrics.totalTokens());
        return response;
    }

    private ResearchProperties.Agent budget(AgentTask task) {
        ResearchProperties.Agent agent = properties.agent();
        if (task.maxToolCalls() == null) {
            return agent;
        }
        return new ResearchProperties.Agent(task.maxToolCalls(), agent.maxModelCalls(), agent.timeout(),
                agent.finalAnswerReserve(), agent.maxConcurrentRuns(), agent.maxStoredRuns());
    }

    private static String extractText(ChatResponse response) {
        if (response == null) {
            return null;
        }
        Generation generation = response.getResult();
        if (generation == null || generation.getOutput() == null) {
            return null;
        }
        String text = generation.getOutput().getText();
        return text == null || text.isBlank() ? null : text;
    }

    private static AgentLimitExceededException findLimitException(Throwable throwable) {
        for (Throwable t = throwable; t != null; t = t.getCause()) {
            if (t instanceof AgentLimitExceededException limit) {
                return limit;
            }
        }
        return null;
    }

    private static String sanitize(Throwable throwable) {
        if (throwable == null) {
            return "알 수 없는 오류";
        }
        String message = throwable.getClass().getSimpleName()
                + (throwable.getMessage() == null ? "" : ": " + throwable.getMessage());
        message = SECRET.matcher(message).replaceAll("***");
        return message.length() > 500 ? message.substring(0, 500) + "…" : message;
    }

    private void recordMetrics(ResearchResponse response) {
        Timer.builder("research.agent.runs")
                .tag("status", response.status().name())
                .tag("stopReason", response.stopReason().name())
                .register(meterRegistry)
                .record(java.time.Duration.ofMillis(response.metrics().durationMs()));
        meterRegistry.counter("research.agent.model.calls").increment(response.metrics().modelCalls());
        meterRegistry.counter("research.agent.tokens", "type", "prompt").increment(response.metrics().promptTokens());
        meterRegistry.counter("research.agent.tokens", "type", "completion")
                .increment(response.metrics().completionTokens());
        for (ToolCallRecord call : response.toolTrace()) {
            meterRegistry.counter("research.agent.tool.calls", "tool", call.tool(), "outcome", call.outcome().name())
                    .increment();
        }
    }
}
