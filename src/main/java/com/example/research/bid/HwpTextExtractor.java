package com.example.research.bid;

import java.io.ByteArrayInputStream;
import java.io.UnsupportedEncodingException;
import java.util.List;

import com.example.research.service.ExternalApiException;

import kr.dogfoot.hwplib.object.HWPFile;
import kr.dogfoot.hwplib.object.bodytext.ParagraphListInterface;
import kr.dogfoot.hwplib.object.bodytext.Section;
import kr.dogfoot.hwplib.object.bodytext.control.Control;
import kr.dogfoot.hwplib.object.bodytext.control.ControlTable;
import kr.dogfoot.hwplib.object.bodytext.control.table.Cell;
import kr.dogfoot.hwplib.object.bodytext.control.table.Row;
import kr.dogfoot.hwplib.object.bodytext.paragraph.Paragraph;
import kr.dogfoot.hwplib.object.bodytext.paragraph.text.HWPChar;
import kr.dogfoot.hwplib.object.bodytext.paragraph.text.HWPCharNormal;
import kr.dogfoot.hwplib.object.bodytext.paragraph.text.ParaText;
import kr.dogfoot.hwplib.object.fileheader.FileHeader;
import kr.dogfoot.hwplib.reader.HWPReader;
import kr.dogfoot.hwplib.tool.textextractor.ForControl;
import kr.dogfoot.hwplib.tool.textextractor.TextExtractMethod;
import kr.dogfoot.hwplib.tool.textextractor.TextExtractOption;
import kr.dogfoot.hwplib.tool.textextractor.paraHead.ParaHeadMaker;

/**
 * 구형 한글 HWP(5.0, OLE 복합 문서) 첨부에서 본문 텍스트를 추출한다. 파일 해석은 hwplib에 맡긴다.
 *
 * <p>
 * hwplib의 {@code TextExtractor}는 문단 목록의 마지막 문단 뒤에 줄바꿈을 넣지 않는다. 표 칸은 대개 문단이 하나라 칸 내용이 모두
 * 한 줄로 붙고, 공고서처럼 본문 대부분이 표인 문서는 장 제목을 찾을 수 없게 된다. 그래서 문단과 표를 직접 따라가며
 * {@link HwpxTextExtractor}처럼 문단·표 칸마다 한 줄로 뽑는다. 표 외의 개체(글상자, 각주, 머리말 등)는 hwplib 추출기에 맡긴다.
 */
public final class HwpTextExtractor {

    static final byte[] OLE_SIGNATURE = { (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A,
            (byte) 0xE1 };
    private static final int LINE_BREAK = 10;
    private static final int PARAGRAPH_END = 13;
    private static final int TAB = 9;
    private static final int NON_BREAKING_SPACE = 30;
    private static final int FIXED_WIDTH_SPACE = 31;

    private HwpTextExtractor() {
    }

    /** 파일 앞부분이 OLE 복합 문서 서명인지 본다. 구형 HWP는 확장자가 .hwpx로 잘못 붙어 오기도 해 내용으로 판별한다. */
    public static boolean isOle(byte[] data) {
        if (data == null || data.length < OLE_SIGNATURE.length) {
            return false;
        }
        for (int i = 0; i < OLE_SIGNATURE.length; i++) {
            if (data[i] != OLE_SIGNATURE[i]) {
                return false;
            }
        }
        return true;
    }

    public static String extract(byte[] hwp, int maxChars) {
        if (!isOle(hwp)) {
            throw new ExternalApiException("구형 HWP(OLE) 형식이 아니라 읽을 수 없습니다.");
        }
        HWPFile file;
        try {
            file = HWPReader.fromInputStream(new ByteArrayInputStream(hwp));
        }
        catch (Exception ex) {
            throw new ExternalApiException("HWP 문서를 열 수 없습니다 (손상되었거나 HWP 문서가 아님).", ex);
        }
        return text(file, maxChars);
    }

    /** 읽어 들인 문서에서 글자를 뽑는다. 테스트는 hwplib로 만든 문서를 바로 넣는다. */
    static String text(HWPFile file, int maxChars) {
        if (file == null || file.getBodyText() == null) {
            throw new ExternalApiException("HWP 문서를 열 수 없습니다 (손상되었거나 HWP 문서가 아님).");
        }
        FileHeader header = file.getFileHeader();
        if (header != null && (header.isDRMDocument() || header.isPublicCertificationDRMDocument())) {
            throw new ExternalApiException("DRM이 적용된 HWP 문서라 읽을 수 없습니다.");
        }

        StringBuilder text = new StringBuilder();
        try {
            ParaHeadMaker heads = new NoParaHead(file);
            for (Section section : file.getBodyText().getSectionList()) {
                paragraphs(section, text, maxChars, heads);
                if (text.length() >= maxChars) {
                    break;
                }
            }
        }
        catch (UnsupportedEncodingException | RuntimeException ex) {
            throw new ExternalApiException("HWP 본문을 해석할 수 없습니다.", ex);
        }
        if (text.length() > maxChars) {
            text.setLength(maxChars);
        }
        String result = text.toString().strip();
        if (result.isEmpty()) {
            String reason = header != null && header.isDistribution() ? "배포용 문서라 " : "";
            throw new ExternalApiException("HWP 문서에서 본문 글자를 찾을 수 없습니다 (" + reason + "본문이 비었거나 읽을 수 없음).");
        }
        return result;
    }

    private static void paragraphs(ParagraphListInterface list, StringBuilder out, int maxChars, ParaHeadMaker heads)
            throws UnsupportedEncodingException {
        if (list == null) {
            return;
        }
        for (int i = 0; i < list.getParagraphCount() && out.length() < maxChars; i++) {
            paragraph(list.getParagraph(i), out, maxChars, heads);
        }
    }

    /** 문단 글자를 순서대로 옮기고, 표 같은 개체는 글자 속 자리에 끼워 넣는다. 문단이 끝나면 줄을 바꾼다. */
    private static void paragraph(Paragraph paragraph, StringBuilder out, int maxChars, ParaHeadMaker heads)
            throws UnsupportedEncodingException {
        ParaText text = paragraph.getText();
        List<Control> controls = paragraph.getControlList();
        int controlIndex = 0;
        if (text != null) {
            for (HWPChar ch : text.getCharList()) {
                if (out.length() >= maxChars) {
                    return;
                }
                switch (ch.getType()) {
                    case Normal -> {
                        // 문단 끝(13)이 일반 문자로 들어오는 경우가 있어 줄바꿈은 문단 단위로만 넣는다.
                        if (ch.getCode() != PARAGRAPH_END) {
                            out.append(((HWPCharNormal) ch).getCh());
                        }
                    }
                    case ControlChar -> {
                        int code = ch.getCode();
                        if (code == LINE_BREAK) {
                            newLine(out);
                        }
                        else if (code == NON_BREAKING_SPACE || code == FIXED_WIDTH_SPACE) {
                            out.append(' ');
                        }
                    }
                    case ControlInline -> {
                        if (ch.getCode() == TAB) {
                            out.append(' ');
                        }
                    }
                    case ControlExtend -> {
                        // hwplib처럼 확장 문자 순서와 컨트롤 목록 순서가 같다고 본다.
                        if (controls != null && controlIndex < controls.size()) {
                            control(controls.get(controlIndex++), out, maxChars, heads);
                        }
                    }
                }
            }
        }
        newLine(out);
    }

    private static void control(Control control, StringBuilder out, int maxChars, ParaHeadMaker heads)
            throws UnsupportedEncodingException {
        if (control instanceof ControlTable table) {
            newLine(out);
            for (Row row : table.getRowList()) {
                for (Cell cell : row.getCellList()) {
                    paragraphs(cell.getParagraphList(), out, maxChars, heads);
                }
            }
            return;
        }
        StringBuilder inner = new StringBuilder();
        ForControl.extract(control, new TextExtractOption(TextExtractMethod.InsertControlTextBetweenParagraphText),
                heads, inner);
        String value = inner.toString().strip();
        if (!value.isEmpty()) {
            newLine(out);
            out.append(value);
            newLine(out);
        }
    }

    /**
     * 문단 번호 머리를 붙이지 않는 {@link ParaHeadMaker}. hwplib는 머리말·글상자 같은 개체의 문단마다 이 값을 부르므로 null을 넘기면
     * NullPointerException이 난다(30263 제안요청서). 본문 문단에도 번호 머리를 붙이지 않으므로 개체 안도 같게 둔다.
     */
    private static final class NoParaHead extends ParaHeadMaker {

        NoParaHead(HWPFile file) {
            super(file);
        }

        @Override
        public String paraHeadString(Paragraph paragraph) {
            return "";
        }
    }

    /** 빈 줄을 만들지 않는다 (HWPX 추출과 같은 모양). */
    private static void newLine(StringBuilder out) {
        if (!out.isEmpty() && out.charAt(out.length() - 1) != '\n') {
            out.append('\n');
        }
    }
}
