package com.example.research.bid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.example.research.bid.BidProfileStore.BidProfile;
import com.example.research.bid.BidRecommendationService.Recommendation;
import com.example.research.bid.BidRecommendationService.Status;
import com.example.research.bid.FitAssessor.FitAssessment;
import com.example.research.bid.NiaBidParser.BidDetail;
import com.example.research.bid.NiaBidParser.BidNotice;
import com.example.research.bid.NiaBidParser.BidPage;
import com.example.research.dto.ResearchResponse;
import com.example.research.dto.RunMetrics;
import com.example.research.state.ResearchStatus;
import com.example.research.state.StopReason;

import tools.jackson.databind.json.JsonMapper;

class BidRecommendationServiceTest {

    // 2026-12-10 09:00 (Asia/Seoul)
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-10T00:00:00Z"), ZoneOffset.UTC);
    private final NiaBidClient client = mock(NiaBidClient.class);
    private final BidDocumentService documents = mock(BidDocumentService.class);
    private final BidAnalysisService analysis = mock(BidAnalysisService.class);
    private final FitAssessor assessor = mock(FitAssessor.class);

    @TempDir
    Path dir;

    @Test
    void recommendsOpenMatchingNoticesAndReusesExistingWork() {
        when(client.list(eq(1), isNull())).thenReturn(new BidPage(1, 5, 50, List.of(
                notice("1", "AI 민원 플랫폼 구축", 9),
                notice("2", "다기능복합기 임차", 8),
                notice("3", "청사 시설 관리", 7),
                notice("4", "웹 접근성 개선", 5),
                notice("5", "클라우드 전환 사업", 3),
                notice("6", "AI 학습 데이터", 1))));
        when(client.list(eq(2), isNull())).thenReturn(new BidPage(2, 5, 50, List.of(
                new BidNotice("7", "AI 옛 공고", LocalDate.of(2026, 10, 1), "재무관리팀", true, "https://nia/7"))));
        stubDetail("1", "AI 민원 플랫폼 구축", "", "2026/12/18 10:00");
        stubDetail("3", "청사 시설 관리", "\n3. 입찰참가자격\n클라우드 인증 필요", "2026/12/18 10:00");
        stubDetail("4", "웹 접근성 개선", "", "2026/12/09 10:00");
        stubDetail("5", "클라우드 전환 사업", "", "2026/12/15 10:00");
        stubDetail("6", "AI 학습 데이터", "", "2026/12/20 10:00");
        when(analysis.isAnalyzed("1")).thenReturn(false, true);
        when(analysis.isAnalyzed("5")).thenReturn(true);
        when(analysis.isAnalyzed("6")).thenReturn(false);
        when(analysis.analyze("1")).thenReturn(response(ResearchStatus.COMPLETED));
        when(analysis.analyze("6")).thenReturn(response(ResearchStatus.FAILED));
        when(analysis.readAnalysis(anyString())).thenReturn(Optional.of("# 보고서"));
        when(analysis.readAnalysis("5")).thenReturn(Optional.of("> 분석: 2026-12-09 · 상태: PARTIAL · runId: r\n# 부분 조사 결과"));
        when(assessor.assess(eq("AI 민원 플랫폼 구축"), anyString(), anyString(), any(), anyList()))
                .thenReturn(new FitAssessment(5, "AI 플랫폼이 핵심 과업", List.of("a", "b", "c")));
        when(assessor.assess(eq("클라우드 전환 사업"), anyString(), anyString(), any(), anyList()))
                .thenReturn(new FitAssessment(3, "일부 관련", List.of("a", "b", "c")));
        BidRecommendationService service = service();

        assertThat(service.runNow()).isTrue();

        List<Recommendation> items = service.view().items();
        assertThat(items).extracting(Recommendation::bcIdx).containsExactly("1", "5", "6");
        assertThat(items.get(0).status()).isEqualTo(Status.READY);
        assertThat(items.get(0).fitScore()).isEqualTo(5);
        assertThat(items.get(0).matchedKeywords()).containsExactly("AI", "플랫폼");
        assertThat(items.get(0).deadline()).isEqualTo(LocalDateTime.of(2026, 12, 18, 10, 0));
        assertThat(items.get(0).analysisPartial()).isFalse();
        assertThat(items.get(1).fitScore()).isEqualTo(3);
        assertThat(items.get(1).analysisPartial()).isTrue();
        assertThat(items.get(2).status()).isEqualTo(Status.FAILED);
        // 제목에 제외 키워드가 있으면 상세 페이지를 조회하지 않고, 30일보다 오래된 공고에서 탐색을 멈춘다.
        verify(documents, never()).detail("2");
        verify(documents, never()).detail("7");
        verify(analysis, never()).analyze("5");
        verify(assessor, never()).assess(eq("AI 학습 데이터"), anyString(), anyString(), any(), anyList());

        // 같은 키워드로 다시 실행하면 완료된 공고는 건너뛰고 실패한 공고만 다시 시도한다.
        service.runNow();
        verify(analysis, times(1)).analyze("1");
        verify(analysis, times(2)).analyze("6");
        verify(assessor, times(2)).assess(anyString(), anyString(), anyString(), any(), anyList());

        // 키워드가 바뀌면 분석은 재사용하고 적합도만 다시 판단한다.
        new BidProfileStore(properties(), JsonMapper.builder().build())
                .save(new BidProfile(List.of("AI", "플랫폼", "클라우드", "데이터"), List.of("임차")));
        service.runNow();
        verify(analysis, times(1)).analyze("1");
        verify(assessor, times(4)).assess(anyString(), anyString(), anyString(), any(), anyList());
    }

    @Test
    void readsSnapshotsSavedWithOlderFormat() throws Exception {
        java.nio.file.Files.writeString(dir.resolve("recommendations.json"), """
                {"scannedAt":"2026-12-10T00:00:00Z","profile":{"include":["AI"],"exclude":[]},
                 "items":[{"bcIdx":"1","title":"AI 사업","url":"https://nia/1","postedDate":"2026-12-09",
                   "deadline":"2026-12-18T10:00:00","matchedKeywords":["AI"],"status":"READY","fitScore":4,
                   "fitReason":"관련","summary":["a","b","c"],"removedField":"x"}]}""");

        List<Recommendation> items = service().view().items();

        assertThat(items).singleElement().satisfies(r -> {
            assertThat(r.fitScore()).isEqualTo(4);
            assertThat(r.analysisPartial()).isFalse();
        });
    }

    @Test
    void startAsyncRejectsOverlappingRuns() throws Exception {
        when(client.list(anyInt(), isNull())).thenAnswer(inv -> {
            Thread.sleep(300);
            return new BidPage(1, 1, 0, List.of());
        });
        BidRecommendationService service = service();

        assertThat(service.startAsync()).isTrue();
        assertThat(service.startAsync()).isFalse();
        assertThat(service.runNow()).isFalse();
        Thread.sleep(600);
        assertThat(service.view().running()).isFalse();
    }

    private BidRecommendationService service() {
        return new BidRecommendationService(client, documents, analysis, assessor,
                new BidProfileStore(properties(), JsonMapper.builder().build()), properties(), JsonMapper.builder().build(),
                clock, Executors.newVirtualThreadPerTaskExecutor());
    }

    private NiaBidProperties properties() {
        return new NiaBidProperties(true, "0 30 9 * * *", "Asia/Seoul", "https://www.nia.or.kr", "78336", 30, 5,
                List.of("AI", "플랫폼", "클라우드"), List.of("임차"), Duration.ZERO, dir, 1_000_000, 100_000);
    }

    private void stubDetail(String bcIdx, String title, String extra, String deadline) {
        String body = "1. 입찰개요\n○ | 공고명: | " + title + "\n○ | 사업금액: | 100,000,000원\n"
                + "2. 입찰(개찰) 일시 및 장소\n○ | 제안서ㆍ가격 전자입찰서 제출 마감일시: | " + deadline + extra;
        when(documents.detail(bcIdx)).thenReturn(
                new BidDetail(bcIdx, title, LocalDate.of(2026, 12, 1), "재무관리팀", "https://nia/" + bcIdx, body, List.of()));
    }

    private static BidNotice notice(String bcIdx, String title, int day) {
        return new BidNotice(bcIdx, title, LocalDate.of(2026, 12, day), "재무관리팀", true, "https://nia/" + bcIdx);
    }

    private static ResearchResponse response(ResearchStatus status) {
        return new ResearchResponse("run", status, status == ResearchStatus.FAILED ? StopReason.ERROR : StopReason.FINISHED,
                "query", "# 보고서", List.of(), List.of(), List.of(), new RunMetrics(1000, 3, 2, 0, 10, 10, 20),
                status == ResearchStatus.FAILED ? "모델 오류" : null, Instant.EPOCH);
    }
}
