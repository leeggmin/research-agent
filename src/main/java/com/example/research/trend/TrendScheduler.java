package com.example.research.trend;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import com.example.research.trend.TrendReportService.TrendRunResult;

/** {@code research.trend.enabled=true}일 때 정해진 시각에 기술 동향 조사를 시작하는 트리거. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "research.trend", name = "enabled", havingValue = "true")
public class TrendScheduler {

    private static final Logger log = LoggerFactory.getLogger(TrendScheduler.class);

    private final TrendReportService service;

    public TrendScheduler(TrendReportService service, TrendProperties properties) {
        this.service = service;
        log.info("기술 동향 조사 예약: cron='{}' zone={} 주제={}", properties.cron(), properties.zone(), properties.topics());
    }

    @Scheduled(cron = "${research.trend.cron:0 0 9 * * *}", zone = "${research.trend.zone:Asia/Seoul}")
    void runDailyReport() {
        try {
            TrendRunResult result = service.runNow();
            log.info("예약된 기술 동향 조사 완료: {} ({})", result.fileName(), result.status());
        }
        catch (RuntimeException ex) {
            // 예외를 삼켜 다음 예약 실행이 계속되도록 한다.
            log.error("예약된 기술 동향 조사 실패", ex);
        }
    }
}
