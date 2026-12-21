package com.example.research.bid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;

import com.example.research.bid.BidDocument.SearchResult;
import com.example.research.bid.BidTools.DocumentInfo;
import com.example.research.bid.BidTools.NoticeInfo;
import com.example.research.bid.NiaBidParser.BidAttachment;
import com.example.research.bid.NiaBidParser.BidDetail;
import com.example.research.config.ResearchProperties;
import com.example.research.state.ResearchRunState;
import com.example.research.tool.ToolResult;

class BidToolsTest {

    private static final String BODY = """
            1. 입찰개요
            ○ | 사업금액: | 228,684,820원(부가가치세 포함)
            ※ 투찰금액은 사업기간 2027. 1. 1. ~ 2027. 4. 30.로 산정
            2. 입찰(개찰) 일시 및 장소
            ○ | 제안서ㆍ가격 전자입찰서 제출 마감일시: | 2026/12/18 10:00
            3. 입찰참가자격
            ○ | 소프트웨어사업자(컴퓨터관련서비스사업) 업종을 등록한 업체
            """;
    /** 서명만 있고 내용이 깨진 구형 HWP: 읽을 수 없는 첨부로 표시돼야 한다. */
    private static final byte[] LEGACY_HWP = { (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A,
            (byte) 0xE1 };

    private final NiaBidClient client = mock(NiaBidClient.class);
    private final Clock clock = Clock.systemUTC();
    private final ResearchRunState state = new ResearchRunState("run-1", "q",
            new ResearchProperties.Agent(12, 20, Duration.ofSeconds(30), Duration.ZERO, 4, 10), clock);
    private final BidTools tools = new BidTools(state, new BidDocumentService(client, properties()), clock);

    @Test
    void noticeReportsOverviewDocumentKindsReadabilityAndOutlines() {
        when(client.detail("30270")).thenReturn(new BidDetail("30270", "플랫폼 운영", LocalDate.of(2026, 12, 9), "재무관리팀",
                "https://nia/30270", BODY, List.of(
                        new BidAttachment("1", "공고서(국가SW)_플랫폼.hwpx", "https://nia/f1"),
                        new BidAttachment("2", "제안요청서_플랫폼_운영.hwpx", "https://nia/f2"),
                        new BidAttachment("3", "가격내역서.xlsx", "https://nia/f3"))));
        when(client.download("30270", "1")).thenReturn(LEGACY_HWP);
        when(client.download("30270", "2")).thenReturn(hwpx("1. 사업개요", "운영 범위", "2. 평가방법", "기술 90%"));

        ToolResult<NoticeInfo> result = tools.getBidNotice("30270");

        NoticeInfo info = result.data();
        assertThat(result.status()).isEqualTo(ToolResult.OK);
        assertThat(info.overview()).containsEntry("사업금액", "228,684,820원(부가가치세 포함)")
                .containsEntry("제안서ㆍ가격 전자입찰서 제출 마감일시", "2026/12/18 10:00");
        assertThat(info.overviewNotes()).singleElement().asString().contains("2027. 4. 30.");
        assertThat(info.bodyPreview()).isNull();
        assertThat(info.documents()).extracting(DocumentInfo::docId, DocumentInfo::kind, DocumentInfo::readable)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("body", "공고 본문", true),
                        org.assertj.core.groups.Tuple.tuple("1", "공고서", false),
                        org.assertj.core.groups.Tuple.tuple("2", "제안요청서", true),
                        org.assertj.core.groups.Tuple.tuple("3", "기타 첨부", false));
        assertThat(info.documents().get(0).outline()).contains("3. 입찰참가자격 @" + BODY.indexOf("3. 입찰참가자격"));
        assertThat(info.documents().get(1).unreadableReason()).contains("HWP 문서를 열 수 없습니다");
        assertThat(info.documents().get(2).chars()).isPositive();
        assertThat(info.documents().get(2).outline()).containsExactly("1. 사업개요 @0", "2. 평가방법 @14");
        // 첨부를 미리 열어 보는 것은 도구 호출 1회로만 계산한다.
        assertThat(state.toolCalls()).isEqualTo(1);
    }

    @Test
    void fallsBackToBodyPreviewWhenOverviewFormatIsUnknown() {
        when(client.detail("7")).thenReturn(new BidDetail("7", "안내", null, null, "https://nia/7", "자세한 내용은 첨부를 확인하세요.",
                List.of()));

        NoticeInfo info = tools.getBidNotice("7").data();

        assertThat(info.overview()).isEmpty();
        assertThat(info.bodyPreview()).isEqualTo("자세한 내용은 첨부를 확인하세요.");
    }

    @Test
    void searchSplitsCommaSeparatedKeywordsInsideList() {
        when(client.detail("30270")).thenReturn(new BidDetail("30270", "플랫폼 운영", null, null, "https://nia/30270", BODY,
                List.of()));

        SearchResult result = tools.searchBidDocument("30270", "body", List.of("사업금액, 입찰참가자격", "없는말")).data();

        assertThat(result.passages()).isNotEmpty();
        assertThat(result.notFound()).containsExactly("없는말");
    }

    private static NiaBidProperties properties() {
        return new NiaBidProperties(true, "0 30 9 * * *", "Asia/Seoul", "https://www.nia.or.kr", "78336", 30, 5,
                List.of("AI"), List.of(), Duration.ZERO, Path.of("build/unused"), 1_000_000, 100_000);
    }

    private static byte[] hwpx(String... paragraphs) {
        StringBuilder xml = new StringBuilder("<hs:sec xmlns:hs=\"http://www.hancom.co.kr/hwpml/2011/section\" "
                + "xmlns:hp=\"http://www.hancom.co.kr/hwpml/2011/paragraph\">");
        for (String p : paragraphs) {
            xml.append("<hp:p><hp:run><hp:t>").append(p).append("</hp:t></hp:run></hp:p>");
        }
        xml.append("</hs:sec>");
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("Contents/section0.xml"));
            zip.write(xml.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.finish();
            return bytes.toByteArray();
        }
        catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
