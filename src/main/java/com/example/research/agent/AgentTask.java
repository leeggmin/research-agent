package com.example.research.agent;

import java.util.function.Function;

import org.springframework.core.io.Resource;

import com.example.research.state.ResearchRunState;

/**
 * 에이전트가 수행할 작업 정의.
 *
 * @param systemPrompt 시스템 지침 템플릿
 * @param tools        실행 상태를 공유하는 {@code @Tool} 객체를 요청마다 새로 만드는 함수
 */
public record AgentTask(Resource systemPrompt, Function<ResearchRunState, Object> tools) {
}
