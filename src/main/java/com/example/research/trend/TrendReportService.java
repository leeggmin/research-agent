package com.example.research.trend;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.example.research.agent.ResearchAgent;
import com.example.research.dto.ResearchResponse;
import com.example.research.service.TavilyWebSearchService;
import com.example.research.state.ResearchStatus;

/** 설정된 주제로 최신 기술 동향을 조사하고 보고서를 Markdown 파일로 저장한다. */
@Service
public class TrendReportService {

    public record TrendRunResult(String runId, ResearchStatus status, String fileName) {
    }

    public record TrendReportFile(String fileName, Instant createdAt, long sizeBytes) {
    }

    private static final Logger log = LoggerFactory.getLogger(TrendReportService.class);
    private static final String SUFFIX = "-tech-trends.md";
    private static final Pattern REPORT_FILE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}(-\\d{6})?" + Pattern.quote(SUFFIX));
    private static final DateTimeFormatter TIME_SUFFIX = DateTimeFormatter.ofPattern("HHmmss");
    private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Map<String, String> RANGE_LABELS = Map.of(
            "day", "24시간", "week", "1주일", "month", "1개월", "year", "1년");

    private final ResearchAgent agent;
    private final TrendProperties properties;
    private final Clock clock;
    private final ZoneId zone;

    public TrendReportService(ResearchAgent agent, TrendProperties properties, Clock clock) {
        if (properties.topics().isEmpty()) {
            throw new IllegalStateException("research.trend.topics에 조사 주제를 1개 이상 설정해야 합니다.");
        }
        if (!TavilyWebSearchService.TIME_RANGES.contains(properties.timeRange())) {
            throw new IllegalStateException("research.trend.time-range는 day, week, month, year 중 하나여야 합니다.");
        }
        this.agent = agent;
        this.properties = properties;
        this.clock = clock;
        this.zone = ZoneId.of(properties.zone());
    }

    public TrendRunResult runNow() {
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(zone));
        log.info("기술 동향 조사 시작 (주제 {}개, 기간 {})", properties.topics().size(), properties.timeRange());
        ResearchResponse response = agent.research(buildQuery(now.toLocalDate()));
        Path file = save(now, response);
        log.info("기술 동향 보고서 저장: {} (runId={}, status={})", file, response.runId(), response.status());
        return new TrendRunResult(response.runId(), response.status(), file.getFileName().toString());
    }

    String buildQuery(LocalDate date) {
        String range = properties.timeRange();
        String topics = IntStream.range(0, properties.topics().size())
                .mapToObj(i -> (i + 1) + ". " + properties.topics().get(i))
                .collect(Collectors.joining("\n"));
        return """
                %s 기준 최근 %s 동안의 기술 동향을 조사해 일일 기술 동향 보고서를 작성해 줘.

                조사 주제:
                %s

                조사 방법:
                - searchWeb을 호출할 때 timeRange를 "%s"로 지정해 최근 자료만 검색하고, 결과의 publishedDate로 발행일을 확인해.
                - 주제마다 새 릴리스, 주요 발표, 주목할 오픈소스 프로젝트를 찾고, 보고서에 넣을 핵심 항목은 readWebPage나 readGitHubFile로 원문을 확인해.
                - 조사 기간에 해당하는 새 소식을 찾지 못한 주제는 '새 소식 없음'으로 적어.

                보고서 형식: 제목, 오늘의 요약(3줄 이내), 주제별 동향(항목마다 발행일과 근거 URL), 미확인 항목.
                """.formatted(date, RANGE_LABELS.get(range), topics, range);
    }

    public List<TrendReportFile> list() {
        Path dir = properties.outputDir();
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(p -> REPORT_FILE.matcher(p.getFileName().toString()).matches())
                    .map(TrendReportService::describe)
                    .sorted(Comparator.comparing(TrendReportFile::createdAt).reversed())
                    .toList();
        }
        catch (IOException ex) {
            throw new UncheckedIOException("보고서 목록을 읽을 수 없습니다.", ex);
        }
    }

    public Optional<String> read(String fileName) {
        // 정해진 파일명 형식만 허용하므로 경로 구분자나 '..'로 저장 폴더 밖을 읽을 수 없다.
        if (fileName == null || !REPORT_FILE.matcher(fileName).matches()) {
            return Optional.empty();
        }
        Path file = properties.outputDir().resolve(fileName);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readString(file, StandardCharsets.UTF_8));
        }
        catch (IOException ex) {
            throw new UncheckedIOException("보고서를 읽을 수 없습니다: " + fileName, ex);
        }
    }

    private Path save(ZonedDateTime now, ResearchResponse response) {
        Path dir = properties.outputDir();
        String date = now.toLocalDate().toString();
        Path file = dir.resolve(date + SUFFIX);
        if (Files.exists(file)) {
            // 같은 날 수동으로 다시 실행하면 이전 보고서를 덮어쓰지 않는다.
            file = dir.resolve(date + "-" + now.format(TIME_SUFFIX) + SUFFIX);
        }
        var m = response.metrics();
        String header = "> 생성: %s (%s) · 상태: %s · 종료 사유: %s · runId: %s · 모델 호출 %d회 · 도구 호출 %d회 · 소요 %.0f초%n%n"
                .formatted(now.format(DISPLAY_TIME), zone, response.status(), response.stopReason(), response.runId(),
                        m.modelCalls(), m.toolCalls(), m.durationMs() / 1000.0);
        try {
            Files.createDirectories(dir);
            Files.writeString(file, header + response.reportMarkdown(), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        }
        catch (IOException ex) {
            throw new UncheckedIOException("보고서를 저장할 수 없습니다: " + file, ex);
        }
        return file;
    }

    private static TrendReportFile describe(Path file) {
        try {
            return new TrendReportFile(file.getFileName().toString(), Files.getLastModifiedTime(file).toInstant(),
                    Files.size(file));
        }
        catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
