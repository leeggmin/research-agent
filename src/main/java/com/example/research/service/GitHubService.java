package com.example.research.service;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriUtils;

import com.example.research.config.AgentConfig;
import com.example.research.config.ResearchProperties;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** GitHub REST API 기반 저장소 검색 및 파일 조회 (읽기 전용). */
@Service
public class GitHubService {

    public record RepositoryHit(String fullName, String url, String description, int stars, String language) {
    }

    public record FileContent(String repository, String path, String ref, String content, boolean truncated,
            String htmlUrl) {
    }

    private static final Pattern REPOSITORY = Pattern.compile("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$");
    private static final Pattern REF = Pattern.compile("^[A-Za-z0-9_./-]{1,200}$");
    private static final MediaType RAW = MediaType.parseMediaType("application/vnd.github.raw+json");
    private static final MediaType JSON = MediaType.parseMediaType("application/vnd.github+json");

    private final RestClient restClient;
    private final ExternalCallExecutor executor;
    private final ResearchProperties.GitHub properties;

    public GitHubService(@Qualifier(AgentConfig.API_REST_CLIENT) RestClient restClient, ExternalCallExecutor executor,
            ResearchProperties properties) {
        this.restClient = restClient;
        this.executor = executor;
        this.properties = properties.github();
    }

    public List<RepositoryHit> searchRepositories(String query) {
        if (query == null || query.isBlank()) {
            throw new ExternalApiException("검색어가 비어 있습니다.");
        }
        SearchResponse response = executor.execute("GitHub 저장소 검색", () -> restClient.get()
                .uri(properties.baseUrl() + "/search/repositories?q={q}&per_page={n}", query.strip(),
                        Math.clamp(properties.maxResults(), 1, 20))
                .accept(JSON)
                .headers(this::applyHeaders)
                .retrieve()
                .body(SearchResponse.class));
        if (response == null || response.items() == null) {
            return List.of();
        }
        return response.items().stream()
                .map(i -> new RepositoryHit(i.fullName(), i.htmlUrl(), i.description(), i.stars(), i.language()))
                .toList();
    }

    public FileContent readFile(String repository, String path, String ref) {
        String repo = repository == null ? "" : repository.strip();
        if (!REPOSITORY.matcher(repo).matches()) {
            throw new ExternalApiException("저장소는 'owner/name' 형식이어야 합니다.");
        }
        String normalizedPath = path == null ? "" : path.strip().replace('\\', '/');
        while (normalizedPath.startsWith("/")) {
            normalizedPath = normalizedPath.substring(1);
        }
        if (normalizedPath.isEmpty() || normalizedPath.length() > 500
                || Arrays.asList(normalizedPath.split("/")).contains("..")) {
            throw new ExternalApiException("올바르지 않은 파일 경로입니다.");
        }
        String normalizedRef = ref == null || ref.isBlank() ? null : ref.strip();
        if (normalizedRef != null && (!REF.matcher(normalizedRef).matches() || normalizedRef.contains(".."))) {
            throw new ExternalApiException("올바르지 않은 ref 입니다.");
        }

        String encodedPath = Arrays.stream(normalizedPath.split("/"))
                .map(segment -> UriUtils.encodePathSegment(segment, StandardCharsets.UTF_8))
                .collect(Collectors.joining("/"));
        String query = normalizedRef == null ? "" : "?ref=" + UriUtils.encodeQueryParam(normalizedRef, StandardCharsets.UTF_8);
        URI uri = URI.create(properties.baseUrl() + "/repos/" + repo + "/contents/" + encodedPath + query);

        String content = executor.execute("GitHub 파일 조회", () -> restClient.get()
                .uri(uri)
                .accept(RAW)
                .headers(this::applyHeaders)
                .retrieve()
                .body(String.class));
        content = content == null ? "" : content;
        boolean truncated = content.length() > properties.maxFileChars();
        if (truncated) {
            content = content.substring(0, properties.maxFileChars());
        }
        String htmlUrl = "https://github.com/" + repo + "/blob/" + (normalizedRef == null ? "HEAD" : normalizedRef) + "/"
                + encodedPath;
        return new FileContent(repo, normalizedPath, normalizedRef, content, truncated, htmlUrl);
    }

    private void applyHeaders(HttpHeaders headers) {
        headers.set("X-GitHub-Api-Version", "2022-11-28");
        if (properties.token() != null && !properties.token().isBlank()) {
            headers.setBearerAuth(properties.token());
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SearchResponse(List<SearchItem> items) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SearchItem(
            @JsonProperty("full_name") String fullName,
            @JsonProperty("html_url") String htmlUrl,
            String description,
            @JsonProperty("stargazers_count") int stars,
            String language) {
    }
}
