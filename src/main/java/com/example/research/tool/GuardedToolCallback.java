package com.example.research.tool;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

import com.example.research.state.AgentLimitExceededException;
import com.example.research.state.ResearchRunState;
import com.example.research.state.ToolCallRecord;
import com.example.research.state.ToolCallRecord.Outcome;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * 모델이 보낸 도구 인자를 입력 스키마에 맞게 보정하고, 그래도 인자를 처리하지 못하면 실행 기록에 남긴 뒤 모델이 고칠 수 있는 안내를
 * 돌려준다.
 *
 * <p>
 * 모델에 따라 목록 인자를 쉼표로 묶은 문자열로 보내기도 하고 JSON 배열로 보내기도 한다. 이전에는 형식이 다르면 Jackson 변환 오류 원문이
 * 그대로 모델에 전달되고 실행 기록에도 남지 않아, 모델이 해당 도구를 포기하고 다른 방법으로 우회했다. 스키마가 배열인 인자에 문자열이 오면
 * 쉼표로 나누고, 문자열인 인자에 배열이 오면 쉼표로 잇는다.
 */
public final class GuardedToolCallback implements ToolCallback {

    private static final Logger log = LoggerFactory.getLogger(GuardedToolCallback.class);
    private static final Pattern LIST_SEPARATOR = Pattern.compile("[,，]");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ToolCallback delegate;
    private final ResearchRunState state;
    private final Map<String, String> propertyTypes;

    GuardedToolCallback(ToolCallback delegate, ResearchRunState state) {
        this.delegate = delegate;
        this.state = state;
        this.propertyTypes = propertyTypes(delegate.getToolDefinition().inputSchema());
    }

    /** {@code @Tool} 메서드를 가진 객체의 도구들을 감싼다. */
    public static ToolCallback[] wrap(ResearchRunState state, Object toolObject) {
        return Arrays.stream(ToolCallbacks.from(toolObject))
                .map(callback -> new GuardedToolCallback(callback, state))
                .toArray(ToolCallback[]::new);
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return delegate.getToolDefinition();
    }

    @Override
    public ToolMetadata getToolMetadata() {
        return delegate.getToolMetadata();
    }

    @Override
    public String call(String toolInput) {
        return call(toolInput, null);
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
        String input = normalize(toolInput);
        try {
            return toolContext == null ? delegate.call(input) : delegate.call(input, toolContext);
        }
        catch (RuntimeException ex) {
            if (isLimit(ex)) {
                throw ex;
            }
            String tool = getToolDefinition().name();
            String detail = rootMessage(ex);
            // 도구 본문은 ToolExecutor가 오류를 결과로 바꾸므로, 여기까지 오는 예외는 인자 변환 단계의 오류다. 예산은 쓰지 않는다.
            state.recordToolCall(new ToolCallRecord(tool, abbreviate(toolInput, 200), Outcome.ERROR, 0,
                    "인자 오류: " + abbreviate(detail, 150)));
            log.warn("[{}] 도구 인자 오류 {} input='{}': {}", state.runId(), tool, abbreviate(toolInput, 200), detail);
            return JSON.writeValueAsString(ToolResult.error("도구 인자를 처리할 수 없습니다. 인자 형식에 맞게 다시 호출하세요: "
                    + describeArguments() + "."));
        }
    }

    String normalize(String toolInput) {
        if (toolInput == null || propertyTypes.isEmpty()) {
            return toolInput;
        }
        try {
            if (!(JSON.readTree(toolInput) instanceof ObjectNode args)) {
                return toolInput;
            }
            boolean changed = false;
            for (Map.Entry<String, String> property : propertyTypes.entrySet()) {
                JsonNode value = args.get(property.getKey());
                if (value == null) {
                    continue;
                }
                if (property.getValue().equals("array") && value.isString()) {
                    ArrayNode list = args.putArray(property.getKey());
                    LIST_SEPARATOR.splitAsStream(value.asString()).map(String::strip).filter(s -> !s.isEmpty())
                            .forEach(list::add);
                    changed = true;
                }
                else if (property.getValue().equals("string") && value.isArray()) {
                    List<String> parts = new ArrayList<>();
                    value.forEach(item -> parts.add(item.asString().strip()));
                    args.put(property.getKey(), String.join(", ", parts));
                    changed = true;
                }
            }
            return changed ? JSON.writeValueAsString(args) : toolInput;
        }
        catch (RuntimeException ex) {
            // 형식이 잘못된 JSON은 그대로 넘겨, 원래 도구의 오류 처리와 위의 안내 메시지를 따르게 한다.
            return toolInput;
        }
    }

    private String describeArguments() {
        List<String> parts = new ArrayList<>();
        propertyTypes.forEach((name, type) -> parts.add(name + "(" + (type.equals("array") ? "문자열 배열" : type) + ")"));
        return String.join(", ", parts);
    }

    private static Map<String, String> propertyTypes(String schema) {
        Map<String, String> types = new LinkedHashMap<>();
        try {
            JsonNode properties = JSON.readTree(schema).path("properties");
            for (Map.Entry<String, JsonNode> property : properties.properties()) {
                String type = property.getValue().path("type").asString("");
                if (!type.isEmpty()) {
                    types.put(property.getKey(), type);
                }
            }
        }
        catch (RuntimeException ex) {
            log.debug("도구 입력 스키마를 해석하지 못해 인자 보정을 생략합니다", ex);
        }
        return Map.copyOf(types);
    }

    private static boolean isLimit(Throwable throwable) {
        for (Throwable t = throwable; t != null; t = t.getCause()) {
            if (t instanceof AgentLimitExceededException) {
                return true;
            }
        }
        return false;
    }

    private static String rootMessage(Throwable throwable) {
        Throwable root = throwable;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage();
        return root.getClass().getSimpleName() + (message == null ? "" : ": " + message.lines().findFirst().orElse(""));
    }

    private static String abbreviate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
