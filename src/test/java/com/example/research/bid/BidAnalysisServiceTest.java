package com.example.research.bid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ByteArrayResource;

import com.example.research.agent.AgentTask;
import com.example.research.agent.ResearchAgent;
import com.example.research.bid.NiaBidParser.BidDetail;
import com.example.research.dto.ResearchResponse;
import com.example.research.dto.RunMetrics;
import com.example.research.state.ResearchStatus;
import com.example.research.state.StopReason;
import com.example.research.tool.ToolExecutor;

class BidAnalysisServiceTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-10T00:00:00Z"), ZoneOffset.UTC);
    private final ResearchAgent agent = mock(ResearchAgent.class);
    private final BidDocumentService documents = mock(BidDocumentService.class);

    @TempDir
    Path outputDir;

    @Test
    void savesCompletedAnalysisWithNoticeHeaderButNotFailedOnes() {
        when(documents.detail(anyString())).thenAnswer(inv -> new BidDetail(inv.getArgument(0), "공고 " + inv.getArgument(0),
                LocalDate.of(2026, 12, 9), "재무관리팀", "https://nia/" + inv.getArgument(0), "본문", List.of()));
        when(agent.run(contains("bcIdx=102"), any(AgentTask.class))).thenReturn(response(ResearchStatus.COMPLETED));
        when(agent.run(contains("bcIdx=103"), any(AgentTask.class))).thenReturn(response(ResearchStatus.FAILED));
        BidAnalysisService service = service();

        service.analyze("102");
        service.analyze("103");

        assertThat(service.readAnalysis("102")).hasValueSatisfying(
                body -> assertThat(body).contains("> 공고: [공고 102](https://nia/102)", "# 분석 보고서"));
        assertThat(service.isAnalyzed("103")).isFalse();
        assertThat(service.listAnalyses()).extracting(BidAnalysisService.AnalysisFile::title).containsExactly("공고 102");
    }

    @Test
    void readAnalysisRejectsNonNumericIds() {
        assertThat(service().readAnalysis("../secret")).isEmpty();
        assertThat(service().readAnalysis("999")).isEmpty();
    }

    private BidAnalysisService service() {
        var properties = new NiaBidProperties(true, "0 30 9 * * *", "Asia/Seoul", "https://www.nia.or.kr", "78336", 30, 5,
                List.of("AI"), List.of(), Duration.ZERO, outputDir, 1_000_000, 100_000);
        return new BidAnalysisService(agent, documents, properties, clock, new ByteArrayResource("지침".getBytes()), mock(ToolExecutor.class));
    }

    private static ResearchResponse response(ResearchStatus status) {
        return new ResearchResponse("run", status, status == ResearchStatus.FAILED ? StopReason.ERROR : StopReason.FINISHED,
                "query", "# 분석 보고서", List.of(), List.of(), List.of(), new RunMetrics(1000, 3, 2, 0, 10, 10, 20),
                null, Instant.EPOCH);
    }
}
