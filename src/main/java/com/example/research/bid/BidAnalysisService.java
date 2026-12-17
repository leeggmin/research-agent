package com.example.research.bid;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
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
import com.example.research.bid.NiaBidParser.BidDetail;
import com.example.research.dto.ResearchResponse;
import com.example.research.state.ResearchStatus;

/** 입찰공고 분석 실행과 보고서 저장·조회. */
@Service
public class BidAnalysisService {

    public record AnalysisFile(String bcIdx, String title, Instant analyzedAt) {
    }

    private static final Logger log = LoggerFactory.getLogger(BidAnalysisService.class);
    private static final Pattern REPORT_FILE = Pattern.compile("(\\d{1,10})\\.md");
    /** 미리 모은 근거에 없는 항목을 찾는 데 쓰는 도구 호출 한도. */
    static final int GAP_FILL_TOOL_CALLS = 3;
    private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ResearchAgent agent;
    private final BidDocumentService documents;
    private final NiaBidProperties properties;
    private final Clock clock;
    private final ZoneId zone;
    private final Resource systemPrompt;
    private final BidEvidenceCollector collector;

    public BidAnalysisService(ResearchAgent agent, BidDocumentService documents, NiaBidProperties properties,
            Clock clock, @Value("classpath:prompts/bid-analyst-system.st") Resource systemPrompt) {
        this.agent = agent;
        this.documents = documents;
        this.properties = properties;
        this.clock = clock;
        this.zone = ZoneId.of(properties.zone());
        this.systemPrompt = systemPrompt;
        this.collector = new BidEvidenceCollector(documents, clock);
    }

    /**
     * 코드가 공고 본문과 제안요청서의 필요한 장을 미리 모아 사용자 메시지로 보내고, 모델은 근거에 없는 항목만 도구로 찾은 뒤 정해진 JSON으로
     * 답한다. 도구를 몇 번만 쓰므로 도구 결과를 줄여 보내지 않는다. 보고서 Markdown은 {@link BidReport}가 만든다.
     */
    private AgentTask task(String bcIdx) {
        return new AgentTask(systemPrompt, state -> new BidTools(state, documents, clock),
                Map.of("reportSchema", BidReport.SCHEMA), state -> collector.collect(bcIdx, state), GAP_FILL_TOOL_CALLS,
                false, BidReport::toMarkdown);
    }

    public ResearchResponse analyze(String bcIdx) {
        String id = BidDocumentService.requireBcIdx(bcIdx);
        ResearchResponse response = agent.run("NIA 입찰공고(bcIdx=" + id + ")를 아래 근거로 분석해 줘. "
                + "사업 내용과 입찰 참여에 필요한 요건을 빠짐없이 확인해 줘.", task(id));
        if (response.status() == ResearchStatus.FAILED) {
            // 실패한 결과는 저장하지 않아 다음 추천 실행에서 다시 시도되게 한다.
            log.warn("입찰공고 분석 실패 bcIdx={} runId={} error={}", id, response.runId(), response.error());
            return response;
        }
        save(id, response);
        return response;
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
