package com.example.research.bid;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.example.research.bid.BidProfileStore.BidProfile;
import com.example.research.bid.NiaBidParser.BidDetail;

/**
 * 공고가 관심 키워드에 해당하는지 LLM 없이 판단하고, 본문에서 마감일시와 사업금액을 읽는다. 본문 뒤쪽의 참가자격·유의사항 같은 공통 문구에서
 * 키워드가 잘못 걸리지 않도록 공고명과 본문의 입찰개요 부분만 검사한다.
 */
public final class BidMatcher {

    /**
     * @param matched  찾은 관심 키워드
     * @param deadline 제안서(입찰서) 제출 마감일시. 본문에서 찾지 못하면 null
     * @param budget   사업금액 또는 추정가격 문구. 찾지 못하면 null
     */
    public record Match(List<String> matched, LocalDateTime deadline, String budget) {
    }

    static final int MAX_OVERVIEW_CHARS = 3_000;
    private static final Pattern NEXT_SECTION = Pattern.compile("(?m)^\\s*2\\s*\\.");
    private static final String DAY_OF_WEEK = "(?:\\(\\s*[월화수목금토일]\\s*\\))?";
    /** 조달청 공고 형식: "제안서ㆍ가격 전자입찰서 제출 마감일시: 2026/12/18 10:00" */
    private static final Pattern DEADLINE = Pattern.compile(
            "마감\\s*일시[^0-9\\n]{0,20}(\\d{4})\\s*[/.\\-]\\s*(\\d{1,2})\\s*[/.\\-]\\s*(\\d{1,2})\\.?\\s*" + DAY_OF_WEEK
                    + "\\s*(?:(\\d{1,2})\\s*:\\s*(\\d{2}))?");
    /**
     * NIA 자체 공고의 입찰일정 표("2026.12.02.(수) 10:00 ~ 12.04.(금) 10:00까지")나 사전공개의 공개기간("2026. 11. 17.(화) ~
     * 2026. 11. 22.(일)") 같은 기간 표기. 끝 날짜에 연도가 없으면 시작 연도를 쓴다.
     */
    private static final Pattern RANGE = Pattern.compile(
            "(\\d{4})\\s*\\.\\s*(\\d{1,2})\\s*\\.\\s*(\\d{1,2})\\.?\\s*" + DAY_OF_WEEK + "\\s*(?:(\\d{1,2}):(\\d{2}))?"
                    + "[\\s/]*~\\s*(?:(\\d{4})\\s*\\.\\s*)?(\\d{1,2})\\s*\\.\\s*(\\d{1,2})\\.?\\s*" + DAY_OF_WEEK
                    + "\\s*(?:(\\d{1,2}):(\\d{2}))?\\s*(까지)?");
    private static final Pattern BUDGET = Pattern.compile(
            "(사\\s*업\\s*금\\s*액|사\\s*업\\s*예\\s*산|추\\s*정\\s*가\\s*격)[^0-9\\n]{0,10}([\\d,]+\\s*원[^\\n|]{0,20})");

    private BidMatcher() {
    }

    /** 관심 키워드가 하나 이상 있고 제외 키워드가 없으면 결과를 반환한다. */
    public static Optional<Match> match(BidDetail detail, BidProfile profile) {
        String target = (detail.title() + "\n" + overview(detail.bodyText())).toLowerCase(Locale.ROOT);
        if (profile.exclude().stream().anyMatch(k -> target.contains(k.toLowerCase(Locale.ROOT)))) {
            return Optional.empty();
        }
        List<String> matched = profile.include().stream()
                .filter(k -> target.contains(k.toLowerCase(Locale.ROOT)))
                .toList();
        if (matched.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Match(matched, deadline(detail.bodyText()), budget(detail.bodyText())));
    }

    /** 목록 단계에서 공고명만으로 제외 여부를 판단해 불필요한 상세 조회를 줄인다. */
    public static boolean excludedByTitle(String title, BidProfile profile) {
        String lower = title.toLowerCase(Locale.ROOT);
        return profile.exclude().stream().anyMatch(k -> lower.contains(k.toLowerCase(Locale.ROOT)));
    }

    static String overview(String body) {
        Matcher next = NEXT_SECTION.matcher(body);
        int end = next.find() ? next.start() : body.length();
        return body.substring(0, Math.min(end, MAX_OVERVIEW_CHARS));
    }

    static LocalDateTime deadline(String body) {
        Matcher m = DEADLINE.matcher(body);
        if (m.find()) {
            return dateTime(m.group(1), m.group(2), m.group(3), m.group(4), m.group(5));
        }
        // 마감일시 표기가 없으면 입찰일정·공개기간의 기간 표기에서 끝 일시를 쓴다. '까지'로 끝나는 기간(제출 기간)을 우선한다.
        Matcher range = RANGE.matcher(overview(body));
        LocalDateTime last = null;
        while (range.find()) {
            int startYear = Integer.parseInt(range.group(1));
            int startMonth = Integer.parseInt(range.group(2));
            int endMonth = Integer.parseInt(range.group(7));
            String year = range.group(6) != null ? range.group(6)
                    : String.valueOf(endMonth < startMonth ? startYear + 1 : startYear);
            LocalDateTime end = dateTime(year, range.group(7), range.group(8), range.group(9), range.group(10));
            if (end != null && range.group(11) != null) {
                return end;
            }
            last = end != null ? end : last;
        }
        return last;
    }

    private static LocalDateTime dateTime(String year, String month, String day, String hour, String minute) {
        try {
            return LocalDateTime.of(Integer.parseInt(year), Integer.parseInt(month), Integer.parseInt(day),
                    hour == null ? 23 : Integer.parseInt(hour), minute == null ? 59 : Integer.parseInt(minute));
        }
        catch (RuntimeException ex) {
            return null;
        }
    }

    static String budget(String body) {
        Matcher m = BUDGET.matcher(body);
        return m.find() ? m.group(1).replaceAll("\\s+", "") + " " + m.group(2).strip() : null;
    }
}
