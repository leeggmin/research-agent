package com.example.research.bid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.example.research.service.ExternalApiException;

class HwpxTextExtractorTest {

    private static final String NS = "xmlns:hs=\"http://www.hancom.co.kr/hwpml/2011/section\" "
            + "xmlns:hp=\"http://www.hancom.co.kr/hwpml/2011/paragraph\"";

    @Test
    void extractsParagraphsAndTableCellsInSectionOrder() throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("mimetype", "application/hwp+zip");
        // 일부러 section1을 먼저 넣어 번호 순서대로 읽는지 확인한다.
        entries.put("Contents/section1.xml", section("<hp:p><hp:run><hp:t>2장</hp:t></hp:run></hp:p>"));
        entries.put("Contents/section0.xml", section("""
                <hp:p><hp:run><hp:t>사업 개요</hp:t></hp:run></hp:p>
                <hp:p><hp:run><hp:t>사업기간:</hp:t><hp:tab/><hp:t>계약일로부터 3개월</hp:t></hp:run></hp:p>
                <hp:p><hp:run><hp:tbl><hp:tr>
                  <hp:tc><hp:subList><hp:p><hp:run><hp:t>항목</hp:t></hp:run></hp:p></hp:subList></hp:tc>
                  <hp:tc><hp:subList><hp:p><hp:run><hp:t>내용 &amp; 비고</hp:t></hp:run></hp:p></hp:subList></hp:tc>
                </hp:tr></hp:tbl></hp:run></hp:p>"""));
        entries.put("Preview/PrvText.txt", "미리보기는 무시");

        String text = HwpxTextExtractor.extract(zip(entries), 10_000);

        assertThat(text).isEqualTo("사업 개요\n사업기간: 계약일로부터 3개월\n항목\n내용 & 비고\n2장");
        assertThat(HwpxTextExtractor.extract(zip(entries), 4)).isEqualTo("사업 개");
    }

    @Test
    void rejectsFilesThatAreNotHwpx() {
        assertThatThrownBy(() -> HwpxTextExtractor.extract("<html>오류</html>".getBytes(StandardCharsets.UTF_8), 1000))
                .isInstanceOf(ExternalApiException.class);
        assertThatThrownBy(() -> HwpxTextExtractor.extract(zip(Map.of("mimetype", "x")), 1000))
                .isInstanceOf(ExternalApiException.class).hasMessageContaining("section");
    }

    @Test
    void explainsLegacyHwpAndPdfFilesNamedHwpx() {
        byte[] ole = { (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1, 0, 0 };
        assertThatThrownBy(() -> HwpxTextExtractor.extract(ole, 1000))
                .isInstanceOf(ExternalApiException.class).hasMessageContaining("구형 HWP");
        assertThatThrownBy(() -> HwpxTextExtractor.extract("%PDF-1.7".getBytes(StandardCharsets.US_ASCII), 1000))
                .isInstanceOf(ExternalApiException.class).hasMessageContaining("PDF");
    }

    @Test
    void doesNotResolveExternalEntities(@TempDir Path dir) throws IOException {
        Path secret = Files.writeString(dir.resolve("secret.txt"), "TOP-SECRET");
        String xml = "<?xml version=\"1.0\"?><!DOCTYPE hs:sec [<!ENTITY xxe SYSTEM \"" + secret.toUri() + "\">]>"
                + section("<hp:p><hp:run><hp:t>본문&xxe;</hp:t></hp:run></hp:p>");
        byte[] hwpx = zip(Map.of("Contents/section0.xml", xml));

        String text;
        try {
            text = HwpxTextExtractor.extract(hwpx, 1000);
        }
        catch (ExternalApiException ex) {
            text = "";
        }
        assertThat(text).doesNotContain("TOP-SECRET");
    }

    private static String section(String body) {
        return "<hs:sec " + NS + ">" + body + "</hs:sec>";
    }

    private static byte[] zip(Map<String, String> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, String> e : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
