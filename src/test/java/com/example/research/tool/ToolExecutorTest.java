package com.example.research.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.example.research.config.ResearchProperties;
import com.example.research.state.ResearchRunState;
import com.example.research.state.ToolCallRecord.Outcome;
import com.example.research.tool.ToolPolicy.Agent;
import com.example.research.tool.ToolPolicy.Decision;
import com.example.research.tool.ToolPolicy.Disposition;

class ToolExecutorTest {

    private final ResearchRunState state = new ResearchRunState("unit-run", "query",
            new ResearchProperties.Agent(1, 2, Duration.ofSeconds(30), Duration.ZERO, 1, 1), Clock.systemUTC());

    @Test
    void executesOnlyAfterPolicyAllowsAndChecksTrustedContext() {
        AtomicBoolean evaluated = new AtomicBoolean();
        var executor = new ToolExecutor(call -> {
            assertThat(call.runId()).isEqualTo("unit-run");
            assertThat(call.agent()).isEqualTo(Agent.BID);
            assertThat(call.noticeId()).isEqualTo("102");
            assertThat(call.arguments()).isEqualTo(Map.of("bcIdx", "102"));
            evaluated.set(true);
            return new Decision(Disposition.ALLOW, "test");
        });

        ToolResult<String> result = executor.execute(state, Agent.BID, "102", "getBidNotice",
                Map.of("bcIdx", "102"), "102", () -> {
                    assertThat(evaluated).isTrue();
                    return "notice";
                }, String::toString);

        assertThat(result.status()).isEqualTo(ToolResult.OK);
        assertThat(result.data()).isEqualTo("notice");
    }

    @ParameterizedTest
    @EnumSource(value = Disposition.class, names = "ALLOW", mode = EnumSource.Mode.EXCLUDE)
    void blocksEveryNonAllowDisposition(Disposition disposition) {
        assertBlocked(new ToolExecutor(call -> new Decision(disposition, "test")));
    }

    @Test
    void blocksWhenPolicyCannotBeReached() {
        assertBlocked(new ToolExecutor(call -> {
            throw new IllegalStateException("internal details");
        }));
    }

    @Test
    void blocksWhenPolicyReturnsNoDecision() {
        assertBlocked(new ToolExecutor(call -> null));
    }

    @Test
    void skipsPolicyAfterCallBudgetIsExhausted() {
        state.tryAcquireToolCall();
        ToolPolicy policy = mock(ToolPolicy.class);
        var executor = new ToolExecutor(policy);

        ToolResult<String> result = executor.execute(state, Agent.RESEARCH, null, "searchWeb",
                Map.of("query", "query"), "query", this::unexpectedAction, String::toString);

        assertThat(result.status()).isEqualTo(ToolResult.BUDGET_EXHAUSTED);
        verifyNoInteractions(policy);
    }

    @Test
    void blocksExecutionIfCancelledWhilePolicyWasChecking() {
        var executor = new ToolExecutor(call -> {
            state.cancel();
            return new Decision(Disposition.ALLOW, "test");
        });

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

    private String unexpectedAction() {
        throw new AssertionError("Tool executed without permission");
    }
}
