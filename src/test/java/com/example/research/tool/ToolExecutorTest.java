package com.example.research.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.example.research.config.ResearchProperties;
import com.example.research.state.ResearchRunState;
import com.example.research.state.ToolCallRecord.Outcome;
import com.example.research.tool.AcsPolicy.Agent;
import com.example.research.tool.AcsPolicy.Decision;
import com.example.research.tool.AcsPolicy.Disposition;
import com.example.research.tool.AcsPolicy.Event;
import com.example.research.tool.AcsPolicy.Hook;
import com.example.research.tool.ToolExecutor.Output;

class ToolExecutorTest {

    private final ResearchRunState state = new ResearchRunState("unit-run", "query",
            new ResearchProperties.Agent(1, 2, Duration.ofSeconds(30), Duration.ZERO, 1, 1), Clock.systemUTC());

    @Test
    void executesOnlyAfterPolicyAllowsAndChecksTrustedContext() {
        var request = new AtomicReference<Event>();
        var executor = new ToolExecutor(new AcsGuard(event -> {
            assertThat(event.runId()).isEqualTo("unit-run");
            assertThat(event.agent()).isEqualTo(Agent.BID);
            assertThat(event.noticeId()).isEqualTo("102");
            if (event.hook() == Hook.TOOL_CALL_REQUEST) {
                assertThat(event.payload()).isEqualTo(Map.of("bcIdx", "102"));
                request.set(event);
            }
            else {
                assertThat(event.hook()).isEqualTo(Hook.TOOL_CALL_RESULT);
                assertThat(event.toolCallId()).isEqualTo(request.get().toolCallId()).isNotBlank();
            }
            return new Decision(Disposition.ALLOW, "test");
        }));

        ToolResult<String> result = executor.execute(state, Agent.BID, "102", "getBidNotice",
                Map.of("bcIdx", "102"), "102", () -> {
                    assertThat(request.get()).isNotNull();
                    return new Output<>("notice", List.of(), List.of());
                }, String::toString);

        assertThat(result.status()).isEqualTo(ToolResult.OK);
        assertThat(result.data()).isEqualTo("notice");
    }

    @ParameterizedTest
    @EnumSource(value = Disposition.class, names = "ALLOW", mode = EnumSource.Mode.EXCLUDE)
    void blocksEveryNonAllowDisposition(Disposition disposition) {
        assertBlocked(new ToolExecutor(new AcsGuard(call -> new Decision(disposition, "test"))));
    }

    @Test
    void blocksWhenPolicyCannotBeReached() {
        assertBlocked(new ToolExecutor(new AcsGuard(call -> {
            throw new IllegalStateException("internal details");
        })));
    }

    @Test
    void blocksWhenPolicyReturnsNoDecision() {
        assertBlocked(new ToolExecutor(new AcsGuard(call -> null)));
    }

    @Test
    void skipsPolicyAfterCallBudgetIsExhausted() {
        state.tryAcquireToolCall();
        AcsPolicy policy = mock(AcsPolicy.class);
        var executor = new ToolExecutor(new AcsGuard(policy));

        ToolResult<String> result = executor.execute(state, Agent.RESEARCH, null, "searchWeb",
                Map.of("query", "query"), "query", this::unexpectedAction, String::toString);

        assertThat(result.status()).isEqualTo(ToolResult.BUDGET_EXHAUSTED);
        verifyNoInteractions(policy);
    }

    @Test
    void blocksExecutionIfCancelledWhilePolicyWasChecking() {
        var executor = new ToolExecutor(new AcsGuard(call -> {
            state.cancel();
            return new Decision(Disposition.ALLOW, "test");
        }));

        ToolResult<String> result = executor.execute(state, Agent.RESEARCH, null, "searchWeb",
                Map.of("query", "query"), "query", this::unexpectedAction, String::toString);

        assertThat(result.status()).isEqualTo(ToolResult.BUDGET_EXHAUSTED);
        assertThat(state.toolCalls()).isEqualTo(1);
    }

    private void assertBlocked(ToolExecutor executor) {
        ToolResult<String> result = executor.execute(state, Agent.RESEARCH, null, "searchWeb",
                Map.of("query", "query"), "query", this::unexpectedAction, String::toString);

        assertThat(result.status()).isEqualTo(ToolResult.BLOCKED);
        assertThat(result.data()).isNull();
        assertThat(result.message()).doesNotContain("internal details");
        assertThat(state.toolCalls()).isEqualTo(1);
        assertThat(state.toolTrace()).singleElement().satisfies(record -> {
            assertThat(record.outcome()).isEqualTo(Outcome.BLOCKED);
            assertThat(record.input()).isEmpty();
        });
    }

    private Output<String> unexpectedAction() {
        throw new AssertionError("Tool executed without permission");
    }
}
