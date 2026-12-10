package com.example.research.bid;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** {@code research.bid.enabled=true}일 때 정해진 시각에 새 입찰공고를 찾아 분석하는 트리거. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "research.bid", name = "enabled", havingValue = "true")
public class BidScheduler {

    private static final Logger log = LoggerFactory.getLogger(BidScheduler.class);

    private final BidAnalysisService service;

    public BidScheduler(BidAnalysisService service, NiaBidProperties properties) {
        this.service = service;
        log.info("NIA 입찰공고 자동 분석 예약: cron='{}' zone={} 최근 {}일, 1회 최대 {}건", properties.cron(), properties.zone(),
                properties.lookbackDays(), properties.maxPerRun());
    }

    @Scheduled(cron = "${research.bid.cron:0 30 9 * * *}", zone = "${research.bid.zone:Asia/Seoul}")
    void analyzeNewNotices() {
        try {
            List<String> analyzed = service.analyzeNew();
            log.info("NIA 입찰공고 자동 분석 완료: {}건 {}", analyzed.size(), analyzed);
        }
        catch (RuntimeException ex) {
            // 예외를 삼켜 다음 예약 실행이 계속되도록 한다.
            log.error("NIA 입찰공고 자동 분석 실패", ex);
        }
    }
}
