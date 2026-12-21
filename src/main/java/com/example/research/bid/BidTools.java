package com.example.research.bid;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.example.research.bid.BidDocument.Chunk;
import com.example.research.bid.BidDocument.SearchResult;
import com.example.research.bid.NiaBidParser.BidAttachment;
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

    /**
     * @param kind           공고 본문, 제안요청서, 과업지시서, 공고서, 기타 첨부
     * @param chars          추출한 글자 수 (읽을 수 없으면 null)
     * @param unreadableReason 읽을 수 없는 이유
     * @param outline        장·절 제목과 시작 위치("제목 @offset"). readBidDocument의 offset으로 바로 읽을 수 있다.
     */
    public record DocumentInfo(String docId, String name, String kind, boolean readable, Integer chars,
            String unreadableReason, List<String> outline, String url) {
    }

    /**
     * @param overview      공고 본문 입찰개요의 항목과 값 (문서에 적힌 그대로)
     * @param overviewNotes 입찰개요의 ※ 안내문
     * @param bodyPreview   입찰개요 형식을 인식하지 못했을 때만 채우는 본문 앞부분
     */
    public record NoticeInfo(String bcIdx, String title, LocalDate postedDate, String department, String url,
            Map<String, String> overview, List<String> overviewNotes, List<DocumentInfo> documents,
            String bodyPreview) {
    }

    static final int PREVIEW_CHARS = 2_500;
    /** getBidNotice에서 미리 열어 볼 첨부 수의 상한. 나머지는 확장자로만 판단한다. */
    static final int MAX_PRELOADED_ATTACHMENTS = 6;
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
            NIA 입찰공고의 제목, 등록일, 게시 부서, 공고 URL, 입찰개요 항목(overview: 사업금액·추정가격·납품기한·계약방법·제출 마감 등),
            입찰개요 안내문(overviewNotes: 사업기간 등), 문서 목록(documents)을 반환한다.
            documents의 docId는 'body'(공고 본문: 입찰개요·일정·참가자격 등) 또는 첨부파일 번호이며, kind(제안요청서, 공고서 등),
            글자 수, 읽을 수 없는 이유, 장·절 목차(outline: "제목 @offset")를 함께 준다. 분석을 시작할 때 가장 먼저 호출한다.""")
    public ToolResult<NoticeInfo> getBidNotice(@ToolParam(description = "공고 번호 bcIdx (숫자)") String bcIdx) {
        return execute("getBidNotice", new NoticeArguments(bcIdx), bcIdx, () -> {
            BidDetail detail = documents.detail(bcIdx);
<<<<<<< HEAD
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
=======
            List<DocumentInfo> docs = describeDocuments(detail, documents);
            state.addSource(new Source(detail.url(), detail.title(), Source.SourceType.DOCUMENT, clock.instant()));
            state.addObservation(new Observation("getBidNotice", detail.title(), detail.url(),
                    ToolExecutor.excerpt(detail.bodyText(), 300)));
            BidTextStructure.Overview overview = BidTextStructure.overview(detail.bodyText());
            String preview = !overview.isEmpty() ? null
                    : detail.bodyText().length() <= PREVIEW_CHARS ? detail.bodyText()
                            : detail.bodyText().substring(0, PREVIEW_CHARS) + "…";
            return new NoticeInfo(detail.bcIdx(), detail.title(), detail.postedDate(), detail.department(), detail.url(),
                    overview.overview(), overview.notes(), docs, preview);
        }, info -> "문서 " + info.documents().size() + "개, 입찰개요 " + info.overview().size() + "항목");
>>>>>>> a0682fd69f4248149c517fbf347aa3f7335ace72
    }

    @Tool(name = "searchBidDocument", description = """
            공고 문서에서 키워드가 나오는 부분과 앞뒤 문맥을 찾아 반환한다. 띄어쓰기 차이는 무시한다.
            긴 문서(제안요청서 등)는 전체를 읽지 말고 이 도구로 필요한 부분을 찾는다. 찾지 못한 키워드는 notFound에 담긴다.""")
    public ToolResult<SearchResult> searchBidDocument(
            @ToolParam(description = "공고 번호 bcIdx") String bcIdx,
            @ToolParam(description = "문서 ID: 'body' 또는 첨부파일 번호") String docId,
<<<<<<< HEAD
            @ToolParam(description = "쉼표로 구분한 키워드 (최대 8개). 예: 입찰참가자격, 사업기간, 사업예산, 평가") String keywords) {
        return execute("searchBidDocument", new SearchArguments(bcIdx, docId, keywords),
                bcIdx + ":" + docId + " [" + keywords + "]", () -> {
            List<String> terms = Arrays.stream(keywords == null ? new String[0] : keywords.split("[,，]"))
                    .map(String::strip).filter(k -> !k.isEmpty()).limit(MAX_KEYWORDS).toList();
=======
            @ToolParam(description = "찾을 키워드 목록 (최대 8개). 예: [\"입찰참가자격\", \"사업기간\", \"사업예산\", \"평가\"]") List<String> keywords) {
        List<String> terms = (keywords == null ? List.<String>of() : keywords).stream()
                .filter(k -> k != null)
                .flatMap(k -> Arrays.stream(k.split("[,，]")))
                .map(String::strip).filter(k -> !k.isEmpty()).limit(MAX_KEYWORDS).toList();
        return execute("searchBidDocument", bcIdx + ":" + docId + " " + terms, () -> {
>>>>>>> a0682fd69f4248149c517fbf347aa3f7335ace72
            if (terms.isEmpty()) {
                throw new ExternalApiException("검색할 키워드를 하나 이상 입력하세요.");
            }
            BidDocument doc = documents.document(bcIdx, docId);
            return documentOutput("searchBidDocument", doc, doc.search(terms));
        }, r -> r.passages().size() + "개 구간" + (r.notFound().isEmpty() ? "" : ", 못 찾음 " + r.notFound()));
    }

    @Tool(name = "readBidDocument", description = """
            공고 문서를 offset 위치부터 약 6,000자 읽는다. 결과의 nextOffset으로 이어 읽을 수 있고, 문서 끝이면 nextOffset은 null이다.
            getBidNotice가 준 outline의 offset으로 필요한 장을 바로 읽거나, searchBidDocument로 찾은 구간 전후를 자세히 볼 때 사용한다.""")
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

<<<<<<< HEAD
    private <T> Output<T> documentOutput(String tool, BidDocument doc, T data) {
        Source source = new Source(doc.url(), doc.name(), Source.SourceType.DOCUMENT, clock.instant());
        Observation observation = new Observation(tool, doc.name(), doc.url(), ToolExecutor.excerpt(doc.text(), 300));
        return new Output<>(data, List.of(source), List.of(observation));
=======
    /** 공고 본문과 첨부의 종류, 읽을 수 있는지, 글자 수, 목차. HWP·HWPX 첨부는 {@link #MAX_PRELOADED_ATTACHMENTS}개까지 미리 연다. */
    static List<DocumentInfo> describeDocuments(BidDetail detail, BidDocumentService documents) {
        List<DocumentInfo> docs = new ArrayList<>();
        docs.add(new DocumentInfo(BidDocumentService.BODY, "공고 본문", "공고 본문", true, detail.bodyText().length(),
                null, BidTextStructure.outline(detail.bodyText()), detail.url()));
        int preloaded = 0;
        for (BidAttachment attachment : detail.attachments()) {
            boolean preload = BidDocumentService.isSupported(attachment.name())
                    && preloaded++ < MAX_PRELOADED_ATTACHMENTS;
            docs.add(describe(detail, attachment, preload, documents));
        }
        return List.copyOf(docs);
    }

    /**
     * 첨부를 미리 열어 읽을 수 있는지, 길이와 목차를 확인한다. 손상된 파일이나 확장자와 내용이 다른 파일(예: .hwpx인 PDF)이 있어, 모델이 직접
     * 열어 보다가 오류를 만나는 대신 처음부터 읽을 수 없는 이유를 알게 한다. 연 문서는 캐시되므로 이후 검색·읽기에서 다시 내려받지 않는다.
     */
    private static DocumentInfo describe(BidDetail detail, BidAttachment attachment, boolean preload,
            BidDocumentService documents) {
        String kind = kind(attachment.name());
        if (!BidDocumentService.isSupported(attachment.name())) {
            return new DocumentInfo(attachment.fileNo(), attachment.name(), kind, false, null, "HWP·HWPX 외 형식",
                    List.of(), attachment.url());
        }
        if (!preload) {
            return new DocumentInfo(attachment.fileNo(), attachment.name(), kind, true, null, null, List.of(),
                    attachment.url());
        }
        try {
            BidDocument doc = documents.document(detail.bcIdx(), attachment.fileNo());
            return new DocumentInfo(attachment.fileNo(), attachment.name(), kind, true, doc.text().length(), null,
                    BidTextStructure.outline(doc.text()), attachment.url());
        }
        catch (RuntimeException ex) {
            String reason = ex instanceof ExternalApiException ? ex.getMessage()
                    : "문서를 여는 중 오류 (" + ex.getClass().getSimpleName() + ")";
            return new DocumentInfo(attachment.fileNo(), attachment.name(), kind, false, null, reason, List.of(),
                    attachment.url());
        }
    }

    static String kind(String fileName) {
        String name = fileName == null ? "" : fileName.replaceAll("\\s+", "");
        if (name.contains("제안요청") || name.toUpperCase(Locale.ROOT).contains("RFP")) {
            return "제안요청서";
        }
        if (name.contains("과업지시") || name.contains("과업내용")) {
            return "과업지시서";
        }
        if (name.contains("공고")) {
            return "공고서";
        }
        return "기타 첨부";
    }

    private BidDocument recordDocument(String tool, BidDocument doc) {
        state.addSource(new Source(doc.url(), doc.name(), Source.SourceType.DOCUMENT, clock.instant()));
        state.addObservation(new Observation(tool, doc.name(), doc.url(), ToolExecutor.excerpt(doc.text(), 300)));
        return doc;
>>>>>>> a0682fd69f4248149c517fbf347aa3f7335ace72
    }

    private <T> ToolResult<T> execute(String tool, Object arguments, String input,
            Supplier<Output<T>> action, Function<T, String> summary) {
        return toolExecutor.execute(state, Agent.BID, noticeId, tool, arguments, input, action, summary);
    }
}
