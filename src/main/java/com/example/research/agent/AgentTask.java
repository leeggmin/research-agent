package com.example.research.agent;

import java.util.function.Function;

import org.springframework.core.io.Resource;

import com.example.research.state.ResearchRunState;
import com.example.research.tool.AcsPolicy.Agent;

/**
 * 에이전트가 수행할 작업 정의.
 *
 * @param systemPrompt 시스템 지침 템플릿
 * @param agent        애플리케이션이 지정한 에이전트 유형
 * @param noticeId     분석 대상으로 지정한 공고 번호
 * @param tools        실행 상태를 공유하는 {@code @Tool} 객체를 요청마다 새로 만드는 함수
 */
public record AgentTask(Resource systemPrompt, Agent agent, String noticeId, Function<ResearchRunState, Object> tools) {
}
