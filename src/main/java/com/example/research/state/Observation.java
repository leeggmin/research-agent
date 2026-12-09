package com.example.research.state;

/** 부분 결과 보고서 작성을 위해 보관하는 도구 실행 결과 요약. */
public record Observation(String tool, String title, String url, String excerpt) {
}
