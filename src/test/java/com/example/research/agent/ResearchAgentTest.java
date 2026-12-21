package com.example.research.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

import com.example.research.config.ResearchProperties;
import com.example.research.dto.ResearchResponse;
import com.example.research.service.GitHubService;
import com.example.research.service.ReportService;
import com.example.research.service.WebPageReader;
import com.example.research.service.WebPageReader.PageContent;
import com.example.research.service.WebSearchService;
import com.example.research.service.WebSearchService.SearchHit;
import com.example.research.state.ResearchRunRepository;
import com.example.research.state.ResearchStatus;
import com.example.research.state.StopReason;
import com.example.research.state.ToolCallRecord.Outcome;
import com.example.research.tool.ResearchToolsFactory;
import com.example.research.tool.ToolExecutor;
import com.example.research.tool.AcsGuard;
import com.example.research.tool.AcsPolicy;
import com.example.research.tool.AcsPolicy.Decision;
import com.example.research.tool.AcsPolicy.Disposition;
import com.example.research.tool.AcsPolicy.Event;
import com.example.research.tool.AcsPolicy.Hook;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class ResearchAgentTest {

    private static final String DOC_URL = "https://docs.spring.io/spring-ai/reference/";

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final WebPageReader pageReader = mock(WebPageReader.class);
    private final WebSearchService webSearch = (query, max, timeRange) -> List.of(new SearchHit("Spring AI", DOC_URL, "요약", null));

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    @Test
    void modelSelectsToolsAndFinishesWithReport() {
        when(pageReader.read(anyString())).thenReturn(new PageContent(DOC_URL, DOC_URL, "Spring AI Reference", "본문", false));
        ScriptedChatModel model = new ScriptedChatModel(
                call -> toolCalls(toolCall("searchWeb", "{\"query\":\"Spring AI\"}"),
                        toolCall("readWebPage", "{\"url\":\"" + DOC_URL + "\"}")),
                call -> text("# 보고서\nSpring AI 근거: " + DOC_URL + "\n추측 링크: https://made-up.example.com/x"));

        ResearchResponse response = agent(model, budget(12, 20, Duration.ofSeconds(30))).research("Spring AI 조사");

        assertThat(response.status()).isEqualTo(ResearchStatus.COMPLETED);
        assertThat(response.stopReason()).isEqualTo(StopReason.FINISHED);
        assertThat(response.metrics().modelCalls()).isEqualTo(2);
        assertThat(response.metrics().toolCalls()).isEqualTo(2);
        assertThat(response.metrics().totalTokens()).isEqualTo(240);
        assertThat(response.sources()).extracting("url").containsExactly(DOC_URL);
        assertThat(response.unverifiedCitations()).containsExactly("https://made-up.example.com/x");
        assertThat(response.reportMarkdown()).startsWith("# 보고서");
        // 두 번째 모델 호출에는 도구 실행 결과가 대화 기록으로 전달되어야 한다
        assertThat(model.prompts.get(1).getInstructions()).hasSizeGreaterThan(model.prompts.get(0).getInstructions().size());
    }

    @Test
    void sendsOlderToolResultsShortenedToModel() {
        when(pageReader.read(anyString()))
                .thenReturn(new PageContent(DOC_URL, DOC_URL, "Spring AI Reference", "본문".repeat(2_000), false));
        ScriptedChatModel model = new ScriptedChatModel(
                call -> toolCalls(toolCall("readWebPage", "{\"url\":\"" + DOC_URL + "\"}")),
                call -> toolCalls(toolCall("readWebPage", "{\"url\":\"" + DOC_URL + "#2\"}")),
                call -> text("# 보고서\n" + DOC_URL));
        ResearchProperties properties = budget(12, 20, Duration.ofSeconds(30));
        properties = new ResearchProperties(properties.agent(), new ResearchProperties.History(true, 1_000, 100),
                properties.webSearch(), properties.github(), properties.http());

        ResearchResponse response = agent(model, properties).research("조사");

        assertThat(response.status()).isEqualTo(ResearchStatus.COMPLETED);
        List<String> third = model.prompts.get(2).getInstructions().stream()
                .filter(m -> m instanceof ToolResponseMessage)
                .map(m -> ((ToolResponseMessage) m).getResponses().get(0).responseData())
                .toList();
        assertThat(third).hasSize(2);
        assertThat(third.get(0)).startsWith("[이전 도구 결과를 줄임");
        assertThat(third.get(1)).doesNotStartWith("[이전 도구 결과를 줄임").contains("본문본문");
    }

    @Test
    void appliesTaskContextBudgetParamsAndRendererWithoutCompactingHistory() {
        when(pageReader.read(anyString()))
                .thenReturn(new PageContent(DOC_URL, DOC_URL, "Spring AI Reference", "본문".repeat(2_000), false));
        ScriptedChatModel model = new ScriptedChatModel(
                call -> toolCalls(toolCall("readWebPage", "{\"url\":\"" + DOC_URL + "\"}")),
                call -> toolCalls(toolCall("readWebPage", "{\"url\":\"" + DOC_URL + "#2\"}")),
                call -> toolCalls(toolCall("readWebPage", "{\"url\":\"" + DOC_URL + "#3\"}")),
                call -> text("{\"answer\": 1}"));
        ResearchProperties properties = budget(12, 20, Duration.ofSeconds(30));
        properties = new ResearchProperties(properties.agent(), new ResearchProperties.History(true, 1_000, 100),
                properties.webSearch(), properties.github(), properties.http());
        ResearchAgent agent = agent(model, properties);
        ResearchToolsFactory toolsFactory = new ResearchToolsFactory(webSearch, pageReader, mock(GitHubService.class),
                properties, Clock.systemUTC());
        AgentTask task = new AgentTask(new ByteArrayResource("지침 {schema} 도구 {maxToolCalls}회".getBytes()),
                toolsFactory::create, java.util.Map.of("schema", "{\"a\": \"값\"}"), state -> "미리 모은 근거", 2, false,
                text -> "# 변환됨\n" + text);

        ResearchResponse response = agent.run("질문", task);

        Prompt first = model.prompts.get(0);
        assertThat(first.getSystemMessage().getText()).isEqualTo("지침 {\"a\": \"값\"} 도구 2회");
        assertThat(first.getUserMessage().getText()).isEqualTo("질문\n\n미리 모은 근거");
        assertThat(response.query()).isEqualTo("질문");
        assertThat(response.metrics().toolCalls()).isEqualTo(2);
        assertThat(response.metrics().rejectedToolCalls()).isEqualTo(1);
        assertThat(model.prompts.get(3).getInstructions().stream()
                .filter(m -> m instanceof ToolResponseMessage)
                .map(m -> ((ToolResponseMessage) m).getResponses().get(0).responseData()))
                .hasSize(3)
                .noneMatch(data -> data.startsWith("[이전 도구 결과를 줄임"));
        assertThat(response.reportMarkdown()).contains("# 변환됨\n{\"answer\": 1}");
    }

    @Test
    void rejectsToolCallsBeyondBudgetAndReturnsPartialResult() {
        ScriptedChatModel model = new ScriptedChatModel(
                call -> toolCalls(toolCall("searchWeb", "{\"query\":\"a\"}"), toolCall("searchWeb", "{\"query\":\"b\"}")),
                call -> text("# 보고서\n미확인 항목 있음"));

        ResearchResponse response = agent(model, budget(1, 20, Duration.ofSeconds(30))).research("조사");

        assertThat(response.status()).isEqualTo(ResearchStatus.PARTIAL);
        assertThat(response.stopReason()).isEqualTo(StopReason.TOOL_BUDGET_EXHAUSTED);
        assertThat(response.metrics().toolCalls()).isEqualTo(1);
        assertThat(response.metrics().rejectedToolCalls()).isEqualTo(1);
        assertThat(response.toolTrace()).extracting("outcome").containsExactly(Outcome.SUCCESS, Outcome.REJECTED);
        assertThat(response.reportMarkdown()).contains("도구 사용 예산을 소진한 상태");
    }

    @Test
    void stopsAtModelCallLimitWithPartialReport() {
        ScriptedChatModel model = new ScriptedChatModel(
                call -> toolCalls(toolCall("searchWeb", "{\"query\":\"q" + call + "\"}")));

        ResearchResponse response = agent(model, budget(12, 3, Duration.ofSeconds(30))).research("조사");

        assertThat(response.status()).isEqualTo(ResearchStatus.PARTIAL);
        assertThat(response.stopReason()).isEqualTo(StopReason.MODEL_CALL_LIMIT);
        assertThat(response.metrics().modelCalls()).isEqualTo(3);
        assertThat(response.reportMarkdown()).contains("# 부분 조사 결과").contains(DOC_URL);
    }

    @Test
    void returnsPartialResultOnTimeout() {
        ScriptedChatModel model = new ScriptedChatModel(call -> {
            try {
                Thread.sleep(10_000);
            }
            catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return text("too late");
        });

        ResearchResponse response = agent(model, budget(12, 20, Duration.ofMillis(300))).research("조사");

        assertThat(response.status()).isEqualTo(ResearchStatus.PARTIAL);
        assertThat(response.stopReason()).isEqualTo(StopReason.TIMEOUT);
        assertThat(response.metrics().durationMs()).isLessThan(5_000);
    }

    @Test
    void reportsFailureWhenModelCallFails() {
        ScriptedChatModel model = new ScriptedChatModel(call -> {
            throw new IllegalStateException("401 Unauthorized: Incorrect API key provided: sk-abcdefghijkl");
        });

        ResearchResponse response = agent(model, budget(12, 20, Duration.ofSeconds(30))).research("조사");

        assertThat(response.status()).isEqualTo(ResearchStatus.FAILED);
        assertThat(response.stopReason()).isEqualTo(StopReason.ERROR);
        assertThat(response.error()).contains("401").doesNotContain("sk-abcdefghijkl");
    }

    @Test
    void policyDenialPreventsModelSelectedToolFromExecuting() {
        ScriptedChatModel model = new ScriptedChatModel(
                call -> toolCalls(toolCall("readWebPage", "{\"url\":\"" + DOC_URL + "\"}")),
                call -> text("# 보고서"));
        AcsPolicy policy = deny(Hook.TOOL_CALL_REQUEST);

        ResearchResponse response = agent(model, budget(12, 20, Duration.ofSeconds(30)), policy).research("조사");

        verifyNoInteractions(pageReader);
        assertThat(response.toolTrace()).extracting("outcome").containsExactly(Outcome.BLOCKED);
        assertThat(response.sources()).isEmpty();
    }

    @Test
    void rejectsUserMessageBeforeModelCallAndDoesNotEchoIt() {
        ScriptedChatModel model = new ScriptedChatModel(call -> text("# 보고서"));

        ResearchResponse response = agent(model, budget(12, 20, Duration.ofSeconds(30)), deny(Hook.USER_MESSAGE))
                .research("보안 정책에 의해 거부되는 원문");

        assertThat(model.prompts).isEmpty();
        assertThat(response.status()).isEqualTo(ResearchStatus.FAILED);
        assertThat(response.stopReason()).isEqualTo(StopReason.POLICY_BLOCKED);
        assertThat(response.query()).isEmpty();
        assertThat(response.metrics().modelCalls()).isZero();
    }

    @Test
    void deniedToolResultReachesNeitherTheModelNorThePartialReport() {
        String rejectedText = "비공개 도구 응답";
        when(pageReader.read(DOC_URL)).thenReturn(new PageContent(DOC_URL, DOC_URL, rejectedText, rejectedText, false));
        ScriptedChatModel model = new ScriptedChatModel(
                call -> toolCalls(toolCall("readWebPage", "{\"url\":\"" + DOC_URL + "\"}")),
                call -> { throw new IllegalStateException("model unavailable"); });

        ResearchResponse response = agent(model, budget(12, 20, Duration.ofSeconds(30)), deny(Hook.TOOL_CALL_RESULT))
                .research("조사");

        verify(pageReader).read(DOC_URL);
        assertThat(model.prompts.get(1).getInstructions()).filteredOn(ToolResponseMessage.class::isInstance)
                .singleElement().satisfies(message -> {
                    var toolResponse = (ToolResponseMessage) message;
                    assertThat(toolResponse.getResponses()).singleElement().satisfies(item ->
                            assertThat(item.responseData()).contains("BLOCKED").doesNotContain(rejectedText));
                });
        assertThat(response.toolTrace()).extracting("outcome").containsExactly(Outcome.BLOCKED);
        assertThat(response.sources()).isEmpty();
        assertThat(response.reportMarkdown()).doesNotContain(rejectedText, DOC_URL);
    }

    @Test
    void deniesFinalizedResponseBeforeReturningOrSavingIt() {
        ScriptedChatModel model = new ScriptedChatModel(call -> text("# 공개를 거부할 보고서"));
        ResearchProperties properties = budget(12, 20, Duration.ofSeconds(30));
        var repository = new ResearchRunRepository(properties);
        var events = new CopyOnWriteArrayList<Event>();
        AcsPolicy policy = event -> {
            events.add(event);
            return deny(Hook.AGENT_RESPONSE).evaluate(event);
        };

        ResearchResponse response = agent(model, properties, policy, repository).research("질문");

        assertThat(events).extracting(Event::hook).containsExactly(Hook.USER_MESSAGE, Hook.AGENT_RESPONSE);
        assertThat(events.getLast().payload()).isInstanceOfSatisfying(ResearchResponse.class,
                candidate -> assertThat(candidate.reportMarkdown()).contains("공개를 거부할 보고서", "실제 조회한 출처"));
        assertThat(response.stopReason()).isEqualTo(StopReason.POLICY_BLOCKED);
        assertThat(response.reportMarkdown()).doesNotContain("공개를 거부할 보고서");
        assertThat(repository.findById(response.runId())).contains(response);
    }

    private static AcsPolicy deny(Hook hook) {
        return event -> new Decision(event.hook() == hook ? Disposition.DENY : Disposition.ALLOW, "test");
    }

    private ResearchAgent agent(ChatModel model, ResearchProperties properties) {
        return agent(model, properties, call -> new Decision(Disposition.ALLOW, "test"));
    }

    private ResearchAgent agent(ChatModel model, ResearchProperties properties, AcsPolicy policy) {
        return agent(model, properties, policy, new ResearchRunRepository(properties));
    }

    private ResearchAgent agent(ChatModel model, ResearchProperties properties, AcsPolicy policy,
            ResearchRunRepository repository) {
        Clock clock = Clock.systemUTC();
        var guard = new AcsGuard(policy);
        ResearchToolsFactory toolsFactory = new ResearchToolsFactory(webSearch, pageReader, mock(GitHubService.class),
                properties, clock, new ToolExecutor(guard));
        return new ResearchAgent(ChatClient.builder(model).build(), toolsFactory, new ReportService(),
                repository, properties, executor, new SimpleMeterRegistry(), clock,
                new ClassPathResource("prompts/research-agent-system.st"), guard);
    }

    private static ResearchProperties budget(int maxToolCalls, int maxModelCalls, Duration timeout) {
        return new ResearchProperties(
                new ResearchProperties.Agent(maxToolCalls, maxModelCalls, timeout, Duration.ZERO, 4, 10),
                new ResearchProperties.History(true, 12_000, 600),
                new ResearchProperties.WebSearch("http://unused", "key", 5),
                new ResearchProperties.GitHub("http://unused", null, 5, 1000),
                new ResearchProperties.Http(Duration.ofSeconds(1), Duration.ofSeconds(1), 0, Duration.ZERO, 1000, 1000, 1,
                        "test"));
    }

    private static AssistantMessage.ToolCall toolCall(String name, String arguments) {
        return new AssistantMessage.ToolCall("call-" + name + "-" + arguments.hashCode(), "function", name, arguments);
    }

    private static ChatResponse toolCalls(AssistantMessage.ToolCall... calls) {
        return response(AssistantMessage.builder().content("").toolCalls(Arrays.asList(calls)).build());
    }

    private static ChatResponse text(String content) {
        return response(new AssistantMessage(content));
    }

    private static ChatResponse response(AssistantMessage message) {
        return new ChatResponse(List.of(new Generation(message)),
                ChatResponseMetadata.builder().usage(new DefaultUsage(100, 20)).build());
    }

    /** 호출 순서별로 정해진 응답을 반환하는 모델. 스크립트가 끝나면 마지막 응답을 반복한다. */
    private static final class ScriptedChatModel implements ChatModel {

        private final List<Function<Integer, ChatResponse>> script;
        private final AtomicInteger calls = new AtomicInteger();
        final List<Prompt> prompts = new CopyOnWriteArrayList<>();

        @SafeVarargs
        ScriptedChatModel(Function<Integer, ChatResponse>... script) {
            this.script = List.of(script);
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            prompts.add(prompt);
            int index = calls.getAndIncrement();
            return script.get(Math.min(index, script.size() - 1)).apply(index);
        }

        @Override
        public ChatOptions getOptions() {
            return ToolCallingChatOptions.builder().build();
        }
    }
}
