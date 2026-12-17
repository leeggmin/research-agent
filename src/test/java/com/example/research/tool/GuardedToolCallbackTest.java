package com.example.research.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.example.research.config.ResearchProperties;
import com.example.research.state.ResearchRunState;
import com.example.research.state.ToolCallRecord.Outcome;

class GuardedToolCallbackTest {

    static class SampleTools {

        final List<List<String>> keywords = new ArrayList<>();

        @Tool(name = "find", description = "키워드로 찾는다")
        public String find(@ToolParam(description = "키워드 목록") List<String> keywords,
                @ToolParam(description = "시작 위치", required = false) Integer offset) {
            this.keywords.add(keywords);
            return "found";
        }

        @Tool(name = "label", description = "이름을 붙인다")
        public String label(@ToolParam(description = "이름") String name) {
            return "name=" + name;
        }
    }

    private final ResearchRunState state = new ResearchRunState("run-1", "q",
            new ResearchProperties.Agent(12, 20, Duration.ofSeconds(30), Duration.ZERO, 4, 10), Clock.systemUTC());
    private final SampleTools tools = new SampleTools();
    private final Map<String, ToolCallback> callbacks = Arrays.stream(GuardedToolCallback.wrap(state, tools))
            .collect(Collectors.toMap(c -> c.getToolDefinition().name(), Function.identity()));

    @Test
    void acceptsListArgumentsAsCommaSeparatedStringOrArray() {
        callbacks.get("find").call("{\"keywords\":\"입찰참가자격, 사업기간，평가\"}");
        callbacks.get("find").call("{\"keywords\":[\"사업개요\",\"투입인력\"]}");

        assertThat(tools.keywords).containsExactly(List.of("입찰참가자격", "사업기간", "평가"), List.of("사업개요", "투입인력"));
        assertThat(state.toolTrace()).isEmpty();
    }

    @Test
    void joinsArrayGivenForStringArgument() {
        assertThat(callbacks.get("label").call("{\"name\":[\"공고\",\"본문\"]}")).contains("name=공고, 본문");
    }

    @Test
    void reportsUnconvertibleArgumentsToModelAndTraceWithoutSpendingBudget() {
        String result = callbacks.get("find").call("{\"keywords\":[\"평가\"],\"offset\":\"처음\"}");

        assertThat(result).contains("\"status\":\"ERROR\"", "keywords(문자열 배열)", "offset(integer)")
                .doesNotContain("Cannot deserialize");
        assertThat(state.toolTrace()).singleElement().satisfies(record -> {
            assertThat(record.tool()).isEqualTo("find");
            assertThat(record.outcome()).isEqualTo(Outcome.ERROR);
            assertThat(record.message()).startsWith("인자 오류");
        });
        assertThat(state.toolCalls()).isZero();
        assertThat(tools.keywords).isEmpty();
    }
}
