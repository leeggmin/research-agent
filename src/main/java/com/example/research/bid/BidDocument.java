package com.example.research.bid;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 에이전트가 읽을 문서(공고 본문 또는 첨부). 긴 문서를 한 번에 모델에 넣지 않도록 키워드 주변 발췌와 구간 읽기를 제공한다.
 *
 * @param docId {@code body} 또는 첨부파일 번호
 */
public record BidDocument(String bcIdx, String docId, String name, String url, String text) {

    public record Passage(int offset, String text) {
    }

    public record SearchResult(String docId, String name, int totalChars, List<String> notFound, List<Passage> passages) {
    }

    public record Chunk(String docId, String name, int offset, Integer nextOffset, int totalChars, String text) {
    }

    static final int CONTEXT_CHARS = 400;
    static final int MAX_HITS_PER_KEYWORD = 3;
    static final int MAX_SEARCH_CHARS = 7_000;
    static final int CHUNK_CHARS = 6_000;

    /** 키워드의 띄어쓰기 차이(예: 입찰참가자격 / 입찰 참가 자격)를 무시하고 찾는다. */
    public SearchResult search(List<String> keywords) {
        List<int[]> windows = new ArrayList<>();
        List<String> notFound = new ArrayList<>();
        for (String keyword : keywords) {
            String compact = keyword.replaceAll("\\s+", "");
            if (compact.isEmpty()) {
                continue;
            }
            Pattern pattern = Pattern.compile(Arrays.stream(compact.split(""))
                    .map(Pattern::quote)
                    .collect(Collectors.joining("\\s*")), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            Matcher m = pattern.matcher(text);
            int hits = 0;
            while (hits < MAX_HITS_PER_KEYWORD && m.find()) {
                windows.add(new int[] { Math.max(0, m.start() - CONTEXT_CHARS), Math.min(text.length(), m.end() + CONTEXT_CHARS) });
                hits++;
            }
            if (hits == 0) {
                notFound.add(keyword);
            }
        }
        windows.sort((a, b) -> Integer.compare(a[0], b[0]));
        List<Passage> passages = new ArrayList<>();
        int used = 0;
        int[] current = null;
        for (int[] w : windows) {
            if (current != null && w[0] <= current[1]) {
                current[1] = Math.max(current[1], w[1]);
                continue;
            }
            if (current != null) {
                used += addPassage(passages, current, used);
            }
            current = w;
        }
        if (current != null) {
            addPassage(passages, current, used);
        }
        return new SearchResult(docId, name, text.length(), List.copyOf(notFound), List.copyOf(passages));
    }

    public Chunk read(int offset) {
        int start = Math.clamp(offset, 0, text.length());
        int end = Math.min(text.length(), start + CHUNK_CHARS);
        return new Chunk(docId, name, start, end < text.length() ? end : null, text.length(), text.substring(start, end));
    }

    private int addPassage(List<Passage> passages, int[] window, int used) {
        int room = MAX_SEARCH_CHARS - used;
        if (room <= 0) {
            return 0;
        }
        int end = Math.min(window[1], window[0] + room);
        passages.add(new Passage(window[0], text.substring(window[0], end)));
        return end - window[0];
    }
}
