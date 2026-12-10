package com.example.research.bid;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.example.research.bid.BidMatcher.Match;
import com.example.research.bid.BidProfileStore.BidProfile;
import com.example.research.bid.NiaBidParser.BidDetail;

class BidMatcherTest {

    private final BidProfile profile = new BidProfile(List.of("ai", "클라우드", "웹"), List.of("임차"));

    @Test
    void matchesKeywordsInTitleAndOverviewOnly() {
        BidDetail detail = detail("2027년 AI 민원 플랫폼 운영", """
                1. 입찰개요
                ○ | 세부품명: | 클라우드서비스
                ○ | 사업금액: | 228,684,820원(부가가치세 포함)
                2. 입찰(개찰) 일시 및 장소
                ○ | 제안서ㆍ가격 전자입찰서 제출 마감일시: | 2026/12/18 10:00
                3. 입찰참가자격
                ○ 웹 사이트에서 확인되지 않으면 참가자격이 없습니다.""");

        Match match = BidMatcher.match(detail, profile).orElseThrow();

        // 대소문자를 무시하고, 3절의 공통 문구에 있는 '웹'은 매칭하지 않는다.
        assertThat(match.matched()).containsExactly("ai", "클라우드");
        assertThat(match.deadline()).isEqualTo(LocalDateTime.of(2026, 12, 18, 10, 0));
        assertThat(match.budget()).isEqualTo("사업금액 228,684,820원(부가가치세 포함)");
    }

    @Test
    void excludesNoticesWithExcludedKeywordsOrNoMatch() {
        assertThat(BidMatcher.match(detail("클라우드 서버 임차", "1. 입찰개요"), profile)).isEmpty();
        assertThat(BidMatcher.match(detail("청사 시설 관리", "1. 입찰개요\n2. 일정\n클라우드"), profile)).isEmpty();
        assertThat(BidMatcher.excludedByTitle("다기능복합기 임차", profile)).isTrue();
    }

    @Test
    void parsesDeadlineFormats() {
        assertThat(BidMatcher.deadline("입찰서 제출 마감일시: 2026.12.18(금) 14:00"))
                .isEqualTo(LocalDateTime.of(2026, 12, 18, 14, 0));
        assertThat(BidMatcher.deadline("제출 마감 일시 : 2026-12-18")).isEqualTo(LocalDateTime.of(2026, 12, 18, 23, 59));
        assertThat(BidMatcher.deadline("마감일시 미정")).isNull();
    }

    @Test
    void readsDeadlineFromNiaScheduleTableAndDisclosurePeriod() {
        // NIA 자체 공고: 표의 <br>이 줄바꿈으로 바뀐 형태. 공고기간보다 '까지'로 끝나는 제출 기간을 우선한다.
        String niaNotice = """
                1. 입찰에 부치는 사항
                ○ 사 업 예 산 | : 99,362,894원(부가세 포함)
                구 분 | 공고기간 | 입찰참가등록 | 제안서 및 가격입찰서 접수 | 제안서 평가
                날 짜 | 2026.11.23.(월)
                ~ 12.04.(금) | 2026.12.03.(목) 18:00까지 | 2026.12.02.(수) 10:00
                ~ 12.04.(금) 10:00까지 | 2026.12.10.(목)
                2. 세부 규격 및 방법""";
        assertThat(BidMatcher.deadline(niaNotice)).isEqualTo(LocalDateTime.of(2026, 12, 4, 10, 0));
        assertThat(BidMatcher.budget(niaNotice)).isEqualTo("사업예산 99,362,894원(부가세 포함)");

        String disclosure = "o 공개기간 : 2026. 11. 17.(화) ~ 2026. 11. 22.(일), 5일간";
        assertThat(BidMatcher.deadline(disclosure)).isEqualTo(LocalDateTime.of(2026, 11, 22, 23, 59));
        assertThat(BidMatcher.deadline("공고기간 2026.12.28.(월) ~ 01.08.(금)"))
                .isEqualTo(LocalDateTime.of(2027, 1, 8, 23, 59));
    }

    private static BidDetail detail(String title, String body) {
        return new BidDetail("1", title, LocalDate.of(2026, 12, 9), "재무관리팀", "https://nia/1", body, List.of());
    }
}
