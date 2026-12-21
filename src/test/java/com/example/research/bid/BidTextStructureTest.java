package com.example.research.bid;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class BidTextStructureTest {

    private static final String BODY = """
            *** 세부사항은 반드시 첨부파일을 확인하시길 바랍니다.
            1. 입찰개요
            ○ | 입찰공고번호: | R26BK01881450-000
            ○ | 계약방법: | 제한경쟁입찰
            ○ | 사업금액: | 228,684,820원(부가가치세 포함)
            ○ | 추정가격: | 207,895,291원(부가가치세 제외)
            ※ 투찰금액은 사업기간 2027. 1. 1. ~ 2027. 4. 30.로 산정하여 투찰하시기 바랍니다.
            2. 입찰(개찰) 일시 및 장소
            ○ | 제안서ㆍ가격 전자입찰서 제출 마감일시: | 2026/12/18 10:00
            ○ | 개찰일시: 제안서 평가 완료 후
            ◇ | 사업예산 및 입찰금액은 부가가치세를 포함한 가격입니다.
            3. 입찰참가자격
            ○ | 업종: | 소프트웨어사업자
            3-1. 제출서류
            2027. 1. 1. 부터 적용
            1. | 표 안의 번호 줄
            4. 공지사항
            """;

    @Test
    void extractsRequirementIdsAndNamesInBothRfpTableLayouts() {
        String text = """
                요구사항 고유번호
                 COR-001
                요구사항 명칭
                 인프라 유지보수
                요구사항 번호
                MPR-001
                요구사항 분류
                운영 및 유지 요구사항
                요구사항 명칭
                유지관리 일반사항
                요구사항 고유번호 COR-001 요구사항 명칭 중복 항목
                """;

        assertThat(BidTextStructure.requirements(text)).containsExactly("COR-001 인프라 유지보수", "MPR-001 유지관리 일반사항");
    }

    @Test
    void sectionsKeepOffsetsWithoutOutlineLimit() {
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= BidTextStructure.MAX_OUTLINE + 5; i++) {
            text.append(i % 50 + 1).append(". 제목").append(i).append('\n').append("내용\n");
        }

        BidTextStructure.Sections sections = BidTextStructure.sections(text.toString());

        assertThat(sections.fromToc()).isFalse();
        assertThat(sections.headings()).hasSize(BidTextStructure.MAX_OUTLINE + 5);
        assertThat(sections.headings().get(1)).isEqualTo(new BidTextStructure.Heading("3. 제목2", text.indexOf("3. 제목2\n")));
        assertThat(BidTextStructure.outline(text.toString())).hasSize(BidTextStructure.MAX_OUTLINE + 1)
                .last().asString().startsWith("…(이하 생략");
    }

    @Test
    void parsesNoticeOverviewItemsAndNotesBeforeQualificationSection() {
        BidTextStructure.Overview overview = BidTextStructure.overview(BODY);

        assertThat(overview.overview()).containsExactly(
                entry("입찰공고번호", "R26BK01881450-000"),
                entry("계약방법", "제한경쟁입찰"),
                entry("사업금액", "228,684,820원(부가가치세 포함)"),
                entry("추정가격", "207,895,291원(부가가치세 제외)"),
                entry("제안서ㆍ가격 전자입찰서 제출 마감일시", "2026/12/18 10:00"),
                entry("개찰일시", "제안서 평가 완료 후"));
        assertThat(overview.notes()).containsExactly("※ 투찰금액은 사업기간 2027. 1. 1. ~ 2027. 4. 30.로 산정하여 투찰하시기 바랍니다.");
    }

    @Test
    void returnsEmptyOverviewForUnknownFormat() {
        assertThat(BidTextStructure.overview("사업 안내\n자세한 내용은 첨부 참조").isEmpty()).isTrue();
    }

    @Test
    void outlinesHeadingsWithOffsetsWhenNoTableOfContents() {
        assertThat(BidTextStructure.outline(BODY)).containsExactly(
                "1. 입찰개요 @" + BODY.indexOf("1. 입찰개요"),
                "2. 입찰(개찰) 일시 및 장소 @" + BODY.indexOf("2. 입찰(개찰)"),
                "3. 입찰참가자격 @" + BODY.indexOf("3. 입찰참가자격"),
                "3-1. 제출서류 @" + BODY.indexOf("3-1. 제출서류"),
                "4. 공지사항 @" + BODY.indexOf("4. 공지사항"));
    }

    @Test
    void locatesTableOfContentsEntriesInDocumentBody() {
        String rfp = """
                제 안 요 청 서
                목 차
                Ⅰ. 사업 개요
                1. 사업개요   1
                2. 추진배경   2
                3. 주요과업   3
                Ⅱ. 안내 사항
                1. 입찰 방식   5
                2. 제안서 평가방법   6
                3. 사라진 절   7
                서식 목록
                1. 사업개요
                사업명: 플랫폼 운영
                2. 추진배경 및 필요성
                배경 설명
                3. 주요과업
                과업 설명
                1. 입찰 방식
                제한경쟁
                2. 제안서 평가방법
                기술 90%, 가격 10%
                """ + "평가 세부 내용\n".repeat(150) + """
                4. 투입인력 현황 표 2
                """;

        assertThat(BidTextStructure.outline(rfp)).containsExactly(
                "Ⅰ. 사업 개요",
                "1. 사업개요 @" + rfp.indexOf("1. 사업개요\n"),
                "2. 추진배경 @" + rfp.indexOf("2. 추진배경 및"),
                "3. 주요과업 @" + rfp.indexOf("3. 주요과업\n"),
                "Ⅱ. 안내 사항",
                "1. 입찰 방식 @" + rfp.indexOf("1. 입찰 방식\n"),
                "2. 제안서 평가방법 @" + rfp.indexOf("2. 제안서 평가방법\n"),
                "3. 사라진 절");
    }

    private static java.util.Map.Entry<String, String> entry(String key, String value) {
        return java.util.Map.entry(key, value);
    }
}
