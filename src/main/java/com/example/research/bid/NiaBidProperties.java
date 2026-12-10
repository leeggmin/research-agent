package com.example.research.bid;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * NIA 입찰공고 분석 설정.
 *
 * @param enabled          새 공고 자동 분석 예약 사용 여부. 꺼도 웹 화면·API로 개별 분석할 수 있다.
 * @param lookbackDays     자동 분석 대상: 오늘을 포함해 며칠 전 등록 공고까지 볼지 (1이면 어제·오늘)
 * @param maxPerRun        자동 분석 1회에 분석할 최대 공고 수
 * @param maxDownloadBytes 첨부파일 다운로드 최대 크기
 * @param maxDocumentChars 문서에서 추출할 최대 글자 수
 */
@ConfigurationProperties(prefix = "research.bid")
public record NiaBidProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("0 30 9 * * *") String cron,
        @DefaultValue("Asia/Seoul") String zone,
        @DefaultValue("https://www.nia.or.kr") String baseUrl,
        @DefaultValue("78336") String boardId,
        @DefaultValue("1") int lookbackDays,
        @DefaultValue("5") int maxPerRun,
        @DefaultValue("reports/bids") Path outputDir,
        @DefaultValue("31457280") int maxDownloadBytes,
        @DefaultValue("300000") int maxDocumentChars) {
}
