package com.example.research.bid;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * NIA 입찰공고 분석·추천 설정.
 *
 * @param enabled          키워드 추천 예약 실행 사용 여부. 꺼도 웹 화면·API로 실행할 수 있다.
 * @param scanDays         추천 후보를 찾을 때 볼 공고 등록 기간(일). 이 기간 안에서 마감 전 공고만 추천한다.
 * @param maxPerRun        추천 1회 실행에서 새로 분석할 최대 공고 수. 나머지는 다음 실행에서 분석한다.
 * @param includeKeywords  관심 키워드 기본값. 웹 화면에서 저장하면 저장된 값을 우선한다.
 * @param excludeKeywords  제외 키워드 기본값
 * @param requestInterval  공고 상세 페이지를 연속으로 조회할 때 요청 간격 (게시판 서버 부하 방지)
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
        @DefaultValue("30") int scanDays,
        @DefaultValue("5") int maxPerRun,
        List<String> includeKeywords,
        List<String> excludeKeywords,
        @DefaultValue("300ms") Duration requestInterval,
        @DefaultValue("reports/bids") Path outputDir,
        @DefaultValue("31457280") int maxDownloadBytes,
        @DefaultValue("300000") int maxDocumentChars) {

    public NiaBidProperties {
        includeKeywords = includeKeywords == null ? List.of() : List.copyOf(includeKeywords);
        excludeKeywords = excludeKeywords == null ? List.of() : List.copyOf(excludeKeywords);
    }
}
