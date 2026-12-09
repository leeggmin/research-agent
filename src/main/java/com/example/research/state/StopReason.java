package com.example.research.state;

public enum StopReason {
    /** 모델이 스스로 조사를 종료하고 보고서를 작성함 */
    FINISHED,
    /** 도구 호출 한도 또는 도구 사용 시간 예산을 소진한 뒤 보고서를 작성함 */
    TOOL_BUDGET_EXHAUSTED,
    /** 모델 호출 한도에 도달함 */
    MODEL_CALL_LIMIT,
    /** 전체 실행 시간 제한에 도달함 */
    TIMEOUT,
    /** 예외로 중단됨 */
    ERROR
}
