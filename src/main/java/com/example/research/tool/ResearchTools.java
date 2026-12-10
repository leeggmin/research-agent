package com.example.research.tool;

import java.time.Clock;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.example.research.config.ResearchProperties;
import com.example.research.service.ExternalApiException;
import com.example.research.service.GitHubService;
import com.example.research.service.GitHubService.FileContent;
import com.example.research.service.GitHubService.RepositoryHit;
import com.example.research.service.WebPageReader;
import com.example.research.service.WebPageReader.PageContent;
import com.example.research.service.WebSearchService;
import com.example.research.service.WebSearchService.SearchHit;
import com.example.research.state.Observation;
import com.example.research.state.ResearchRunState;
import com.example.research.state.ResearchRunState.ToolBudgetDecision;
import com.example.research.state.Source;
import com.example.research.state.ToolCallRecord;
import com.example.research.state.ToolCallRecord.Outcome;

/**
 * 조사 에이전트가 사용하는 읽기 전용 도구. 실행 단위 상태({@link ResearchRunState})를 공유하므로 조사 요청마다 새로 생성한다.
 */
public class ResearchTools {

    private static final Logger log = LoggerFactory.getLogger(ResearchTools.class);
    private static final int EXCERPT_CHARS = 300;

    private final ResearchRunState state;
    private final WebSearchService webSearch;
    private final WebPageReader pageReader;
    private final GitHubService gitHub;
    private final ResearchProperties properties;
    private final Clock clock;

    public ResearchTools(ResearchRunState state, WebSearchService webSearch, WebPageReader pageReader,
            GitHubService gitHub, ResearchProperties properties, Clock clock) {
        this.state = state;
        this.webSearch = webSearch;
        this.pageReader = pageReader;
        this.gitHub = gitHub;
        this.properties = properties;
        this.clock = clock;
    }

    @Tool(name = "searchWeb", description = """
            웹에서 기술 정보를 검색한다. 제목, URL, 요약, 발행일(publishedDate, 알 수 없으면 null) 목록을 반환한다.
            최신 동향을 조사할 때는 timeRange로 발행일 기준 검색 기간을 제한한다.
            요약은 출처로 인용할 수 없으므로, 보고서에 사용할 내용은 readWebPage로 원문을 확인해야 한다.""")
    public ToolResult<List<SearchHit>> searchWeb(
            @ToolParam(description = "검색어. 기술 용어는 영어 키워드가 더 정확한 경우가 많다.") String query,
            @ToolParam(description = "발행일 기준 검색 기간: day(최근 24시간), week, month, year 중 하나. 기간 제한이 필요 없으면 생략",
                    required = false) String timeRange) {
        String input = timeRange == null || timeRange.isBlank() ? query : query + " [" + timeRange + "]";
        return execute("searchWeb", input, () -> {
            List<SearchHit> hits = webSearch.search(query, properties.webSearch().maxResults(), timeRange);
            hits.forEach(hit -> state.addObservation(
                    new Observation("searchWeb", hit.title(), hit.url(), excerpt(hit.snippet()))));
            return hits;
        }, hits -> hits.size() + "건");
    }

    @Tool(name = "readWebPage", description = """
            공개 웹 문서(공식 문서, 블로그 등)를 조회하여 제목과 본문 일부를 반환한다.
            HTTP(S) 공개 주소만 허용되며 내부망 주소는 차단된다. 조회에 성공한 URL만 보고서의 출처로 인용할 수 있다.""")
    public ToolResult<PageContent> readWebPage(
            @ToolParam(description = "조회할 문서의 전체 URL (http 또는 https)") String url) {
        return execute("readWebPage", url, () -> {
            PageContent page = pageReader.read(url);
            state.addSource(new Source(page.finalUrl(), page.title(), Source.SourceType.WEB_PAGE, clock.instant()));
            state.addObservation(new Observation("readWebPage", page.title(), page.requestedUrl(), excerpt(page.text())));
            return page;
        }, page -> page.text().length() + "자" + (page.truncated() ? " (잘림)" : ""));
    }

    @Tool(name = "searchGitHub", description = """
            GitHub 공개 저장소를 검색한다. 저장소명(owner/name), URL, 설명, 스타 수, 주 언어를 반환한다.
            GitHub 검색 문법(예: 'spring-ai language:java', 'org:spring-projects')을 사용할 수 있다.""")
    public ToolResult<List<RepositoryHit>> searchGitHub(
            @ToolParam(description = "GitHub 저장소 검색어") String query) {
        return execute("searchGitHub", query, () -> {
            List<RepositoryHit> hits = gitHub.searchRepositories(query);
            hits.forEach(hit -> state.addObservation(
                    new Observation("searchGitHub", hit.fullName(), hit.url(), excerpt(hit.description()))));
            return hits;
        }, hits -> hits.size() + "건");
    }

    @Tool(name = "readGitHubFile", description = """
            GitHub 공개 저장소의 파일 내용을 조회한다. README.md, 빌드 파일, 소스 코드 확인에 사용한다.
            디렉터리 경로를 주면 파일 목록(JSON)을 반환한다.""")
    public ToolResult<FileContent> readGitHubFile(
            @ToolParam(description = "저장소 (owner/name 형식, 예: spring-projects/spring-ai)") String repository,
            @ToolParam(description = "저장소 루트 기준 파일 경로 (예: README.md)") String path,
            @ToolParam(description = "브랜치, 태그 또는 커밋 SHA. 생략 시 기본 브랜치", required = false) String ref) {
        return execute("readGitHubFile", repository + ":" + path + (ref == null ? "" : "@" + ref), () -> {
            FileContent file = gitHub.readFile(repository, path, ref);
            String title = file.repository() + "/" + file.path();
            state.addSource(new Source(file.htmlUrl(), title, Source.SourceType.GITHUB_FILE, clock.instant()));
            state.addObservation(new Observation("readGitHubFile", title, file.htmlUrl(), excerpt(file.content())));
            return file;
        }, file -> file.content().length() + "자" + (file.truncated() ? " (잘림)" : ""));
    }

    private <T> ToolResult<T> execute(String tool, String input, Supplier<T> action, Function<T, String> summary) {
        String safeInput = abbreviate(input, 200);
        ToolBudgetDecision decision = state.tryAcquireToolCall();
        if (decision != ToolBudgetDecision.GRANTED) {
            String message = rejectionMessage(decision);
            state.recordToolCall(new ToolCallRecord(tool, safeInput, Outcome.REJECTED, 0, message));
            log.info("[{}] 도구 거절 {} ({})", state.runId(), tool, decision);
            return ToolResult.budgetExhausted(message);
        }

        long start = System.nanoTime();
        try {
            T data = action.get();
            long elapsed = elapsedMillis(start);
            String resultSummary = summary.apply(data);
            state.recordToolCall(new ToolCallRecord(tool, safeInput, Outcome.SUCCESS, elapsed, resultSummary));
            log.info("[{}] 도구 성공 {} input='{}' {}ms {}", state.runId(), tool, safeInput, elapsed, resultSummary);
            int remaining = Math.max(0, state.maxToolCalls() - state.toolCalls());
            return ToolResult.ok(data, "남은 도구 호출 가능 횟수: " + remaining + "회");
        }
        catch (RuntimeException ex) {
            long elapsed = elapsedMillis(start);
            String message = ex instanceof ExternalApiException ? ex.getMessage()
                    : "도구 실행 중 예기치 못한 오류가 발생했습니다 (" + ex.getClass().getSimpleName() + ")";
            state.recordToolCall(new ToolCallRecord(tool, safeInput, Outcome.ERROR, elapsed, message));
            if (ex instanceof ExternalApiException) {
                log.warn("[{}] 도구 실패 {} input='{}' {}ms: {}", state.runId(), tool, safeInput, elapsed, message);
            }
            else {
                log.error("[{}] 도구 오류 {} input='{}' {}ms", state.runId(), tool, safeInput, elapsed, ex);
            }
            return ToolResult.error(message + " 다른 검색어나 다른 출처를 시도하거나, 확인하지 못한 항목으로 기록하세요.");
        }
    }

    private String rejectionMessage(ToolBudgetDecision decision) {
        String instruction = " 더 이상 도구를 호출하지 말고 지금까지 확보한 정보로 최종 보고서를 작성하세요. "
                + "확인하지 못한 항목은 '미확인'으로 명시하세요.";
        return switch (decision) {
            case CALL_LIMIT_REACHED -> "도구 호출 한도(" + state.maxToolCalls() + "회)에 도달했습니다." + instruction;
            case TIME_BUDGET_EXHAUSTED -> "조사에 할당된 시간을 모두 사용했습니다." + instruction;
            case CANCELLED -> "실행이 중단되었습니다.";
            case GRANTED -> throw new IllegalStateException();
        };
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private static String excerpt(String text) {
        if (text == null) {
            return null;
        }
        return abbreviate(text.replaceAll("\\s+", " ").strip(), EXCERPT_CHARS);
    }

    private static String abbreviate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
