package com.example.research.agent;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.Ordered;

import com.example.research.state.ResearchRunState;

/**
 * ToolCallingAdvisor(HIGHEST_PRECEDENCE + 300)보다 뒤에 위치하여 도구 루프의 매 모델 호출마다 실행된다. 호출 전 시간·호출 한도를
 * 검사하고, 오래된 도구 결과를 줄여 보낸 뒤({@link ToolHistoryCompactor}), 모델 호출 횟수와 토큰 사용량을 기록한다.
 */
final class AgentGuardAdvisor implements CallAdvisor {

    static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 1000;

    private final ResearchRunState state;
    private final ToolHistoryCompactor compactor;

    AgentGuardAdvisor(ResearchRunState state, ToolHistoryCompactor compactor) {
        this.state = state;
        this.compactor = compactor;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        state.beforeModelCall();
        Prompt prompt = compactor.compact(request.prompt());
        if (prompt != request.prompt()) {
            request = request.mutate().prompt(prompt).build();
        }
        ChatClientResponse response = chain.nextCall(request);
        ChatResponse chatResponse = response.chatResponse();
        Usage usage = chatResponse != null && chatResponse.getMetadata() != null ? chatResponse.getMetadata().getUsage()
                : null;
        state.recordModelCall(usage);
        return response;
    }

    @Override
    public String getName() {
        return "researchAgentGuard";
    }

    @Override
    public int getOrder() {
        return ORDER;
    }
}
