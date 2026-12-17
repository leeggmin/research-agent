package com.example.research.bid;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 공고 문서 텍스트에서 모델이 바로 쓸 수 있는 구조를 뽑는다. 모델이 위치를 짐작해 같은 구간을 겹쳐 읽지 않도록, 공고 본문의 입찰개요는
 * 항목-값으로, 문서의 장·절 제목은 읽기 시작 위치(offset)와 함께 돌려준다.
 */
final class BidTextStructure {

    /**
     * @param overview 입찰개요의 항목과 값 (예: 사업금액 → 228,684,820원(부가가치세 포함))
     * @param notes    입찰개요의 ※ 안내문 (사업기간 등 항목 밖에 적힌 조건)
     */
    record Overview(Map<String, String> overview, List<String> notes) {

        boolean isEmpty() {
            return overview.isEmpty();
        }
    }

    static final int MAX_OUTLINE = 45;
    static final int MAX_OVERVIEW_ITEMS = 30;
    static final int MAX_NOTES = 5;
    static final int MAX_VALUE_CHARS = 200;
    static final int MAX_TITLE_CHARS = 40;
    private static final int OVERVIEW_REGION_CHARS = 6_000;
    private static final int MIN_TOC_LINES = 5;
    private static final int MAX_TOC_GAP = 1_000;

    /** 나라장터 공고 본문 형식: "○ | 사업금액: | 228,684,820원(부가가치세 포함)", "○ | 개찰일시: 제안서 평가 완료 후". */
    private static final Pattern OVERVIEW_ITEM = Pattern.compile("^[○◦●•]\\s*\\|?\\s*([^:：|]{1,40}?)\\s*[:：]\\s*\\|?\\s*(.+)$");
    /** 장·절 제목: "1. 사업개요", "3-1. 제출서류", "IV. 제안요청 내용", "Ⅱ. 제안요청 내용". 날짜(2027. 1. 1.)는 제외한다. */
    private static final Pattern HEADING = Pattern
            .compile("^(?:[IVX]{1,4}|[ⅠⅡⅢⅣⅤⅥⅦⅧⅨⅩ]|\\d{1,2}(?:-\\d{1,2})?)\\.\\s*[^\\s\\d.]");
    /** 목차 줄은 제목 뒤에 쪽 번호가 붙는다: "3. 주요과업  2". */
    private static final Pattern PAGE_NUMBER = Pattern.compile("\\s+\\d{1,3}$");
    private static final Pattern SECTION_THREE = Pattern.compile("^3\\.\\s*\\S");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    /** "요구사항 고유번호 COR-001 요구사항 명칭 인프라 유지보수", "요구사항 번호 MPR-001 요구사항 분류 … 요구사항 명칭 유지관리 일반사항". */
    private static final Pattern REQUIREMENT = Pattern.compile(
            "요구사항\\s*(?:고유)?\\s*번호\\s*([A-Z]{2,4}-\\d{2,3})[\\s\\S]{0,80}?요구사항\\s*명칭\\s*([^\\n]+)");

    private BidTextStructure() {
    }

    /** 공고 본문 앞부분(입찰개요, 입찰 일시)의 항목-값과 ※ 안내문. 형식이 다르면 빈 결과를 돌려준다. */
    static Overview overview(String body) {
        Map<String, String> items = new LinkedHashMap<>();
        List<String> notes = new ArrayList<>();
        if (body == null) {
            return new Overview(items, notes);
        }
        for (Line line : lines(body)) {
            if (line.offset() > OVERVIEW_REGION_CHARS || SECTION_THREE.matcher(line.text()).find()) {
                break;
            }
            Matcher m = OVERVIEW_ITEM.matcher(line.text());
            if (m.matches() && items.size() < MAX_OVERVIEW_ITEMS) {
                String value = m.group(2).replaceAll("(\\s*\\|)+$", "").strip();
                if (!value.isEmpty()) {
                    items.putIfAbsent(m.group(1).strip(), abbreviate(value, MAX_VALUE_CHARS));
                }
            }
            else if (line.text().startsWith("※") && notes.size() < MAX_NOTES) {
                notes.add(abbreviate(line.text(), MAX_VALUE_CHARS));
            }
        }
        return new Overview(items, notes);
    }

    /**
     * 문서의 장·절 제목과 시작 위치. 앞부분에 목차(쪽 번호가 붙은 제목 줄)가 있으면 목차 순서대로 본문에서 실제 제목 위치를 찾는다. 목차가 없으면
     * 제목 형식의 줄을 위에서부터 모은다. 항목은 "제목 @offset" 형식이며, 본문에서 위치를 찾지 못한 목차 항목은 제목만 남긴다.
     */
    static List<String> outline(String text) {
        Sections sections = sections(text);
        List<String> outline = new ArrayList<>();
        for (Heading h : sections.headings()) {
            if (outline.size() >= MAX_OUTLINE) {
                if (!sections.fromToc()) {
                    outline.add("…(이하 생략: searchBidDocument로 찾으세요)");
                }
                break;
            }
            String title = abbreviate(h.title(), MAX_TITLE_CHARS);
            outline.add(h.offset() < 0 ? title : title + " @" + h.offset());
        }
        return List.copyOf(outline);
    }

    /**
     * 장·절 제목과 본문 위치. 위치를 찾지 못한 목차 항목은 offset이 -1이다.
     *
     * @param fromToc 문서 앞의 목차에서 얻은 제목인지(아니면 제목 형식의 줄을 모은 것)
     */
    record Sections(List<Heading> headings, boolean fromToc) {
    }

    record Heading(String title, int offset) {
    }

    /** {@link #outline}과 같은 제목 목록을 개수 제한 없이 위치와 함께 돌려준다. */
    static Sections sections(String text) {
        if (text == null || text.isEmpty()) {
            return new Sections(List.of(), false);
        }
        List<Line> headings = lines(text).stream().filter(BidTextStructure::isHeading).toList();
        Toc toc = tableOfContents(headings, text.length());
        if (toc == null) {
            return new Sections(headings.stream().map(h -> new Heading(h.text(), h.offset())).toList(), false);
        }
        return new Sections(locate(toc, headings), true);
    }

    /**
     * 제안요청서의 요구사항 고유번호와 명칭("SFR-001 회원 관리"). 요구사항 상세 표는 수만 자라 통째로 보낼 수 없으므로, 과업 범위와 요구사항
     * 수를 판단할 수 있도록 번호와 명칭만 모은다.
     */
    static List<String> requirements(String text) {
        if (text == null) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        List<String> result = new ArrayList<>();
        Matcher m = REQUIREMENT.matcher(text);
        while (m.find()) {
            String id = m.group(1);
            if (seen.add(id)) {
                result.add(id + " " + abbreviate(m.group(2).strip(), MAX_TITLE_CHARS));
            }
        }
        return List.copyOf(result);
    }

    /** @param endOffset 목차의 마지막 줄 위치. 실제 제목은 이 뒤에서 찾는다. */
    private record Toc(List<String> titles, int endOffset) {
    }

    private static Toc tableOfContents(List<Line> headings, int textLength) {
        int limit = Math.max(3_000, textLength / 5);
        int first = -1;
        int last = -1;
        int count = 0;
        for (int i = 0; i < headings.size() && headings.get(i).offset() <= limit; i++) {
            if (!PAGE_NUMBER.matcher(headings.get(i).text()).find()) {
                continue;
            }
            // 목차 줄은 서로 붙어 있다. 멀리 떨어진 "… 표 2" 같은 본문 줄을 목차로 이어 붙이지 않는다.
            if (last >= 0 && headings.get(i).offset() - headings.get(last).offset() > MAX_TOC_GAP) {
                break;
            }
            first = first < 0 ? i : first;
            last = i;
            count++;
        }
        if (count < MIN_TOC_LINES) {
            return null;
        }
        List<String> titles = new ArrayList<>();
        for (int i = first; i <= last; i++) {
            titles.add(PAGE_NUMBER.matcher(headings.get(i).text()).replaceFirst("").strip());
        }
        // 첫 쪽 번호 줄 바로 앞의 장 제목(예: "Ⅰ. 사업 개요")도 목차에 포함한다.
        if (first > 0 && headings.get(first - 1).offset() >= headings.get(first).offset() - 200) {
            titles.addFirst(headings.get(first - 1).text());
        }
        return new Toc(titles, headings.get(last).offset());
    }

    private static List<Heading> locate(Toc toc, List<Line> headings) {
        List<Line> body = headings.stream().filter(h -> h.offset() > toc.endOffset()).toList();
        List<Heading> outline = new ArrayList<>();
        int cursor = 0;
        for (String title : toc.titles()) {
            String key = compact(title);
            int found = -1;
            for (int i = cursor; i < body.size(); i++) {
                if (compact(body.get(i).text()).startsWith(key)) {
                    found = i;
                    break;
                }
            }
            if (found < 0) {
                outline.add(new Heading(title, -1));
                continue;
            }
            outline.add(new Heading(title, body.get(found).offset()));
            cursor = found + 1;
        }
        return List.copyOf(outline);
    }

    private static boolean isHeading(Line line) {
        String text = line.text();
        return text.length() <= 60 && text.indexOf('|') < 0 && HEADING.matcher(text).find();
    }

    private record Line(int offset, String text) {
    }

    private static List<Line> lines(String text) {
        List<Line> lines = new ArrayList<>();
        int start = 0;
        while (start <= text.length()) {
            int end = text.indexOf('\n', start);
            if (end < 0) {
                end = text.length();
            }
            String line = text.substring(start, end).strip();
            if (!line.isEmpty()) {
                // 앞쪽 공백을 건너뛴 실제 글자 위치를 offset으로 쓴다.
                int lead = 0;
                while (start + lead < end && Character.isWhitespace(text.charAt(start + lead))) {
                    lead++;
                }
                lines.add(new Line(start + lead, line));
            }
            start = end + 1;
        }
        return lines;
    }

    private static String compact(String text) {
        return WHITESPACE.matcher(text).replaceAll("");
    }

    private static String abbreviate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
