package com.example.research.service;

import java.util.List;

/** 웹 검색 공급자 추상화. 공급자 교체 시 이 인터페이스의 구현만 바꾼다. */
public interface WebSearchService {

    record SearchHit(String title, String url, String snippet) {
    }

    List<SearchHit> search(String query, int maxResults);
}
