package com.example.research.bid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import com.example.research.bid.NiaBidParser.BidAttachment;
import com.example.research.bid.NiaBidParser.BidDetail;
import com.example.research.bid.NiaBidParser.BidNotice;
import com.example.research.bid.NiaBidParser.BidPage;

class NiaBidParserTest {

    private static final String BASE = "https://www.nia.or.kr";

    @Test
    void parsesNoticeListWithPaging() throws IOException {
        BidPage page = NiaBidParser.parseList(fixture("list.html"), BASE, "78336");

        assertThat(page.totalCount()).isEqualTo(9222);
        assertThat(page.page()).isEqualTo(1);
        assertThat(page.totalPages()).isEqualTo(923);
        assertThat(page.notices()).containsExactly(
                new BidNotice("30270", "[조달입찰공고] 2027년 온라인 디지털배움터 플랫폼 운영·유지보수", LocalDate.of(2026, 12, 9),
                        "재무관리팀", true, BASE + "/site/nia_kor/ex/bbs/View.do?cbIdx=78336&bcIdx=30270&parentSeq=30270"),
                new BidNotice("30101", "[공고] 첨부 없는 공고", LocalDate.of(2026, 12, 1), "계약팀", false,
                        BASE + "/site/nia_kor/ex/bbs/View.do?cbIdx=78336&bcIdx=30101&parentSeq=30101"));
    }

    @Test
    void readsCountFromSearchResultHeader() {
        String html = """
                <span class="search_num"><em>‘2027년 3건’</em> 키워드로 <em>182</em>건이 조회되었습니다. (2페이지 / 19페이지)</span>
                """;

        BidPage page = NiaBidParser.parseList(html, BASE, "78336");

        assertThat(page.totalCount()).isEqualTo(182);
        assertThat(page.page()).isEqualTo(2);
        assertThat(page.totalPages()).isEqualTo(19);
    }

    @Test
    void parsesDetailWithAttachmentsAndTableBody() throws IOException {
        BidDetail detail = NiaBidParser.parseDetail(fixture("detail.html"), BASE, "78336", "30270");

        assertThat(detail.title()).isEqualTo("[조달입찰공고] 2027년 온라인 디지털배움터 플랫폼 운영·유지보수");
        assertThat(detail.postedDate()).isEqualTo(LocalDate.of(2026, 12, 9));
        assertThat(detail.department()).isEqualTo("재무관리팀");
        assertThat(detail.attachments()).containsExactly(
                new BidAttachment("1", "공고서_디지털배움터.hwpx",
                        BASE + "/common/board/Download.do?bcIdx=30270&cbIdx=78336&fileNo=1"),
                new BidAttachment("2", "제안요청서_디지털배움터.hwpx",
                        BASE + "/common/board/Download.do?bcIdx=30270&cbIdx=78336&fileNo=2"));
        assertThat(detail.bodyText()).isEqualTo("""
                1. 입찰개요
                ○ | 입찰공고번호: | R26BK01881450-000
                ○ | 사업금액: | 228,684,820원(부가가치세 포함)
                3. 입찰참가자격""");
    }

    @Test
    void rejectsPagesThatAreNotNoticeDetails() {
        assertThatThrownBy(() -> NiaBidParser.parseDetail("<html><body>오류</body></html>", BASE, "78336", "1"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static String fixture(String name) throws IOException {
        return new ClassPathResource("nia/" + name).getContentAsString(StandardCharsets.UTF_8);
    }
}
