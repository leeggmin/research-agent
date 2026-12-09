package com.example.research.state;

public enum ResearchStatus {
    /** 예산 안에서 모델이 최종 보고서를 작성함 */
    COMPLETED,
    /** 호출 한도·시간 제한 도달로 확보한 정보만 반환함 */
    PARTIAL,
    /** 모델 호출 실패 등으로 조사를 수행하지 못함 */
    FAILED
}
