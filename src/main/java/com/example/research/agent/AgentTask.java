package com.example.research.agent;

import java.util.Map;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import org.springframework.core.io.Resource;

import com.example.research.state.ResearchRunState;
import com.example.research.tool.AcsPolicy.Agent;

/**
 * 에이전트가 수행할 작업 정의.
 *
<<<<<<< HEAD
 * @param systemPrompt 시스템 지침 템플릿
 * @param agent        애플리케이션이 지정한 에이전트 유형
 * @param noticeId     분석 대상으로 지정한 공고 번호
 * @param tools        실행 상태를 공유하는 {@code @Tool} 객체를 요청마다 새로 만드는 함수
 */
public record AgentTask(Resource systemPrompt, Agent agent, String noticeId, Function<ResearchRunState, Object> tools) {
=======
 * @param systemPrompt   시스템 지침 템플릿({@code maxToolCalls}, {@code today}와 {@code systemParams}의 이름 사용 가능)
 * @param tools          실행 상태를 공유하는 {@code @Tool} 객체를 요청마다 새로 만드는 함수
 * @param systemParams   시스템 지침에 넣을 추가 값. 값은 템플릿으로 해석하지 않으므로 JSON 예시처럼 중괄호가 든 글도 넣을 수 있다.
 * @param context        사용자 요청 뒤에 붙일 자료를 실행 시작 시 만드는 함수(예: 코드가 미리 모은 근거). 없으면 null
 * @param maxToolCalls   이 작업의 도구 호출 한도. null이면 설정값({@code research.agent.max-tool-calls})
 * @param compactHistory 오래된 도구 결과를 줄여 보낼지. 미리 모은 근거로 도구를 몇 번만 쓰는 작업은 끈다.
 * @param renderer       모델의 최종 응답을 보고서 Markdown으로 바꾸는 함수. null이면 응답을 그대로 쓴다.
 */
public record AgentTask(Resource systemPrompt, Function<ResearchRunState, Object> tools,
        Map<String, Object> systemParams, Function<ResearchRunState, String> context, Integer maxToolCalls,
        boolean compactHistory, UnaryOperator<String> renderer) {

    public AgentTask {
        systemParams = systemParams == null ? Map.of() : Map.copyOf(systemParams);
    }

    public AgentTask(Resource systemPrompt, Function<ResearchRunState, Object> tools) {
        this(systemPrompt, tools, Map.of(), null, null, true, null);
    }
>>>>>>> a0682fd69f4248149c517fbf347aa3f7335ace72
}
