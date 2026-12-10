package com.example.research.trend;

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
import org.springframework.web.bind.annotation.RestController;

import com.example.research.agent.TooManyConcurrentRunsException;
import com.example.research.trend.TrendReportService.TrendReportFile;
import com.example.research.trend.TrendReportService.TrendRunResult;

@RestController
@RequestMapping("/api/trends")
public class TrendController {

    public record TrendOverview(boolean scheduled, String cron, String zone, String timeRange, List<String> topics,
            List<TrendReportFile> reports) {
    }

    private static final MediaType MARKDOWN = MediaType.parseMediaType("text/markdown;charset=UTF-8");

    private final TrendReportService service;
    private final TrendProperties properties;

    public TrendController(TrendReportService service, TrendProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @GetMapping
    public TrendOverview overview() {
        return new TrendOverview(properties.enabled(), properties.cron(), properties.zone(), properties.timeRange(),
                properties.topics(), service.list());
    }

    /** 예약 시각을 기다리지 않고 즉시 실행한다(동기). */
    @PostMapping("/run")
    public TrendRunResult run() {
        return service.runNow();
    }

    @GetMapping("/{fileName}")
    public ResponseEntity<String> report(@PathVariable String fileName) {
        return service.read(fileName)
                .map(body -> ResponseEntity.ok().contentType(MARKDOWN).body(body))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @ExceptionHandler(TooManyConcurrentRunsException.class)
    ProblemDetail handleTooManyRuns(TooManyConcurrentRunsException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage());
    }
}
