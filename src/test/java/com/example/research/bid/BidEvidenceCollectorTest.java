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
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;

import com.example.research.bid.NiaBidParser.BidAttachment;
import com.example.research.bid.NiaBidParser.BidDetail;
import com.example.research.config.ResearchProperties;
import com.example.research.state.ResearchRunState;
import com.example.research.state.Source;

class BidEvidenceCollectorTest {

    private static final String BODY = """
            1. 입찰개요
            ○ | 사업금액: | 228,684,820원(부가가치세 포함)
            3. 입찰참가자격
            ○ | 소프트웨어사업자(컴퓨터관련서비스사업, 업종코드 1468) 업종을 등록한 업체
            ○ | 중소기업기본법 제2조에 따른 중소기업
            """ + "기타 안내\n".repeat(400);
    /** 서명만 있고 내용이 깨진 구형 HWP: 읽을 수 없는 첨부로 표시돼야 한다. */
    private static final byte[] LEGACY_HWP = { (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A,
            (byte) 0xE1 };

    private final NiaBidClient client = mock(NiaBidClient.class);
    private final Clock clock = Clock.systemUTC();
    private final ResearchRunState state = new ResearchRunState("run-1", "q",
            new ResearchProperties.Agent(3, 20, Duration.ofSeconds(30), Duration.ZERO, 4, 10), clock);
    private final BidEvidenceCollector collector = new BidEvidenceCollector(new BidDocumentService(client, properties()),
            clock);

    @Test
    void includesWholeBodyAndSelectedRfpChaptersAndListsTheRest() {
        List<String> rfp = new ArrayList<>(List.of("1. 사업개요", "AI 플랫폼 운영", "2. 평가방법", "기술 90%, 가격 10%",
                "3. 요구사항 상세", "요구사항 고유번호", "SFR-001", "요구사항 명칭", "회원 관리", "요구사항 고유번호", "SFR-002",
                "요구사항 명칭", "교육 운영"));
        rfp.add("세부 설명 ".repeat(3_000));
        when(client.detail("30270")).thenReturn(new BidDetail("30270", "플랫폼 운영", LocalDate.of(2026, 12, 9), "재무관리팀",
                "https://nia/30270", BODY, List.of(
                        new BidAttachment("1", "공고서(국가SW)_플랫폼.hwpx", "https://nia/f1"),
                        new BidAttachment("2", "제안요청서_플랫폼_운영.hwpx", "https://nia/f2"))));
        when(client.download("30270", "1")).thenReturn(LEGACY_HWP);
        when(client.download("30270", "2")).thenReturn(hwpx(rfp.toArray(String[]::new)));

        String evidence = collector.collect("30270", state);

        assertThat(evidence)
                .contains("docId=1 · 공고서 · 공고서(국가SW)_플랫폼.hwpx · 읽을 수 없음: ", "HWP 문서를 열 수 없습니다")
                .contains("## 공고 본문 (docId=body", "업종코드 1468", "중소기업기본법")
                .contains("### 요구사항 목록 (고유번호 명칭, 2개)\nSFR-001 회원 관리\nSFR-002 교육 운영")
                .contains("### 1. 사업개요 @0", "AI 플랫폼 운영", "### 2. 평가방법 @", "기술 90%, 가격 10%")
                .contains("## 근거에 넣지 않은 장", "docId=2 · 3. 요구사항 상세 @")
                .doesNotContain("세부 설명 세부 설명");
        assertThat(state.sources()).extracting(Source::url).containsExactly("https://nia/30270", "https://nia/f2");
        // 근거 수집은 모델의 도구 호출 예산을 쓰지 않는다.
        assertThat(state.toolCalls()).isZero();
    }

    @Test
    void usesDocumentStartWhenRfpHasNoRecognizableChapters() {
        when(client.detail("7")).thenReturn(new BidDetail("7", "운영", null, null, "https://nia/7", BODY,
                List.of(new BidAttachment("1", "과업지시서.hwpx", "https://nia/f1"))));
        when(client.download("7", "1")).thenReturn(hwpx("과업 범위는 데이터 수집과 가공이다."));

        String evidence = collector.collect("7", state);

        assertThat(evidence).contains("## 과업지시서 (docId=1", "### 문서 앞부분 @0", "과업 범위는 데이터 수집과 가공이다.");
    }

    @Test
    void truncatesLongBodyAndPointsToTheRemainder() {
        String longBody = "1. 입찰개요\n" + "가".repeat(BidEvidenceCollector.MAX_BODY_CHARS + 500);
        when(client.detail("8")).thenReturn(new BidDetail("8", "운영", null, null, "https://nia/8", longBody, List.of()));

        String evidence = collector.collect("8", state);

        assertThat(evidence).contains("중 앞 24,000자)", "docId=body · 공고 본문 나머지 @24000");
    }

    private static NiaBidProperties properties() {
        return new NiaBidProperties(true, "0 30 9 * * *", "Asia/Seoul", "https://www.nia.or.kr", "78336", 30, 5,
                List.of("AI"), List.of(), Duration.ZERO, Path.of("build/unused"), 1_000_000, 100_000);
    }

    static byte[] hwpx(String... paragraphs) {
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
