package com.example.research.trend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import com.example.research.agent.ResearchAgent;
import com.example.research.dto.ResearchResponse;
import com.example.research.dto.RunMetrics;
import com.example.research.state.ResearchStatus;
import com.example.research.state.StopReason;
import com.example.research.trend.TrendReportService.TrendReportFile;
import com.example.research.trend.TrendReportService.TrendRunResult;

class TrendReportServiceTest {

    // 2026-12-10 09:00 (Asia/Seoul)
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-10T00:00:00Z"), ZoneOffset.UTC);
    private final ResearchAgent agent = mock(ResearchAgent.class);

    @TempDir
    Path tempDir;

    private Path outputDir() {
        return tempDir.resolve("trends");
    }

    @Test
    void runNowResearchesConfiguredTopicsAndSavesReportWithoutOverwriting() throws Exception {
        when(agent.research(anyString())).thenReturn(response("run-1", "# 오늘의 기술 동향"), response("run-2", "# 재실행"));
        TrendReportService service = service(List.of("AI 에이전트 프레임워크", "오픈소스 LLM"), "day");

        TrendRunResult first = service.runNow();
        TrendRunResult second = service.runNow();

        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        verify(agent, times(2)).research(query.capture());
        assertThat(query.getValue())
                .contains("2026-12-10 기준 최근 24시간", "1. AI 에이전트 프레임워크", "2. 오픈소스 LLM", "timeRange를 \"day\"");

        assertThat(first.fileName()).isEqualTo("2026-12-10-tech-trends.md");
        assertThat(second.fileName()).isEqualTo("2026-12-10-090000-tech-trends.md");
        assertThat(Files.readString(outputDir().resolve(first.fileName())))
                .contains("runId: run-1", "상태: COMPLETED", "# 오늘의 기술 동향");
        assertThat(service.list()).extracting(TrendReportFile::fileName)
                .containsExactlyInAnyOrder(first.fileName(), second.fileName());
        assertThat(service.read(second.fileName())).hasValueSatisfying(body -> assertThat(body).contains("# 재실행"));
    }

    @Test
    void readOnlyServesReportFilesInsideOutputDirectory() throws Exception {
        Files.createDirectories(outputDir());
        Files.writeString(outputDir().resolve("notes.md"), "private");
        Files.writeString(tempDir.resolve("2026-12-10-tech-trends.md"), "outside");
        TrendReportService service = service(List.of("주제"), "day");

        assertThat(service.read("notes.md")).isEmpty();
        assertThat(service.read("../2026-12-10-tech-trends.md")).isEmpty();
        assertThat(service.read("2026-12-10-tech-trends.md")).isEmpty();
        assertThat(service.list()).isEmpty();
    }

    @Test
    void rejectsInvalidConfiguration() {
        assertThatThrownBy(() -> service(List.of(), "day")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service(List.of("주제"), "24h")).isInstanceOf(IllegalStateException.class);
    }

    private TrendReportService service(List<String> topics, String timeRange) {
        var properties = new TrendProperties(true, "0 0 9 * * *", "Asia/Seoul", topics, timeRange, outputDir());
        return new TrendReportService(agent, properties, clock);
    }

    private static ResearchResponse response(String runId, String markdown) {
        return new ResearchResponse(runId, ResearchStatus.COMPLETED, StopReason.FINISHED, "query", markdown, List.of(),
                List.of(), List.of(), new RunMetrics(1000, 2, 1, 0, 10, 10, 20), null, Instant.EPOCH);
    }
}
