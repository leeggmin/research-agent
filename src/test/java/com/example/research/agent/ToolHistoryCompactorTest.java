package com.example.research.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage.ToolResponse;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;

import com.example.research.config.ResearchProperties;
import com.example.research.tool.ToolResult;

class ToolHistoryCompactorTest {

    private final ToolHistoryCompactor compactor = new ToolHistoryCompactor(new ResearchProperties.History(true, 2_500, 100));

    @Test
    void keepsRecentToolResultsAndShortensOlderOnes() {
        Prompt prompt = new Prompt(List.of(
                new SystemMessage("지침"),
                new UserMessage("질문"),
                assistant("t1"), tool("t1", "A", 1_000),
                assistant("t2"), tool("t2", "B", 1_000),
                assistant("t3"), tool("t3", "C", 1_000),
                assistant("t4"), tool("t4", "D", 1_000)));

        List<Message> messages = compactor.compact(prompt).getInstructions();

        assertThat(messages).hasSize(prompt.getInstructions().size());
        // 최신 두 결과(2,000자)는 한도 2,500자 안이라 원문, 세 번째부터는 줄인다.
        assertThat(data(messages, 9)).hasSize(size(1_000));
        assertThat(data(messages, 7)).hasSize(size(1_000));
        assertThat(data(messages, 5)).startsWith("[이전 도구 결과를 줄임").hasSizeLessThan(300);
        assertThat(data(messages, 3)).startsWith("[이전 도구 결과를 줄임").contains("AAAA");
        // 호출 ID와 이름은 유지해야 도구 호출과 결과의 짝이 맞는다.
        ToolResponse compacted = ((ToolResponseMessage) messages.get(3)).getResponses().get(0);
        assertThat(compacted.id()).isEqualTo("t1");
        assertThat(compacted.name()).isEqualTo("readBidDocument");
        // 줄인 결과에는 매번 반복되는 외부 데이터 안내문을 남기지 않는다.
        assertThat(data(messages, 3)).doesNotContain(ToolResult.UNTRUSTED_NOTICE);
    }

    @Test
    void alwaysKeepsNewestResultEvenWhenLargerThanLimit() {
        Prompt prompt = new Prompt(List.of(new UserMessage("질문"),
                assistant("t1"), tool("t1", "A", 200),
                assistant("t2"), tool("t2", "B", 5_000)));

        List<Message> messages = compactor.compact(prompt).getInstructions();

        assertThat(data(messages, 4)).hasSize(size(5_000));
        // 최신 결과가 한도를 다 써서 그보다 오래된 결과는 작아도 줄인다.
        assertThat(data(messages, 2)).startsWith("[이전 도구 결과를 줄임");
    }

    @Test
    void returnsSamePromptWhenNothingToCompactOrDisabled() {
        Prompt prompt = new Prompt(List.of(new UserMessage("질문"), assistant("t1"), tool("t1", "A", 5_000)));

        assertThat(compactor.compact(prompt)).isSameAs(prompt);
        Prompt big = new Prompt(List.of(new UserMessage("질문"), assistant("t1"), tool("t1", "A", 5_000), assistant("t2"),
                tool("t2", "B", 5_000)));
        assertThat(new ToolHistoryCompactor(new ResearchProperties.History(false, 1, 1)).compact(big)).isSameAs(big);
    }

    private static AssistantMessage assistant(String id) {
        return AssistantMessage.builder().content("")
                .toolCalls(List.of(new AssistantMessage.ToolCall(id, "function", "readBidDocument", "{}")))
                .build();
    }

    private static ToolResponseMessage tool(String id, String fill, int chars) {
        String data = json().replace("%s", fill.repeat(chars));
        return ToolResponseMessage.builder().responses(List.of(new ToolResponse(id, "readBidDocument", data))).build();
    }

    private static String json() {
        return "{\"status\":\"OK\",\"message\":\"m\",\"notice\":\"" + ToolResult.UNTRUSTED_NOTICE
                + "\",\"data\":{\"text\":\"%s\"}}";
    }

    private static int size(int chars) {
        return json().length() - "%s".length() + chars;
    }

    private static String data(List<Message> messages, int index) {
        return ((ToolResponseMessage) messages.get(index)).getResponses().get(0).responseData();
    }
}
