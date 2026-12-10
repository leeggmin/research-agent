package com.example.research.state;

import java.time.Instant;

/** 에이전트가 실제로 조회에 성공한 출처. 검색 결과 요약만 본 URL은 포함하지 않는다. */
public record Source(String url, String title, SourceType type, Instant retrievedAt) {

    public enum SourceType {
        WEB_PAGE,
        GITHUB_FILE,
        /** 게시글 본문이나 첨부 문서 */
        DOCUMENT
    }
}
