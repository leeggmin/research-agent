package com.example.research.bid;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.research.agent.TooManyConcurrentRunsException;
import com.example.research.bid.BidAnalysisService.AnalysisFile;
import com.example.research.bid.NiaBidParser.BidNotice;
import com.example.research.bid.NiaBidParser.BidPage;
import com.example.research.dto.ResearchResponse;
import com.example.research.service.ExternalApiException;

@RestController
@RequestMapping("/api/bids")
public class BidController {

    public record NoticeRow(BidNotice notice, boolean analyzed) {
    }

    public record BidListResponse(int page, int totalPages, int totalCount, boolean scheduled, String cron, String zone,
            List<NoticeRow> notices) {
    }

    private static final MediaType MARKDOWN = MediaType.parseMediaType("text/markdown;charset=UTF-8");

    private final NiaBidClient client;
    private final BidAnalysisService service;
    private final NiaBidProperties properties;

    public BidController(NiaBidClient client, BidAnalysisService service, NiaBidProperties properties) {
        this.client = client;
        this.service = service;
        this.properties = properties;
    }

    /** NIA 게시판의 공고 목록을 그대로 조회한다 (LLM 사용 없음). */
    @GetMapping
    public BidListResponse list(@RequestParam(defaultValue = "1") int page,
            @RequestParam(required = false) String keyword) {
        BidPage result = client.list(page, keyword);
        List<NoticeRow> rows = result.notices().stream()
                .map(n -> new NoticeRow(n, service.isAnalyzed(n.bcIdx())))
                .toList();
        return new BidListResponse(result.page(), result.totalPages(), result.totalCount(), properties.enabled(),
                properties.cron(), properties.zone(), rows);
    }

    @GetMapping("/analyses")
    public List<AnalysisFile> analyses() {
        return service.listAnalyses();
    }

    /** 공고 문서를 에이전트가 분석한다 (동기, 수 분 걸릴 수 있음). */
    @PostMapping("/{bcIdx}/analysis")
    public ResearchResponse analyze(@PathVariable String bcIdx) {
        return service.analyze(bcIdx);
    }

    @GetMapping("/{bcIdx}/analysis")
    public ResponseEntity<String> analysis(@PathVariable String bcIdx) {
        return service.readAnalysis(bcIdx)
                .map(body -> ResponseEntity.ok().contentType(MARKDOWN).body(body))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @ExceptionHandler(TooManyConcurrentRunsException.class)
    ProblemDetail handleTooManyRuns(TooManyConcurrentRunsException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage());
    }

    @ExceptionHandler(ExternalApiException.class)
    ProblemDetail handleExternal(ExternalApiException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, ex.getMessage());
    }
}
