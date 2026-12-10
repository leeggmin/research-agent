package com.example.research.bid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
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
import com.example.research.bid.NiaBidParser.BidNotice;
import com.example.research.bid.NiaBidParser.BidPage;
import com.example.research.dto.ResearchResponse;
import com.example.research.dto.RunMetrics;
import com.example.research.state.ResearchStatus;
import com.example.research.state.StopReason;

class BidAnalysisServiceTest {

    // 2026-12-10 09:00 (Asia/Seoul)
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-10T00:00:00Z"), ZoneOffset.UTC);
    private final ResearchAgent agent = mock(ResearchAgent.class);
    private final NiaBidClient client = mock(NiaBidClient.class);
    private final BidDocumentService documents = mock(BidDocumentService.class);

    @TempDir
    Path outputDir;

    @Test
    void analyzeNewProcessesRecentUnanalyzedNoticesOldestFirstWithinLimit() throws Exception {
        Files.writeString(outputDir.resolve("104.md"), "기존 분석");
        when(client.list(1, null)).thenReturn(new BidPage(1, 5, 50, List.of(
                notice("105", 10), notice("104", 10), notice("103", 9), notice("102", 9), notice("101", 8))));
        when(documents.detail(anyString())).thenAnswer(inv -> detail(inv.getArgument(0)));
        when(agent.run(contains("bcIdx=102"), any(AgentTask.class))).thenReturn(response(ResearchStatus.COMPLETED));
        when(agent.run(contains("bcIdx=103"), any(AgentTask.class))).thenReturn(response(ResearchStatus.FAILED));

        List<String> analyzed = service(2).analyzeNew();

        assertThat(analyzed).containsExactly("102");
        verify(agent, times(2)).run(anyString(), any(AgentTask.class));
        verify(agent, never()).run(contains("bcIdx=105"), any(AgentTask.class));
        verify(client, times(1)).list(eq(1), isNull());
        assertThat(Files.readString(outputDir.resolve("102.md"))).contains("> 공고: [공고 102]", "# 분석 보고서");
        // 실패한 분석은 저장하지 않아 다음 실행에서 다시 시도한다.
        assertThat(outputDir.resolve("103.md")).doesNotExist();
        assertThat(service(2).listAnalyses()).extracting(BidAnalysisService.AnalysisFile::title)
                .contains("공고 102");
    }

    @Test
    void readAnalysisRejectsNonNumericIds() {
        assertThat(service(1).readAnalysis("../secret")).isEmpty();
        assertThat(service(1).readAnalysis("999")).isEmpty();
    }

    private BidAnalysisService service(int maxPerRun) {
        var properties = new NiaBidProperties(true, "0 30 9 * * *", "Asia/Seoul", "https://www.nia.or.kr", "78336", 1,
                maxPerRun, outputDir, 1_000_000, 100_000);
        return new BidAnalysisService(agent, client, documents, properties, clock,
                new ByteArrayResource("지침".getBytes()));
    }

    private static BidNotice notice(String bcIdx, int day) {
        return new BidNotice(bcIdx, "공고 " + bcIdx, LocalDate.of(2026, 12, day), "재무관리팀", true, "https://nia/" + bcIdx);
    }

    private static BidDetail detail(String bcIdx) {
        return new BidDetail(bcIdx, "공고 " + bcIdx, LocalDate.of(2026, 12, 9), "재무관리팀", "https://nia/" + bcIdx, "본문",
                List.of());
    }

    private static ResearchResponse response(ResearchStatus status) {
        return new ResearchResponse("run", status, status == ResearchStatus.FAILED ? StopReason.ERROR : StopReason.FINISHED,
                "query", "# 분석 보고서", List.of(), List.of(), List.of(), new RunMetrics(1000, 3, 2, 0, 10, 10, 20),
                null, Instant.EPOCH);
    }
}
