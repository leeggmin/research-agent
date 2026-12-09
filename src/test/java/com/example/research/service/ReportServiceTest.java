package com.example.research.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.example.research.config.ResearchProperties;
import com.example.research.state.Observation;
import com.example.research.state.ResearchRunState;
import com.example.research.state.Source;

class ReportServiceTest {

    private final ReportService reportService = new ReportService();

    private ResearchRunState newState() {
        var budget = new ResearchProperties.Agent(12, 20, Duration.ofSeconds(120), Duration.ofSeconds(30), 4, 100);
        return new ResearchRunState("run-1", "Spring AI 조사", budget, Clock.systemUTC());
    }

    @Test
    void separatesCitationsThatWereNeverRead() {
        ResearchRunState state = newState();
        state.addSource(new Source("https://docs.spring.io/spring-ai/reference/", "Spring AI", Source.SourceType.WEB_PAGE,
                Instant.now()));
        // 검색 결과로만 본 URL은 검증된 출처가 아니다
        state.addObservation(new Observation("searchWeb", "LangChain4j", "https://docs.langchain4j.dev/", "요약"));

        String markdown = """
                # 보고서
                - Spring AI 근거: [문서](https://DOCS.spring.io/spring-ai/reference#intro).
                - LangChain4j 근거: https://docs.langchain4j.dev/.
                """;

        ReportService.FinalReport report = reportService.finalizeReport(state, markdown, null);

        assertThat(report.unverifiedCitations()).containsExactly("https://docs.langchain4j.dev/");
        assertThat(report.markdown())
                .contains("## 실제 조회한 출처 (자동 기록)")
                .contains("### 조회 기록이 없는 인용 URL");
    }

    @Test
    void partialReportListsCollectedInformationAndUnresolvedItems() {
        ResearchRunState state = newState();
        state.addObservation(new Observation("searchWeb", "Spring AI", "https://spring.io/projects/spring-ai", "요약 내용"));

        String markdown = reportService.buildPartialReport(state, "전체 실행 시간 제한에 도달했습니다.").markdown();

        assertThat(markdown)
                .contains("# 부분 조사 결과")
                .contains("전체 실행 시간 제한에 도달했습니다.")
                .contains("https://spring.io/projects/spring-ai")
                .contains("## 미확인 항목");
    }
}
