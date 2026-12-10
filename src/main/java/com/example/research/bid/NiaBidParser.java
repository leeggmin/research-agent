package com.example.research.bid;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeVisitor;
import org.springframework.web.util.UriComponentsBuilder;

/** NIA 게시판 HTML을 공고 목록·상세 정보로 변환한다. 네트워크 접근 없이 테스트할 수 있도록 분리했다. */
public final class NiaBidParser {

    public record BidNotice(String bcIdx, String title, LocalDate postedDate, String department,
            boolean hasAttachment, String url) {
    }

    public record BidPage(int page, int totalPages, int totalCount, List<BidNotice> notices) {
    }

    public record BidAttachment(String fileNo, String name, String url) {
    }

    public record BidDetail(String bcIdx, String title, LocalDate postedDate, String department, String url,
            String bodyText, List<BidAttachment> attachments) {
    }

    private static final Pattern VIEW_CALL = Pattern.compile("doBbsFView\\('(\\d+)'\\s*,\\s*'(\\d+)'");
    private static final Pattern DATE = Pattern.compile("\\d{4}\\.\\d{2}\\.\\d{2}");
    private static final Pattern PAGES = Pattern.compile("(\\d+)\\s*페이지\\s*/\\s*(\\d+)\\s*페이지");
    private static final DateTimeFormatter DOT_DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd");

    private NiaBidParser() {
    }

    public static String viewUrl(String baseUrl, String boardId, String bcIdx) {
        return baseUrl + "/site/nia_kor/ex/bbs/View.do?cbIdx=" + boardId + "&bcIdx=" + bcIdx + "&parentSeq=" + bcIdx;
    }

    public static BidPage parseList(String html, String baseUrl, String boardId) {
        Document doc = Jsoup.parse(html, baseUrl);
        List<BidNotice> notices = new ArrayList<>();
        for (Element link : doc.select("div.board_type01 li > a[onclick]")) {
            Matcher m = VIEW_CALL.matcher(link.attr("onclick"));
            Element subject = link.selectFirst("span.subject");
            if (!m.find() || subject == null) {
                continue;
            }
            String bcIdx = m.group(2);
            notices.add(new BidNotice(bcIdx, subject.ownText().strip(), firstDate(link.select("span.src em")),
                    lastText(link.select("span.writer em")), subject.selectFirst(".file_icon") != null,
                    viewUrl(baseUrl, boardId, bcIdx)));
        }
        int totalCount = notices.size();
        int page = 1;
        int totalPages = 1;
        Element searchNum = doc.selectFirst(".search_num");
        if (searchNum != null) {
            // 전체 목록은 "<em class=num>9,222</em>건", 검색 결과는 "<em>'키워드'</em> 키워드로 <em>182</em>건"이다.
            for (Element em : searchNum.select("em")) {
                if (em.nextSibling() instanceof TextNode next && next.text().stripLeading().startsWith("건")) {
                    totalCount = parseInt(em.text().replace(",", ""), totalCount);
                    break;
                }
            }
            Matcher pages = PAGES.matcher(searchNum.text());
            if (pages.find()) {
                page = parseInt(pages.group(1), 1);
                totalPages = parseInt(pages.group(2), 1);
            }
        }
        return new BidPage(page, totalPages, totalCount, notices);
    }

    public static BidDetail parseDetail(String html, String baseUrl, String boardId, String bcIdx) {
        Document doc = Jsoup.parse(html, baseUrl);
        Element title = doc.selectFirst(".tit_area");
        if (title == null) {
            throw new IllegalArgumentException("공고 상세 페이지 형식을 인식할 수 없습니다 (bcIdx=" + bcIdx + ")");
        }
        List<BidAttachment> attachments = new ArrayList<>();
        for (Element a : doc.select(".fileNew_area .file_nm a[href*=Download.do]")) {
            String fileNo = UriComponentsBuilder.fromUriString(a.attr("href")).build().getQueryParams().getFirst("fileNo");
            if (fileNo != null && fileNo.matches("\\d{1,3}")) {
                attachments.add(new BidAttachment(fileNo, a.text().strip(), a.absUrl("href")));
            }
        }
        Element body = doc.selectFirst(".con_area");
        return new BidDetail(bcIdx, title.text().strip(), firstDate(doc.select(".write_area .src em")),
                lastText(doc.select(".write_area .writer em")), viewUrl(baseUrl, boardId, bcIdx),
                body == null ? "" : toPlainText(body), List.copyOf(attachments));
    }

    /** 표는 행마다 한 줄, 칸은 ' | '로 구분해 표 구조를 유지한 텍스트로 만든다. */
    static String toPlainText(Element root) {
        StringBuilder sb = new StringBuilder();
        root.traverse(new NodeVisitor() {
            @Override
            public void head(Node node, int depth) {
                if (node instanceof TextNode text) {
                    sb.append(text.text());
                }
                else if (node instanceof Element e && isBlock(e)) {
                    sb.append('\n');
                }
            }

            @Override
            public void tail(Node node, int depth) {
                if (node instanceof Element e) {
                    if (e.nameIs("td") || e.nameIs("th")) {
                        sb.append(" | ");
                    }
                    else if (isBlock(e)) {
                        sb.append('\n');
                    }
                }
            }
        });
        StringBuilder out = new StringBuilder();
        for (String line : sb.toString().split("\n")) {
            String cleaned = line.replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
            cleaned = cleaned.replaceAll("^(\\|\\s*)+", "").replaceAll("(\\s*\\|)+$", "").strip();
            if (!cleaned.isEmpty() && !cleaned.matches("-{10,}")) {
                out.append(cleaned).append('\n');
            }
        }
        return out.toString().strip();
    }

    private static boolean isBlock(Element e) {
        return switch (e.normalName()) {
            case "br", "p", "div", "tr", "li", "h1", "h2", "h3", "h4", "h5", "h6", "table" -> true;
            default -> false;
        };
    }

    private static LocalDate firstDate(List<Element> elements) {
        for (Element e : elements) {
            Matcher m = DATE.matcher(e.text());
            if (m.find()) {
                try {
                    return LocalDate.parse(m.group(), DOT_DATE);
                }
                catch (DateTimeParseException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    private static String lastText(List<Element> elements) {
        return elements.isEmpty() ? null : elements.getLast().text().strip();
    }

    private static int parseInt(String text, int fallback) {
        try {
            return Integer.parseInt(text.strip());
        }
        catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
