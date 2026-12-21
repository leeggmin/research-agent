package com.example.research.bid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.example.research.service.ExternalApiException;

import kr.dogfoot.hwplib.object.HWPFile;
import kr.dogfoot.hwplib.object.bodytext.Section;
import kr.dogfoot.hwplib.object.bodytext.control.ControlHeader;
import kr.dogfoot.hwplib.object.bodytext.control.ControlTable;
import kr.dogfoot.hwplib.object.bodytext.control.ControlType;
import kr.dogfoot.hwplib.object.bodytext.control.table.Cell;
import kr.dogfoot.hwplib.object.bodytext.control.table.Row;
import kr.dogfoot.hwplib.object.bodytext.paragraph.Paragraph;
import kr.dogfoot.hwplib.tool.blankfilemaker.BlankFileMaker;
import kr.dogfoot.hwplib.writer.HWPWriter;

class HwpTextExtractorTest {

    @Test
    void putsEachParagraphAndTableCellOnItsOwnLineInDocumentOrder() throws UnsupportedEncodingException {
        HWPFile file = BlankFileMaker.make();
        Section section = file.getBodyText().getSectionList().get(0);
        paragraph(section, "1. 사업개요");
        Paragraph withTable = section.addNewParagraph();
        withTable.createText();
        withTable.getText().addString("표 앞");
        withTable.getText().addExtendCharForTable();
        withTable.getText().addString("표 뒤");
        withTable.createControlList();
        ControlTable table = (ControlTable) withTable.addNewControl(ControlType.Table);
        Row row = table.addNewRow();
        for (String value : new String[] { "사업금액", "228,684,820원" }) {
            Cell cell = row.addNewCell();
            Paragraph p = cell.getParagraphList().addNewParagraph();
            p.createText();
            p.getText().addString(value);
        }
        paragraph(section, "2. 평가방법");

        // hwplib 기본 추출기는 표 칸을 한 줄로 붙인다. 칸마다 줄을 바꿔야 장 제목과 항목을 찾을 수 있다.
        assertThat(HwpTextExtractor.text(file, 1_000))
                .isEqualTo("1. 사업개요\n표 앞\n사업금액\n228,684,820원\n표 뒤\n2. 평가방법");
    }

    @Test
    void readsTextInsideHeaderControls() throws UnsupportedEncodingException {
        // 머리말 같은 개체는 hwplib 추출기에 맡긴다. 문단 번호 머리 생성기를 null로 넘기면 NullPointerException이 나서
        // 문서 전체를 "읽을 수 없음"으로 처리했다 (NIA 30263 제안요청서).
        HWPFile file = BlankFileMaker.make();
        Section section = file.getBodyText().getSectionList().get(0);
        Paragraph withHeader = section.addNewParagraph();
        withHeader.createText();
        withHeader.getText().addExtendCharForHeader();
        withHeader.getText().addString("본문");
        withHeader.createControlList();
        ControlHeader header = (ControlHeader) withHeader.addNewControl(ControlType.Header);
        Paragraph inHeader = header.getParagraphList().addNewParagraph();
        inHeader.createText();
        inHeader.getText().addString("제안요청서 머리말");

        assertThat(HwpTextExtractor.text(file, 1_000)).isEqualTo("제안요청서 머리말\n본문");
    }

    @Test
    void readsSavedHwpBytesAndStopsAtMaxChars() throws Exception {
        byte[] hwp = saved("첫 문단", "둘째 문단");

        assertThat(HwpTextExtractor.isOle(hwp)).isTrue();
        assertThat(HwpTextExtractor.extract(hwp, 1_000)).isEqualTo("첫 문단\n둘째 문단");
        assertThat(HwpTextExtractor.extract(hwp, 3)).isEqualTo("첫 문");
    }

    @Test
    void picksTheExtractorByContentNotByFileName() throws Exception {
        // 확장자가 .hwpx여도 내용이 구형 HWP면 HWP로 읽는다 (NIA 30270 공고서가 이 경우였다).
        assertThat(BidDocumentService.extractText(saved("공고서 본문"), 1_000)).isEqualTo("공고서 본문");
        assertThat(BidDocumentService.isSupported("공고서.hwp")).isTrue();
        assertThat(BidDocumentService.isSupported("제안요청서.HWPX")).isTrue();
        assertThat(BidDocumentService.isSupported("붙임.pdf")).isFalse();
    }

    @Test
    void rejectsBrokenOrNonHwpFiles() {
        byte[] brokenOle = new byte[600];
        System.arraycopy(HwpTextExtractor.OLE_SIGNATURE, 0, brokenOle, 0, HwpTextExtractor.OLE_SIGNATURE.length);
        assertThatThrownBy(() -> HwpTextExtractor.extract(brokenOle, 1_000))
                .isInstanceOf(ExternalApiException.class).hasMessageContaining("HWP 문서를 열 수 없습니다");
        assertThatThrownBy(() -> HwpTextExtractor.extract("%PDF-1.7".getBytes(StandardCharsets.US_ASCII), 1_000))
                .isInstanceOf(ExternalApiException.class).hasMessageContaining("구형 HWP(OLE) 형식이 아니");
    }

    @Test
    void reportsDocumentsWithoutBodyText() throws Exception {
        assertThatThrownBy(() -> HwpTextExtractor.extract(saved(), 1_000))
                .isInstanceOf(ExternalApiException.class).hasMessageContaining("본문 글자를 찾을 수 없습니다");
    }

    private static void paragraph(Section section, String text) throws UnsupportedEncodingException {
        Paragraph p = section.addNewParagraph();
        p.createText();
        p.getText().addString(text);
    }

    private static byte[] saved(String... paragraphs) throws Exception {
        HWPFile file = BlankFileMaker.make();
        Section section = file.getBodyText().getSectionList().get(0);
        for (String text : paragraphs) {
            paragraph(section, text);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        HWPWriter.toStream(file, out);
        return out.toByteArray();
    }
}
