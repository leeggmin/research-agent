package com.example.research.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.example.research.state.Observation;
import com.example.research.state.ResearchRunState;
import com.example.research.state.Source;

/**
 * 보고서 후처리. 실제 조회한 출처 목록을 덧붙이고, 조회 기록 없이 인용된 URL을 구분한다. 보고서 저장 위치는 모델이 아니라 애플리케이션이
 * 결정한다.
 */
@Service
public class ReportService {

    public record FinalReport(String markdown, List<String> unverifiedCitations) {
    }

    static final Set<String> READ_TOOLS = Set.of("readWebPage", "readGitHubFile");

    private static final Pattern URL = Pattern.compile("https?://[^\\s)\\]>\"'`]+");
    private static final String TRAILING_PUNCTUATION = ".,;:!?*_";

    public FinalReport finalizeReport(ResearchRunState state, String modelMarkdown, String notice) {
        Set<String> verified = verifiedUrls(state);
        List<String> unverified = extractUrls(modelMarkdown).stream()
                .filter(url -> !verified.contains(normalize(url)))
                .toList();

        StringBuilder sb = new StringBuilder();
        if (notice != null) {
            sb.append("> **참고:** ").append(notice).append("\n\n");
        }
        sb.append(modelMarkdown.strip()).append("\n\n---\n\n");
        appendSources(sb, state.sources());
        if (!unverified.isEmpty()) {
            sb.append("\n### 조회 기록이 없는 인용 URL\n\n");
            sb.append("아래 URL은 보고서에 인용되었지만 에이전트가 원문을 조회하지 않았습니다. 내용을 직접 확인하세요.\n\n");
            unverified.forEach(url -> sb.append("- ").append(url).append('\n'));
        }
        return new FinalReport(sb.toString(), unverified);
    }

    public FinalReport buildPartialReport(ResearchRunState state, String reason) {
        StringBuilder sb = new StringBuilder();
        sb.append("# 부분 조사 결과\n\n");
        sb.append("> 조사가 완료되지 않았습니다: ").append(reason).append("\n\n");
        sb.append("## 요청\n\n").append(state.query()).append("\n\n");
        sb.append("## 확보한 정보 (모델 분석 전 원자료 요약)\n\n");
        List<Observation> observations = state.observations();
        if (observations.isEmpty()) {
            sb.append("- 확보한 정보가 없습니다.\n");
        }
        for (Observation o : observations) {
            sb.append("- [").append(o.tool()).append("] **").append(blankToDash(o.title())).append("**");
            if (o.url() != null) {
                sb.append(" (").append(o.url()).append(')');
            }
            if (o.excerpt() != null && !o.excerpt().isBlank()) {
                sb.append(" — ").append(o.excerpt());
            }
            sb.append('\n');
        }
        sb.append("\n## 미확인 항목\n\n");
        sb.append("- 요청에 대한 비교·분석 결론이 작성되지 않았습니다. 위 정보는 검증되지 않은 원자료입니다.\n");
        sb.append("- 실행 예산(도구 호출 횟수, 제한 시간)을 조정하거나 요청 범위를 좁혀 다시 실행하세요.\n\n---\n\n");
        appendSources(sb, state.sources());
        return new FinalReport(sb.toString(), List.of());
    }

    private static void appendSources(StringBuilder sb, List<Source> sources) {
        sb.append("## 실제 조회한 출처 (자동 기록)\n\n");
        if (sources.isEmpty()) {
            sb.append("- 조회에 성공한 출처가 없습니다.\n");
            return;
        }
        for (Source source : sources) {
            sb.append("- ").append(blankToDash(source.title())).append(" — ").append(source.url())
                    .append(" (").append(source.type()).append(", ").append(source.retrievedAt()).append(")\n");
        }
    }

    private static Set<String> verifiedUrls(ResearchRunState state) {
        Set<String> urls = new LinkedHashSet<>();
        state.sources().forEach(s -> urls.add(normalize(s.url())));
        state.observations().stream()
                .filter(o -> READ_TOOLS.contains(o.tool()) && o.url() != null)
                .forEach(o -> urls.add(normalize(o.url())));
        return urls;
    }

    static List<String> extractUrls(String markdown) {
        Set<String> urls = new LinkedHashSet<>();
        Matcher matcher = URL.matcher(markdown);
        while (matcher.find()) {
            urls.add(stripTrailingPunctuation(matcher.group()));
        }
        return List.copyOf(urls);
    }

    static String normalize(String url) {
        String u = stripTrailingPunctuation(url.strip());
        int hash = u.indexOf('#');
        if (hash >= 0) {
            u = u.substring(0, hash);
        }
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        int schemeEnd = u.indexOf("://");
        if (schemeEnd < 0) {
            return u;
        }
        int pathStart = u.indexOf('/', schemeEnd + 3);
        if (pathStart < 0) {
            return u.toLowerCase(Locale.ROOT);
        }
        return u.substring(0, pathStart).toLowerCase(Locale.ROOT) + u.substring(pathStart);
    }

    private static String stripTrailingPunctuation(String url) {
        String u = url;
        while (!u.isEmpty() && TRAILING_PUNCTUATION.indexOf(u.charAt(u.length() - 1)) >= 0) {
            u = u.substring(0, u.length() - 1);
        }
        return u;
    }

    private static String blankToDash(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }
}
