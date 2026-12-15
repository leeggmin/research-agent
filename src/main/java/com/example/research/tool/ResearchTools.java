package com.example.research.tool;

import java.time.Clock;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.example.research.config.ResearchProperties;
import com.example.research.service.GitHubService;
import com.example.research.service.GitHubService.FileContent;
import com.example.research.service.GitHubService.RepositoryHit;
import com.example.research.service.WebPageReader;
import com.example.research.service.WebPageReader.PageContent;
import com.example.research.service.WebSearchService;
import com.example.research.service.WebSearchService.SearchHit;
import com.example.research.state.Observation;
import com.example.research.state.ResearchRunState;
import com.example.research.state.Source;
import com.example.research.tool.AcsPolicy.Agent;
import com.example.research.tool.ToolExecutor.Output;

/**
 * 조사 에이전트가 사용하는 읽기 전용 도구. 실행 단위 상태({@link ResearchRunState})를 공유하므로 조사 요청마다 새로 생성한다.
 */
public class ResearchTools {

    private static final int EXCERPT_CHARS = 300;

    private final ResearchRunState state;
    private final WebSearchService webSearch;
    private final WebPageReader pageReader;
    private final GitHubService gitHub;
    private final ResearchProperties properties;
    private final Clock clock;
    private final ToolExecutor toolExecutor;

    private record WebSearchArguments(String query, String timeRange) {
    }

    private record UrlArguments(String url) {
    }

    private record QueryArguments(String query) {
    }

    private record GitHubFileArguments(String repository, String path, String ref) {
    }

    public ResearchTools(ResearchRunState state, WebSearchService webSearch, WebPageReader pageReader,
            GitHubService gitHub, ResearchProperties properties, Clock clock, ToolExecutor toolExecutor) {
        this.state = state;
        this.webSearch = webSearch;
        this.pageReader = pageReader;
        this.gitHub = gitHub;
        this.properties = properties;
        this.clock = clock;
        this.toolExecutor = toolExecutor;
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
        return execute("searchWeb", new WebSearchArguments(query, timeRange), input, () -> {
            List<SearchHit> hits = webSearch.search(query, properties.webSearch().maxResults(), timeRange);
            return new Output<>(hits, List.of(), hits.stream()
                    .map(hit -> new Observation("searchWeb", hit.title(), hit.url(), excerpt(hit.snippet())))
                    .toList());
        }, hits -> hits.size() + "건");
    }

    @Tool(name = "readWebPage", description = """
            공개 웹 문서(공식 문서, 블로그 등)를 조회하여 제목과 본문 일부를 반환한다.
            HTTP(S) 공개 주소만 허용되며 내부망 주소는 차단된다. 조회에 성공한 URL만 보고서의 출처로 인용할 수 있다.""")
    public ToolResult<PageContent> readWebPage(
            @ToolParam(description = "조회할 문서의 전체 URL (http 또는 https)") String url) {
        return execute("readWebPage", new UrlArguments(url), url, () -> {
            PageContent page = pageReader.read(url);
            Source source = new Source(page.finalUrl(), page.title(), Source.SourceType.WEB_PAGE, clock.instant());
            Observation observation = new Observation("readWebPage", page.title(), page.requestedUrl(), excerpt(page.text()));
            return new Output<>(page, List.of(source), List.of(observation));
        }, page -> page.text().length() + "자" + (page.truncated() ? " (잘림)" : ""));
    }

    @Tool(name = "searchGitHub", description = """
            GitHub 공개 저장소를 검색한다. 저장소명(owner/name), URL, 설명, 스타 수, 주 언어를 반환한다.
            GitHub 검색 문법(예: 'spring-ai language:java', 'org:spring-projects')을 사용할 수 있다.""")
    public ToolResult<List<RepositoryHit>> searchGitHub(
            @ToolParam(description = "GitHub 저장소 검색어") String query) {
        return execute("searchGitHub", new QueryArguments(query), query, () -> {
            List<RepositoryHit> hits = gitHub.searchRepositories(query);
            return new Output<>(hits, List.of(), hits.stream()
                    .map(hit -> new Observation("searchGitHub", hit.fullName(), hit.url(), excerpt(hit.description())))
                    .toList());
        }, hits -> hits.size() + "건");
    }

    @Tool(name = "readGitHubFile", description = """
            GitHub 공개 저장소의 파일 내용을 조회한다. README.md, 빌드 파일, 소스 코드 확인에 사용한다.
            디렉터리 경로를 주면 파일 목록(JSON)을 반환한다.""")
    public ToolResult<FileContent> readGitHubFile(
            @ToolParam(description = "저장소 (owner/name 형식, 예: spring-projects/spring-ai)") String repository,
            @ToolParam(description = "저장소 루트 기준 파일 경로 (예: README.md)") String path,
            @ToolParam(description = "브랜치, 태그 또는 커밋 SHA. 생략 시 기본 브랜치", required = false) String ref) {
        return execute("readGitHubFile", new GitHubFileArguments(repository, path, ref),
                repository + ":" + path + (ref == null ? "" : "@" + ref), () -> {
            FileContent file = gitHub.readFile(repository, path, ref);
            String title = file.repository() + "/" + file.path();
            Source source = new Source(file.htmlUrl(), title, Source.SourceType.GITHUB_FILE, clock.instant());
            Observation observation = new Observation("readGitHubFile", title, file.htmlUrl(), excerpt(file.content()));
            return new Output<>(file, List.of(source), List.of(observation));
        }, file -> file.content().length() + "자" + (file.truncated() ? " (잘림)" : ""));
    }

    private <T> ToolResult<T> execute(String tool, Object arguments, String input,
            Supplier<Output<T>> action, Function<T, String> summary) {
        return toolExecutor.execute(state, Agent.RESEARCH, null, tool, arguments, input, action, summary);
    }

    private static String excerpt(String text) {
        return ToolExecutor.excerpt(text, EXCERPT_CHARS);
    }
}
