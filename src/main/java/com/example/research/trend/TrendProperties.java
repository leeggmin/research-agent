package com.example.research.trend;

import java.nio.file.Path;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 일일 기술 동향 조사 설정.
 *
 * @param enabled   예약 실행 사용 여부. 꺼도 {@code POST /api/trends/run}으로 수동 실행할 수 있다.
 * @param cron      Spring cron 식 (초 분 시 일 월 요일)
 * @param zone      cron과 보고서 날짜에 적용할 시간대
 * @param timeRange 웹 검색에 적용할 발행일 기준 기간 (day, week, month, year)
 * @param outputDir 보고서 저장 폴더. 상대 경로는 애플리케이션 실행 위치 기준
 */
@ConfigurationProperties(prefix = "research.trend")
public record TrendProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("0 0 9 * * *") String cron,
        @DefaultValue("Asia/Seoul") String zone,
        List<String> topics,
        @DefaultValue("day") String timeRange,
        @DefaultValue("reports/trends") Path outputDir) {

    public TrendProperties {
        topics = topics == null ? List.of() : topics.stream().map(String::strip).filter(t -> !t.isEmpty()).toList();
    }
}
