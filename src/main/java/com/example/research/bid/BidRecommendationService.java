package com.example.research.bid;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.example.research.agent.TooManyConcurrentRunsException;
import com.example.research.bid.BidMatcher.Match;
import com.example.research.bid.BidProfileStore.BidProfile;
import com.example.research.bid.FitAssessor.FitAssessment;
import com.example.research.bid.NiaBidParser.BidDetail;
import com.example.research.bid.NiaBidParser.BidNotice;
import com.example.research.bid.NiaBidParser.BidPage;
import com.example.research.dto.ResearchResponse;
import com.example.research.state.ResearchStatus;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * 관심 키워드에 맞는 마감 전 공고를 찾아(LLM 없음) 분석 에이전트로 분석하고, 적합도와 요약을 붙여 추천 목록을 만든다. 이미 분석한 공고는 다시
 * 분석하지 않고, 키워드가 바뀌면 적합도만 다시 판단한다.
 */
@Service
public class BidRecommendationService {

    public enum Status {
        /** 키워드는 맞지만 아직 분석·판단 전 */
        PENDING,
        READY,
        FAILED
    }

    /**
     * @param analysisPartial 분석 에이전트가 시간·호출 한도로 일부만 확인한 보고서를 바탕으로 판단했는지 여부
     */
    public record Recommendation(String bcIdx, String title, String url, LocalDate postedDate, LocalDateTime deadline,
            String budget, List<String> matchedKeywords, Status status, Integer fitScore, String fitReason,
            List<String> summary, boolean analysisPartial, String assessedProfile, String error, Instant updatedAt) {

        Recommendation withMatch(BidNotice notice, Match match) {
            return new Recommendation(bcIdx, notice.title(), notice.url(), notice.postedDate(), match.deadline(),
                    match.budget(), match.matched(), status, fitScore, fitReason, summary, analysisPartial,
                    assessedProfile, error, updatedAt);
        }

        boolean needsWork(BidProfile profile) {
            return status != Status.READY || !profile.fingerprint().equals(assessedProfile);
        }
    }

    public record Snapshot(Instant scannedAt, BidProfile profile, List<Recommendation> items) {
    }

    public record RecommendationView(boolean running, String progress, Instant lastRunAt, String lastError,
            Instant scannedAt, BidProfile profile, boolean scheduled, String cron, String zone,
            List<Recommendation> items) {
    }

    private static final Logger log = LoggerFactory.getLogger(BidRecommendationService.class);
    static final int MAX_SCAN_PAGES = 10;

    private final NiaBidClient client;
    private final BidDocumentService documents;
    private final BidAnalysisService analysis;
    private final FitAssessor assessor;
    private final BidProfileStore profiles;
    private final NiaBidProperties properties;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final ZoneId zone;
    private final ExecutorService executor;
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile String progress;
    private volatile Instant lastRunAt;
    private volatile String lastError;

    public BidRecommendationService(NiaBidClient client, BidDocumentService documents, BidAnalysisService analysis,
            FitAssessor assessor, BidProfileStore profiles, NiaBidProperties properties, JsonMapper jsonMapper,
            Clock clock, @Qualifier("researchAgentExecutor") ExecutorService executor) {
        this.client = client;
        this.documents = documents;
        this.analysis = analysis;
        this.assessor = assessor;
        this.profiles = profiles;
        this.properties = properties;
        // 저장 형식에 필드가 추가·삭제돼도 이전 추천 결과를 계속 읽을 수 있게 한다.
        this.jsonMapper = jsonMapper.rebuild()
                .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        this.clock = clock;
        this.zone = ZoneId.of(properties.zone());
        this.executor = executor;
    }

    /** 백그라운드로 추천을 실행한다. 이미 실행 중이면 false. */
    public boolean startAsync() {
        if (!running.compareAndSet(false, true)) {
            return false;
        }
        executor.submit(() -> {
            try {
                doRun();
            }
            finally {
                running.set(false);
            }
        });
        return true;
    }

    /** 현재 스레드에서 추천을 실행한다(예약 실행용). 이미 실행 중이면 아무것도 하지 않고 false. */
    public boolean runNow() {
        if (!running.compareAndSet(false, true)) {
            log.info("공고 추천이 이미 실행 중이어서 이번 실행은 건너뜁니다.");
            return false;
        }
        try {
            doRun();
            return true;
        }
        finally {
            running.set(false);
        }
    }

    public RecommendationView view() {
        Snapshot snapshot = loadSnapshot().orElse(null);
        LocalDateTime now = LocalDateTime.now(clock.withZone(zone));
        List<Recommendation> items = snapshot == null ? List.of() : snapshot.items().stream()
                .filter(r -> r.deadline() == null || r.deadline().isAfter(now))
                .sorted(ORDER)
                .toList();
        return new RecommendationView(running.get(), progress, lastRunAt, lastError,
                snapshot == null ? null : snapshot.scannedAt(), profiles.load(), properties.enabled(), properties.cron(),
                properties.zone(), items);
    }

    /** 판단 완료 → 적합도 높은 순 → 마감 임박 순. 판단 전·실패 공고는 뒤에 둔다. */
    static final Comparator<Recommendation> ORDER = Comparator
            .comparing((Recommendation r) -> r.status() == Status.READY ? 0 : r.status() == Status.PENDING ? 1 : 2)
            .thenComparing(r -> r.fitScore() == null ? 0 : -r.fitScore())
            .thenComparing(Recommendation::deadline, Comparator.nullsLast(Comparator.naturalOrder()));

    private void doRun() {
        lastError = null;
        try {
            BidProfile profile = profiles.load();
            progress = "공고 목록에서 키워드에 맞는 마감 전 공고를 찾는 중";
            Map<String, Recommendation> previous = new LinkedHashMap<>();
            loadSnapshot().ifPresent(s -> s.items().forEach(r -> previous.put(r.bcIdx(), r)));

            List<Recommendation> items = new ArrayList<>();
            for (Candidate c : scan(profile)) {
                Recommendation base = previous.getOrDefault(c.notice().bcIdx(), new Recommendation(c.notice().bcIdx(),
                        null, null, null, null, null, List.of(), Status.PENDING, null, null, List.of(), false, null, null,
                        null));
                items.add(base.withMatch(c.notice(), c.match()));
            }
            saveSnapshot(new Snapshot(clock.instant(), profile, items));

            List<Recommendation> targets = items.stream()
                    .filter(r -> r.needsWork(profile))
                    .sorted(Comparator.comparing(Recommendation::deadline, Comparator.nullsLast(Comparator.naturalOrder())))
                    .limit(Math.max(0, properties.maxPerRun()))
                    .toList();
            log.info("추천 후보 {}건, 이번 실행에서 분석·판단 {}건", items.size(), targets.size());
            for (int i = 0; i < targets.size(); i++) {
                Recommendation target = targets.get(i);
                progress = "분석 중 (" + (i + 1) + "/" + targets.size() + "): " + target.title();
                Recommendation updated;
                try {
                    updated = process(target, profile);
                }
                catch (TooManyConcurrentRunsException ex) {
                    log.warn("동시 실행 한도로 추천을 중단합니다. 남은 공고는 다음 실행에서 처리합니다.");
                    break;
                }
                replace(items, updated);
                saveSnapshot(new Snapshot(clock.instant(), profile, items));
            }
            lastRunAt = clock.instant();
        }
        catch (RuntimeException ex) {
            lastError = ex.getMessage();
            log.error("공고 추천 실행 실패", ex);
        }
        finally {
            progress = null;
        }
    }

    private Recommendation process(Recommendation r, BidProfile profile) {
        try {
            if (!analysis.isAnalyzed(r.bcIdx())) {
                ResearchResponse response = analysis.analyze(r.bcIdx());
                if (response.status() == ResearchStatus.FAILED) {
                    return failed(r, "공고 분석 실패: " + response.error());
                }
            }
            String report = analysis.readAnalysis(r.bcIdx())
                    .orElseThrow(() -> new IllegalStateException("저장된 분석 보고서가 없습니다."));
            boolean partial = report.contains("· 상태: " + ResearchStatus.PARTIAL + " ·");
            String overview = documents.detail(r.bcIdx()).bodyText();
            FitAssessment fit = assessor.assess(r.title(), report, overview, profile, r.matchedKeywords());
            return new Recommendation(r.bcIdx(), r.title(), r.url(), r.postedDate(), r.deadline(), r.budget(),
                    r.matchedKeywords(), Status.READY, fit.fitScore(), fit.reason(), fit.summary(), partial,
                    profile.fingerprint(), null, clock.instant());
        }
        catch (TooManyConcurrentRunsException ex) {
            throw ex;
        }
        catch (RuntimeException ex) {
            log.warn("공고 추천 처리 실패 bcIdx={}: {}", r.bcIdx(), ex.getMessage());
            return failed(r, ex.getMessage());
        }
    }

    private Recommendation failed(Recommendation r, String error) {
        return new Recommendation(r.bcIdx(), r.title(), r.url(), r.postedDate(), r.deadline(), r.budget(),
                r.matchedKeywords(), Status.FAILED, r.fitScore(), r.fitReason(), r.summary(), r.analysisPartial(),
                r.assessedProfile(), error, clock.instant());
    }

    record Candidate(BidNotice notice, Match match) {
    }

    /** 최근 scanDays일 안에 등록된 공고 중 키워드에 맞고 마감 전인 공고. */
    List<Candidate> scan(BidProfile profile) {
        LocalDate since = LocalDate.now(clock.withZone(zone)).minusDays(Math.max(0, properties.scanDays()));
        LocalDateTime now = LocalDateTime.now(clock.withZone(zone));
        List<Candidate> candidates = new ArrayList<>();
        boolean first = true;
        for (int page = 1; page <= MAX_SCAN_PAGES; page++) {
            BidPage result = client.list(page, null);
            boolean reachedOlder = false;
            for (BidNotice notice : result.notices()) {
                if (notice.postedDate() == null || notice.postedDate().isBefore(since)) {
                    reachedOlder = true;
                    continue;
                }
                if (BidMatcher.excludedByTitle(notice.title(), profile)) {
                    continue;
                }
                if (!first) {
                    pause();
                }
                first = false;
                BidDetail detail;
                try {
                    detail = documents.detail(notice.bcIdx());
                }
                catch (RuntimeException ex) {
                    log.warn("공고 상세 조회 실패 bcIdx={}: {}", notice.bcIdx(), ex.getMessage());
                    continue;
                }
                BidMatcher.match(detail, profile)
                        .filter(m -> m.deadline() == null || m.deadline().isAfter(now))
                        .ifPresent(m -> candidates.add(new Candidate(notice, m)));
            }
            if (reachedOlder || page >= result.totalPages()) {
                break;
            }
        }
        return candidates;
    }

    private void pause() {
        try {
            Thread.sleep(properties.requestInterval());
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("추천 실행이 중단되었습니다.", ex);
        }
    }

    private static void replace(List<Recommendation> items, Recommendation updated) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).bcIdx().equals(updated.bcIdx())) {
                items.set(i, updated);
                return;
            }
        }
    }

    Optional<Snapshot> loadSnapshot() {
        Path file = snapshotFile();
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(jsonMapper.readValue(file.toFile(), Snapshot.class));
        }
        catch (RuntimeException ex) {
            log.warn("추천 결과 파일을 읽을 수 없어 무시합니다: {}", file, ex);
            return Optional.empty();
        }
    }

    private synchronized void saveSnapshot(Snapshot snapshot) {
        Path file = snapshotFile();
        try {
            Files.createDirectories(file.getParent());
            Path temp = Files.createTempFile(file.getParent(), "recommendations", ".tmp");
            jsonMapper.writeValue(temp.toFile(), snapshot);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        catch (IOException ex) {
            throw new UncheckedIOException("추천 결과를 저장할 수 없습니다: " + file, ex);
        }
    }

    private Path snapshotFile() {
        return properties.outputDir().resolve("recommendations.json");
    }
}
