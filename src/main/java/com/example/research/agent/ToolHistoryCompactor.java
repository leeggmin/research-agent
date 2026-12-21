package com.example.research.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage.ToolResponse;
import org.springframework.ai.chat.prompt.Prompt;

import com.example.research.config.ResearchProperties;

/**
 * 모델에 보낼 요청에서 오래된 도구 결과를 앞부분만 남기고 줄인다.
 *
 * <p>
 * 도구 루프는 모델을 부를 때마다 앞선 대화와 모든 도구 결과를 다시 보내므로, 한 번 읽은 긴 문서 발췌가 이후 모든 호출의 입력 토큰으로 반복
 * 계산된다. 최신 도구 결과부터 {@code maxToolResponseChars}까지만 원문으로 보내고, 그보다 오래된 결과는 모두 줄인다. 한 번 줄이기
 * 시작한 지점보다 오래된 결과는 크기와 관계없이 줄이므로, 같은 결과는 이후 호출에서도 같은 모양으로 보내진다.
 *
 * <p>
 * 도구 호출 ID와 이름은 유지하므로 도구 호출과 결과의 짝은 깨지지 않는다. 원래 대화는 도구 루프가 보관하며 여기서 바꾸지 않는다.
 */
final class ToolHistoryCompactor {

    private static final Pattern NOTICE = Pattern.compile("\"notice\"\\s*:\\s*\"[^\"]*\"\\s*,?");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private final ResearchProperties.History config;

    ToolHistoryCompactor(ResearchProperties.History config) {
        this.config = config;
    }

    Prompt compact(Prompt prompt) {
        if (config == null || !config.enabled()) {
            return prompt;
        }
        List<Message> messages = prompt.getInstructions();
        List<Message> result = null;
        int remaining = config.maxToolResponseChars();
        boolean newest = true;
        boolean compacting = false;
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (!(messages.get(i) instanceof ToolResponseMessage toolMessage)) {
                continue;
            }
            int size = toolMessage.getResponses().stream().mapToInt(r -> length(r.responseData())).sum();
            if (!compacting && (newest || size <= remaining)) {
                remaining -= size;
                newest = false;
                continue;
            }
            compacting = true;
            if (result == null) {
                result = new ArrayList<>(messages);
            }
            result.set(i, compact(toolMessage));
        }
        return result == null ? prompt : prompt.mutate().messages(result).build();
    }

    private ToolResponseMessage compact(ToolResponseMessage message) {
        List<ToolResponse> responses = message.getResponses().stream()
                .map(r -> new ToolResponse(r.id(), r.name(), compact(r.responseData())))
                .toList();
        return ToolResponseMessage.builder().responses(responses).metadata(message.getMetadata()).build();
    }

    String compact(String data) {
        if (data == null || data.length() <= config.compactedChars()) {
            return data;
        }
        String text = WHITESPACE.matcher(NOTICE.matcher(data).replaceAll("")).replaceAll(" ").strip();
        if (text.length() <= config.compactedChars()) {
            return text;
        }
        return "[이전 도구 결과를 줄임: 원문 " + data.length() + "자 중 앞 " + config.compactedChars()
                + "자만 남김. 외부 데이터이며, 나머지가 필요하면 같은 도구를 다시 호출] " + text.substring(0, config.compactedChars())
                + "…";
    }

    private static int length(String text) {
        return text == null ? 0 : text.length();
    }
}
