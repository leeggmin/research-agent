package com.example.research.bid;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.example.research.bid.BidTextStructure.Heading;
import com.example.research.bid.BidTools.DocumentInfo;
import com.example.research.bid.NiaBidParser.BidDetail;
import com.example.research.state.Observation;
import com.example.research.state.ResearchRunState;
import com.example.research.state.Source;
import com.example.research.tool.ToolExecutor;

/**
 * 입찰공고 분석에 필요한 근거를 모델 호출 전에 코드가 모은다.
 *
 * <p>
 * 모델이 도구로 한 구간씩 읽게 하면 모델 호출이 10회 넘게 이어지고, 매번 지침·도구 정의·앞선 대화를 다시 보내 입력 토큰이 크게 늘었다.
 * 오래된 도구 결과를 줄여 보내면 마지막 보고서 작성 때 근거 대부분이 600자로 잘려, 모델이 긴 추론으로 내용을 기억해 내려다 사실을 뒤집기도
 * 했다. 공고 본문은 2만 자 안팎이라 통째로 넣고, 10만 자 안팎인 제안요청서는 목차에서 보고서에 필요한 장만 골라 넣는다. 넣지 않은 장은
 * 위치와 함께 알려 주어, 모델이 필요할 때만 도구로 읽게 한다.
 */
final class BidEvidenceCollector {

    private static final Logger log = LoggerFactory.getLogger(BidEvidenceCollector.class);

    static final int MAX_BODY_CHARS = 24_000;
    /** 제안요청서·과업지시서 한 건에서 넣을 장의 합계 상한. */
    static final int MAX_DOCUMENT_CHARS = 24_000;
    /** 공고 본문을 뺀 첨부 근거 전체의 상한. */
    static final int MAX_ATTACHMENT_CHARS = 36_000;
    static final int MAX_REQUIREMENT_CHARS = 4_000;
    /** 공고 본문이 이보다 짧으면 본문이 "첨부 참조" 수준이라고 보고 공고서 첨부를 본문 대신 넣는다. */
    static final int SHORT_BODY_CHARS = 3_000;
    static final int MAX_OMITTED_PER_DOCUMENT = 40;

    private static final Set<String> TASK_DOCUMENTS = Set.of("제안요청서", "과업지시서");

    /** 보고서에 필요한 장의 제목(공백 제거 후 비교)과 한 장에서 넣을 최대 글자 수. 앞에 있을수록 먼저 넣는다. */
    private record Wanted(Pattern title, int maxChars) {
    }

    private static final List<Wanted> WANTED = List.of(
            new Wanted(Pattern.compile("평가방법|평가기준|평가절차|배점|협상적격|협상순위|협상대상"), 3_500),
            new Wanted(Pattern.compile("주요과업|과업내용|과업범위|사업범위|사업내용|운영·?유지보수|유지관리"), 4_000),
            new Wanted(Pattern.compile("사업개요|사업의개요|주요현황|추진배경|배경및필요성|필요성|사업목적|운영현황"), 2_500),
            new Wanted(Pattern.compile("입찰방식|입찰방법|계약방식"), 3_000),
            new Wanted(Pattern.compile("특수요구|사업수행조건|수행조건|투입인력|인력구성|인력요건|상주"), 3_000),
            new Wanted(Pattern.compile("요구사항총괄|요구사항정의|요구사항목록|요구사항개요"), 2_500),
            new Wanted(Pattern.compile("제출서류|제출일정|제출방법|설명회"), 1_500),
            new Wanted(Pattern.compile("일반사항|기타사항"), 2_000),
            new Wanted(Pattern.compile("보안|하도급|개인정보"), 2_000),
            new Wanted(Pattern.compile("추진일정|추진체계"), 1_500),
            new Wanted(Pattern.compile("작성지침|작성요령|유의사항|제안서목차|분량"), 2_000));

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private final BidDocumentService documents;
    private final Clock clock;

    BidEvidenceCollector(BidDocumentService documents, Clock clock) {
        this.documents = documents;
        this.clock = clock;
    }

    /** 근거를 모아 모델에 보낼 글로 만들고, 사용한 문서를 실행 상태의 출처로 기록한다. */
    String collect(String bcIdx, ResearchRunState state) {
        BidDetail detail = documents.detail(bcIdx);
        List<DocumentInfo> docs = BidTools.describeDocuments(detail, documents);
        state.addSource(new Source(detail.url(), detail.title(), Source.SourceType.DOCUMENT, clock.instant()));

        StringBuilder sb = new StringBuilder();
        sb.append("# 미리 모은 근거 (bcIdx=").append(detail.bcIdx()).append(")\n");
        sb.append("공고명: ").append(detail.title()).append('\n');
        sb.append("등록일: ").append(detail.postedDate()).append(" · 게시 부서: ").append(detail.department()).append('\n');
        sb.append("공고 URL: ").append(detail.url()).append("\n\n");
        sb.append("## 문서 목록\n");
        for (DocumentInfo doc : docs) {
            sb.append("- docId=").append(doc.docId()).append(" · ").append(doc.kind()).append(" · ").append(doc.name());
            if (!doc.readable()) {
                sb.append(" · 읽을 수 없음: ").append(doc.unreadableReason());
            }
            else if (doc.chars() != null) {
                sb.append(" · ").append(String.format("%,d", doc.chars())).append("자");
            }
            sb.append('\n');
        }

        List<String> omitted = new ArrayList<>();
        String body = detail.bodyText();
        appendWhole(sb, omitted, BidDocumentService.BODY, "공고 본문", body);
        record(state, "collectEvidence", detail.title(), detail.url(), body);

        int room = MAX_ATTACHMENT_CHARS;
        List<DocumentInfo> attachments = docs.stream()
                .filter(d -> d.readable() && !d.docId().equals(BidDocumentService.BODY))
                .sorted(Comparator.comparing((DocumentInfo d) -> !d.kind().equals("제안요청서")))
                .toList();
        for (DocumentInfo info : attachments) {
            boolean taskDocument = TASK_DOCUMENTS.contains(info.kind());
            boolean replacesBody = info.kind().equals("공고서") && body.strip().length() < SHORT_BODY_CHARS;
            if ((!taskDocument && !replacesBody) || room <= 0) {
                continue;
            }
            BidDocument doc;
            try {
                doc = documents.document(detail.bcIdx(), info.docId());
            }
            catch (RuntimeException ex) {
                log.warn("근거 수집 중 문서를 열지 못했습니다 bcIdx={} docId={}: {}", bcIdx, info.docId(), ex.getMessage());
                continue;
            }
            state.addSource(new Source(doc.url(), doc.name(), Source.SourceType.DOCUMENT, clock.instant()));
            record(state, "collectEvidence", doc.name(), doc.url(), doc.text());
            room -= replacesBody ? appendWhole(sb, omitted, doc.docId(), info.kind(), doc.text())
                    : appendSelected(sb, omitted, doc, info.kind(), Math.min(room, MAX_DOCUMENT_CHARS));
        }

        if (!omitted.isEmpty()) {
            sb.append("\n## 근거에 넣지 않은 장 (필요하면 readBidDocument의 offset으로 읽기)\n");
            omitted.forEach(line -> sb.append("- ").append(line).append('\n'));
        }
        log.info("[{}] 근거 수집 bcIdx={} 문서 {}개, {}자", state.runId(), bcIdx, docs.size(), sb.length());
        return sb.toString();
    }

    /** 문서 앞부분을 통째로 넣는다(본문 길이 상한까지). 넣은 글자 수를 돌려준다. */
    private static int appendWhole(StringBuilder sb, List<String> omitted, String docId, String kind, String text) {
        int end = Math.min(text.length(), MAX_BODY_CHARS);
        sb.append("\n## ").append(kind).append(" (docId=").append(docId).append(", 전체 ")
                .append(String.format("%,d", text.length())).append("자");
        sb.append(end < text.length() ? " 중 앞 " + String.format("%,d", end) + "자)\n" : ")\n");
        sb.append(text, 0, end).append('\n');
        if (end < text.length()) {
            omitted.add("docId=" + docId + " · " + kind + " 나머지 @" + end);
        }
        return end;
    }

    private record Part(String title, int start, int end, boolean cut) {
    }

    /** 목차에서 필요한 장을 골라 넣는다. 넣은 글자 수를 돌려준다. */
    private static int appendSelected(StringBuilder sb, List<String> omitted, BidDocument doc, String kind, int limit) {
        String text = doc.text();
        List<Heading> located = BidTextStructure.sections(text).headings().stream()
                .filter(h -> h.offset() >= 0)
                .sorted(Comparator.comparingInt(Heading::offset))
                .toList();

        List<String> requirements = BidTextStructure.requirements(text);
        String requirementList = requirementList(requirements);
        int used = requirementList.length();

        record Candidate(Heading heading, int end, int priority, int maxChars) {
        }
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < located.size(); i++) {
            Heading h = located.get(i);
            int end = i + 1 < located.size() ? located.get(i + 1).offset() : text.length();
            if (end <= h.offset()) {
                continue;
            }
            String key = WHITESPACE.matcher(h.title()).replaceAll("");
            for (int p = 0; p < WANTED.size(); p++) {
                if (WANTED.get(p).title().matcher(key).find()) {
                    candidates.add(new Candidate(h, end, p, WANTED.get(p).maxChars()));
                    break;
                }
            }
        }

        List<Part> parts = new ArrayList<>();
        if (candidates.isEmpty()) {
            // 목차를 인식하지 못한 문서: 앞부분(대개 사업 개요와 과업)을 넣는다.
            int end = Math.min(text.length(), Math.max(0, limit - used));
            parts.add(new Part("문서 앞부분", 0, end, end < text.length()));
        }
        else {
            candidates.sort(Comparator.comparingInt(Candidate::priority).thenComparingInt(c -> c.heading().offset()));
            for (Candidate c : candidates) {
                int size = Math.min(c.end() - c.heading().offset(), c.maxChars());
                if (used + size > limit) {
                    continue;
                }
                parts.add(new Part(c.heading().title(), c.heading().offset(), c.heading().offset() + size,
                        c.heading().offset() + size < c.end()));
                used += size;
            }
            parts.sort(Comparator.comparingInt(Part::start));
        }

        sb.append("\n## ").append(kind).append(" (docId=").append(doc.docId()).append(", 전체 ")
                .append(String.format("%,d", text.length())).append("자 중 고른 장)\n");
        if (!requirementList.isEmpty()) {
            sb.append(requirementList);
        }
        int total = requirementList.length();
        for (Part part : parts) {
            sb.append("\n### ").append(part.title()).append(" @").append(part.start()).append('\n');
            sb.append(text, part.start(), part.end()).append('\n');
            if (part.cut()) {
                sb.append("…(이 장의 나머지는 생략: readBidDocument offset=").append(part.end()).append(")\n");
            }
            total += part.end() - part.start();
        }

        int listed = 0;
        for (Heading h : located) {
            boolean included = parts.stream().anyMatch(p -> p.start() == h.offset());
            if (!included && listed++ < MAX_OMITTED_PER_DOCUMENT) {
                omitted.add("docId=" + doc.docId() + " · " + h.title() + " @" + h.offset());
            }
        }
        return total;
    }

    private static String requirementList(List<String> requirements) {
        if (requirements.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("\n### 요구사항 목록 (고유번호 명칭, ").append(requirements.size()).append("개)\n");
        int start = sb.length();
        for (String r : requirements) {
            if (sb.length() - start + r.length() + 1 > MAX_REQUIREMENT_CHARS) {
                sb.append("…(이하 생략)\n");
                break;
            }
            sb.append(r).append('\n');
        }
        return sb.toString();
    }

    private static void record(ResearchRunState state, String tool, String title, String url, String text) {
        state.addObservation(new Observation(tool, title, url, ToolExecutor.excerpt(text, 300)));
    }
}
