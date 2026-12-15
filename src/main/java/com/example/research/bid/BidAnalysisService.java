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
import com.example.research.dto.ResearchResponse;
import com.example.research.state.ResearchStatus;
import com.example.research.state.Source;
import com.example.research.tool.AcsPolicy.Agent;
import com.example.research.tool.ToolExecutor;

/** 입찰공고 분석 실행과 보고서 저장·조회. */
@Service
public class BidAnalysisService {

    public record AnalysisFile(String bcIdx, String title, Instant analyzedAt) {
    }

    private static final Logger log = LoggerFactory.getLogger(BidAnalysisService.class);
    private static final Pattern REPORT_FILE = Pattern.compile("(\\d{1,10})\\.md");
    private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ResearchAgent agent;
    private final BidDocumentService documents;
    private final NiaBidProperties properties;
    private final Clock clock;
    private final ZoneId zone;
    private final Resource systemPrompt;
    private final ToolExecutor toolExecutor;

    public BidAnalysisService(ResearchAgent agent, BidDocumentService documents, NiaBidProperties properties,
            Clock clock, @Value("classpath:prompts/bid-analyst-system.st") Resource systemPrompt, ToolExecutor toolExecutor) {
        this.agent = agent;
        this.documents = documents;
        this.properties = properties;
        this.clock = clock;
        this.zone = ZoneId.of(properties.zone());
        this.systemPrompt = systemPrompt;
        this.toolExecutor = toolExecutor;
    }

    public ResearchResponse analyze(String bcIdx) {
        String id = BidDocumentService.requireBcIdx(bcIdx);
        AgentTask task = new AgentTask(systemPrompt, Agent.BID, id,
                state -> new BidTools(state, documents, clock, toolExecutor, id));
        ResearchResponse response = agent.run("NIA 입찰공고(bcIdx=" + id + ")를 분석해 보고서를 작성해 줘. "
                + "사업 내용과 입찰 참여에 필요한 요건을 빠짐없이 확인해 줘.", task);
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
        String url = NiaBidParser.viewUrl(properties.baseUrl(), properties.boardId(), bcIdx);
        String title = response.sources().stream()
                .filter(source -> source.type() == Source.SourceType.DOCUMENT && url.equals(source.url()))
                .map(Source::title)
                .filter(name -> name != null && !name.isBlank())
                .findFirst()
                .orElse(bcIdx);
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
