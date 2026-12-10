package com.example.research.bid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** {@code research.bid.enabled=true}일 때 정해진 시각에 관심 키워드로 공고를 찾아 추천하는 트리거. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "research.bid", name = "enabled", havingValue = "true")
public class BidScheduler {

    private static final Logger log = LoggerFactory.getLogger(BidScheduler.class);

    private final BidRecommendationService service;

    public BidScheduler(BidRecommendationService service, NiaBidProperties properties) {
        this.service = service;
        log.info("NIA 입찰공고 추천 예약: cron='{}' zone={} 최근 {}일, 1회 최대 {}건 분석", properties.cron(), properties.zone(),
                properties.scanDays(), properties.maxPerRun());
    }

    @Scheduled(cron = "${research.bid.cron:0 30 9 * * *}", zone = "${research.bid.zone:Asia/Seoul}")
    void recommend() {
        try {
            service.runNow();
        }
        catch (RuntimeException ex) {
            // 예외를 삼켜 다음 예약 실행이 계속되도록 한다.
            log.error("NIA 입찰공고 추천 실패", ex);
        }
    }
}
