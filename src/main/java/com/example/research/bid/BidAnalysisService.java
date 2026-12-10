package com.example.research.bid;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import com.example.research.agent.AgentTask;
import com.example.research.agent.ResearchAgent;
import com.example.research.agent.TooManyConcurrentRunsException;
import com.example.research.bid.NiaBidParser.BidDetail;
import com.example.research.bid.NiaBidParser.BidNotice;
import com.example.research.bid.NiaBidParser.BidPage;
import com.example.research.dto.ResearchResponse;
import com.example.research.state.ResearchStatus;

/** 입찰공고 분석 실행, 보고서 저장·조회, 새 공고 자동 분석. */
@Service
public class BidAnalysisService {

    public record AnalysisFile(String bcIdx, String title, Instant analyzedAt) {
    }

    private static final Logger log = LoggerFactory.getLogger(BidAnalysisService.class);
    private static final Pattern REPORT_FILE = Pattern.compile("(\\d{1,10})\\.md");
    private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final int MAX_LIST_PAGES = 3;

    private final ResearchAgent agent;
    private final NiaBidClient client;
    private final BidDocumentService documents;
    private final NiaBidProperties properties;
    private final Clock clock;
    private final ZoneId zone;
    private final AgentTask task;

    public BidAnalysisService(ResearchAgent agent, NiaBidClient client, BidDocumentService documents,
            NiaBidProperties properties, Clock clock,
            @Value("classpath:prompts/bid-analyst-system.st") Resource systemPrompt) {
        this.agent = agent;
        this.client = client;
        this.documents = documents;
        this.properties = properties;
        this.clock = clock;
        this.zone = ZoneId.of(properties.zone());
        this.task = new AgentTask(systemPrompt, state -> new BidTools(state, documents, clock));
    }

    public ResearchResponse analyze(String bcIdx) {
        String id = BidDocumentService.requireBcIdx(bcIdx);
        ResearchResponse response = agent.run("NIA 입찰공고(bcIdx=" + id + ")를 분석해 보고서를 작성해 줘. "
                + "사업 내용과 입찰 참여에 필요한 요건을 빠짐없이 확인해 줘.", task);
        if (response.status() == ResearchStatus.FAILED) {
            // 실패한 결과는 저장하지 않아 다음 자동 분석에서 다시 시도되게 한다.
            log.warn("입찰공고 분석 실패 bcIdx={} runId={} error={}", id, response.runId(), response.error());
            return response;
        }
        save(id, response);
        return response;
    }

    /** 최근 등록된 공고 중 아직 분석하지 않은 공고를 오래된 순으로 최대 maxPerRun개 분석한다. */
    public List<String> analyzeNew() {
        LocalDate since = LocalDate.now(clock.withZone(zone)).minusDays(Math.max(0, properties.lookbackDays()));
        List<BidNotice> candidates = new ArrayList<>();
        for (int page = 1; page <= MAX_LIST_PAGES; page++) {
            BidPage result = client.list(page, null);
            boolean reachedOlder = false;
            for (BidNotice notice : result.notices()) {
                if (notice.postedDate() == null || notice.postedDate().isBefore(since)) {
                    reachedOlder = true;
                    continue;
                }
                if (!isAnalyzed(notice.bcIdx())) {
                    candidates.add(notice);
                }
            }
            if (reachedOlder || page >= result.totalPages()) {
                break;
            }
        }
        List<BidNotice> targets = candidates.reversed().stream().limit(Math.max(0, properties.maxPerRun())).toList();
        log.info("새 입찰공고 {}건 중 {}건 분석 (기준일 {} 이후)", candidates.size(), targets.size(), since);
        List<String> analyzed = new ArrayList<>();
        for (BidNotice notice : targets) {
            try {
                ResearchResponse response = analyze(notice.bcIdx());
                if (response.status() != ResearchStatus.FAILED) {
                    analyzed.add(notice.bcIdx());
                }
            }
            catch (TooManyConcurrentRunsException ex) {
                log.warn("동시 실행 한도로 자동 분석을 중단합니다. 남은 공고는 다음 실행에서 분석합니다.");
                break;
            }
            catch (RuntimeException ex) {
                log.error("입찰공고 자동 분석 실패 bcIdx={}", notice.bcIdx(), ex);
            }
        }
        return analyzed;
    }

    public boolean isAnalyzed(String bcIdx) {
        return Files.isRegularFile(reportPath(bcIdx));
    }

    public Optional<String> readAnalysis(String bcIdx) {
        if (bcIdx == null || !REPORT_FILE.matcher(bcIdx + ".md").matches()) {
            return Optional.empty();
        }
        Path file = reportPath(bcIdx);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readString(file, StandardCharsets.UTF_8));
        }
        catch (IOException ex) {
            throw new UncheckedIOException("분석 보고서를 읽을 수 없습니다: " + bcIdx, ex);
        }
    }

    public List<AnalysisFile> listAnalyses() {
        Path dir = properties.outputDir();
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(p -> REPORT_FILE.matcher(p.getFileName().toString()))
                    .filter(java.util.regex.Matcher::matches)
                    .map(m -> describe(m.group(1)))
                    .sorted(Comparator.comparing(AnalysisFile::analyzedAt).reversed())
                    .toList();
        }
        catch (IOException ex) {
            throw new UncheckedIOException("분석 보고서 목록을 읽을 수 없습니다.", ex);
        }
    }

    private void save(String bcIdx, ResearchResponse response) {
        String title = bcIdx;
        String url = NiaBidParser.viewUrl(properties.baseUrl(), properties.boardId(), bcIdx);
        try {
            BidDetail detail = documents.detail(bcIdx);
            title = detail.title();
            url = detail.url();
        }
        catch (RuntimeException ex) {
            log.debug("보고서 머리말용 공고 정보를 가져오지 못했습니다 bcIdx={}", bcIdx, ex);
        }
        var m = response.metrics();
        String header = """
                <!-- title: %s -->
                > 공고: [%s](%s)
                > 분석: %s (%s) · 상태: %s · runId: %s · 모델 호출 %d회 · 도구 호출 %d회 · 소요 %.0f초

                """.formatted(title.replace("--", "-"), title, url, ZonedDateTime.now(clock.withZone(zone)).format(DISPLAY_TIME),
                zone, response.status(), response.runId(), m.modelCalls(), m.toolCalls(), m.durationMs() / 1000.0);
        Path file = reportPath(bcIdx);
        try {
            Files.createDirectories(file.getParent());
            Path temp = Files.createTempFile(file.getParent(), bcIdx, ".tmp");
            Files.writeString(temp, header + response.reportMarkdown(), StandardCharsets.UTF_8);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        catch (IOException ex) {
            throw new UncheckedIOException("분석 보고서를 저장할 수 없습니다: " + file, ex);
        }
        log.info("입찰공고 분석 보고서 저장: {} ({})", file, response.status());
    }

    private AnalysisFile describe(String bcIdx) {
        Path file = reportPath(bcIdx);
        try (Stream<String> lines = Files.lines(file, StandardCharsets.UTF_8)) {
            String title = lines.findFirst()
                    .filter(l -> l.startsWith("<!-- title: ") && l.endsWith(" -->"))
                    .map(l -> l.substring(12, l.length() - 4))
                    .orElse(bcIdx);
            return new AnalysisFile(bcIdx, title, Files.getLastModifiedTime(file).toInstant());
        }
        catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private Path reportPath(String bcIdx) {
        return properties.outputDir().resolve(BidDocumentService.requireBcIdx(bcIdx) + ".md");
    }
}
