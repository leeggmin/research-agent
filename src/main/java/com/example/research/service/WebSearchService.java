package com.example.research.service;

import java.util.List;

/** 웹 검색 공급자 추상화. 공급자 교체 시 이 인터페이스의 구현만 바꾼다. */
public interface WebSearchService {

    /** @param publishedDate 공급자가 추정한 발행일. 알 수 없으면 null */
    record SearchHit(String title, String url, String snippet, String publishedDate) {
    }

    /**
     * @param timeRange 발행일 기준 검색 기간(day, week, month, year). null이면 기간 제한 없음
     */
    List<SearchHit> search(String query, int maxResults, String timeRange);
}
