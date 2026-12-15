package com.example.research.bid;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.example.research.bid.BidDocument.Chunk;
import com.example.research.bid.BidDocument.SearchResult;
import com.example.research.bid.NiaBidParser.BidDetail;
import com.example.research.service.ExternalApiException;
import com.example.research.state.Observation;
import com.example.research.state.ResearchRunState;
import com.example.research.state.Source;
import com.example.research.tool.AcsPolicy.Agent;
import com.example.research.tool.ToolExecutor;
import com.example.research.tool.ToolExecutor.Output;
import com.example.research.tool.ToolResult;

/** 입찰공고 분석 에이전트의 읽기 전용 도구. 실행 상태를 공유하므로 분석 요청마다 새로 만든다. */
public class BidTools {

    public record DocumentInfo(String docId, String name, boolean readable, String url) {
    }

    public record NoticeInfo(String bcIdx, String title, LocalDate postedDate, String department, String url,
            List<DocumentInfo> documents, String bodyPreview) {
    }

    static final int PREVIEW_CHARS = 2_500;
    private static final int MAX_KEYWORDS = 8;

    private final ResearchRunState state;
    private final BidDocumentService documents;
    private final Clock clock;
    private final ToolExecutor toolExecutor;
    private final String noticeId;

    private record NoticeArguments(String bcIdx) {
    }

    private record SearchArguments(String bcIdx, String docId, String keywords) {
    }

    private record ReadArguments(String bcIdx, String docId, int offset) {
    }

    public BidTools(ResearchRunState state, BidDocumentService documents, Clock clock, ToolExecutor toolExecutor,
            String noticeId) {
        this.state = state;
        this.documents = documents;
        this.clock = clock;
        this.toolExecutor = toolExecutor;
        this.noticeId = noticeId;
    }

    @Tool(name = "getBidNotice", description = """
            NIA 입찰공고의 제목, 등록일, 게시 부서, 공고 URL, 읽을 수 있는 문서 목록(documents), 본문 앞부분(bodyPreview)을 반환한다.
            documents의 docId는 'body'(공고 본문: 입찰개요·일정·참가자격 등) 또는 첨부파일 번호(공고서, 제안요청서 등)이다.
            분석을 시작할 때 가장 먼저 호출한다.""")
    public ToolResult<NoticeInfo> getBidNotice(@ToolParam(description = "공고 번호 bcIdx (숫자)") String bcIdx) {
        return execute("getBidNotice", new NoticeArguments(bcIdx), bcIdx, () -> {
            BidDetail detail = documents.detail(bcIdx);
            List<DocumentInfo> docs = new java.util.ArrayList<>();
            docs.add(new DocumentInfo(BidDocumentService.BODY, "공고 본문 (" + detail.bodyText().length() + "자)", true,
                    detail.url()));
            detail.attachments().forEach(a -> docs.add(
                    new DocumentInfo(a.fileNo(), a.name(), BidDocumentService.isSupported(a.name()), a.url())));
            Source source = new Source(detail.url(), detail.title(), Source.SourceType.DOCUMENT, clock.instant());
            Observation observation = new Observation("getBidNotice", detail.title(), detail.url(),
                    ToolExecutor.excerpt(detail.bodyText(), 300));
            String preview = detail.bodyText().length() <= PREVIEW_CHARS ? detail.bodyText()
                    : detail.bodyText().substring(0, PREVIEW_CHARS) + "…";
            NoticeInfo info = new NoticeInfo(detail.bcIdx(), detail.title(), detail.postedDate(), detail.department(),
                    detail.url(), List.copyOf(docs), preview);
            return new Output<>(info, List.of(source), List.of(observation));
        }, info -> "문서 " + info.documents().size() + "개");
    }

    @Tool(name = "searchBidDocument", description = """
            공고 문서에서 키워드가 나오는 부분과 앞뒤 문맥을 찾아 반환한다. 띄어쓰기 차이는 무시한다.
            긴 문서(제안요청서 등)는 전체를 읽지 말고 이 도구로 필요한 부분을 찾는다. 찾지 못한 키워드는 notFound에 담긴다.""")
    public ToolResult<SearchResult> searchBidDocument(
            @ToolParam(description = "공고 번호 bcIdx") String bcIdx,
            @ToolParam(description = "문서 ID: 'body' 또는 첨부파일 번호") String docId,
            @ToolParam(description = "쉼표로 구분한 키워드 (최대 8개). 예: 입찰참가자격, 사업기간, 사업예산, 평가") String keywords) {
        return execute("searchBidDocument", new SearchArguments(bcIdx, docId, keywords),
                bcIdx + ":" + docId + " [" + keywords + "]", () -> {
            List<String> terms = Arrays.stream(keywords == null ? new String[0] : keywords.split("[,，]"))
                    .map(String::strip).filter(k -> !k.isEmpty()).limit(MAX_KEYWORDS).toList();
            if (terms.isEmpty()) {
                throw new ExternalApiException("검색할 키워드를 하나 이상 입력하세요.");
            }
            BidDocument doc = documents.document(bcIdx, docId);
            return documentOutput("searchBidDocument", doc, doc.search(terms));
        }, r -> r.passages().size() + "개 구간" + (r.notFound().isEmpty() ? "" : ", 못 찾음 " + r.notFound()));
    }

    @Tool(name = "readBidDocument", description = """
            공고 문서를 offset 위치부터 약 6,000자 읽는다. 결과의 nextOffset으로 이어 읽을 수 있고, 문서 끝이면 nextOffset은 null이다.
            목차 확인이나 searchBidDocument로 찾은 구간 전후를 자세히 볼 때 사용한다.""")
    public ToolResult<Chunk> readBidDocument(
            @ToolParam(description = "공고 번호 bcIdx") String bcIdx,
            @ToolParam(description = "문서 ID: 'body' 또는 첨부파일 번호") String docId,
            @ToolParam(description = "읽기 시작 위치(글자 수). 처음부터 읽으려면 0 또는 생략", required = false) Integer offset) {
        int start = offset == null ? 0 : offset;
        return execute("readBidDocument", new ReadArguments(bcIdx, docId, start),
                bcIdx + ":" + docId + "@" + start, () -> {
            BidDocument doc = documents.document(bcIdx, docId);
            return documentOutput("readBidDocument", doc, doc.read(start));
        }, c -> c.text().length() + "자 / 전체 " + c.totalChars() + "자");
    }

    private <T> Output<T> documentOutput(String tool, BidDocument doc, T data) {
        Source source = new Source(doc.url(), doc.name(), Source.SourceType.DOCUMENT, clock.instant());
        Observation observation = new Observation(tool, doc.name(), doc.url(), ToolExecutor.excerpt(doc.text(), 300));
        return new Output<>(data, List.of(source), List.of(observation));
    }

    private <T> ToolResult<T> execute(String tool, Object arguments, String input,
            Supplier<Output<T>> action, Function<T, String> summary) {
        return toolExecutor.execute(state, Agent.BID, noticeId, tool, arguments, input, action, summary);
    }
}
