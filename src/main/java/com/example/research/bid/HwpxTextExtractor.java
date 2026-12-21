package com.example.research.bid;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import com.example.research.service.ExternalApiException;

/**
 * 한글 HWPX(OWPML) 문서에서 본문 텍스트를 추출한다. HWPX는 ZIP 안의 {@code Contents/sectionN.xml}에 본문이 있고, 문단은
 * {@code hp:p}, 글자는 {@code hp:t} 요소에 들어 있다. 표의 각 칸도 문단이므로 한 줄씩 추출된다.
 */
public final class HwpxTextExtractor {

    private static final Pattern SECTION = Pattern.compile("Contents/section(\\d+)\\.xml");
    private static final int MAX_ENTRIES = 2_000;
    private static final int MAX_SECTION_BYTES = 64 * 1024 * 1024;
    private static final byte[] ZIP_SIGNATURE = { 'P', 'K', 3, 4 };
    private static final byte[] OLE_SIGNATURE = { (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A,
            (byte) 0xE1 };
    private static final byte[] PDF_SIGNATURE = { '%', 'P', 'D', 'F' };

    private HwpxTextExtractor() {
    }

    public static String extract(byte[] hwpx, int maxChars) {
        checkFormat(hwpx);
        Map<Integer, byte[]> sections = new TreeMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(hwpx))) {
            ZipEntry entry;
            int entries = 0;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES) {
                    throw new ExternalApiException("HWPX 문서 구조가 비정상적으로 큽니다.");
                }
                Matcher m = SECTION.matcher(entry.getName());
                if (m.matches()) {
                    sections.put(Integer.parseInt(m.group(1)), readLimited(zip));
                }
            }
        }
        catch (IOException ex) {
            throw new ExternalApiException("HWPX 문서를 열 수 없습니다 (손상되었거나 HWPX 형식이 아님).", ex);
        }
        if (sections.isEmpty()) {
            throw new ExternalApiException("HWPX 문서에서 본문(Contents/section*.xml)을 찾을 수 없습니다.");
        }
        StringBuilder text = new StringBuilder();
        for (byte[] section : sections.values()) {
            appendSectionText(section, text, maxChars);
            if (text.length() >= maxChars) {
                text.setLength(maxChars);
                break;
            }
        }
        return text.toString().strip();
    }

    /**
     * 파일 앞부분으로 형식을 확인한다. 확장자가 .hwpx여도 실제로는 구형 HWP(OLE)인 첨부가 있어, ZIP으로 열면 항목이 하나도 없는 것처럼 보여
     * 원인을 알 수 없는 오류가 났다.
     */
    static void checkFormat(byte[] data) {
        if (data == null || data.length < 4) {
            throw new ExternalApiException("첨부파일이 비어 있습니다.");
        }
        if (startsWith(data, OLE_SIGNATURE)) {
            throw new ExternalApiException("확장자는 .hwpx이지만 실제로는 구형 HWP(OLE) 형식이라 읽을 수 없습니다.");
        }
        if (startsWith(data, PDF_SIGNATURE)) {
            throw new ExternalApiException("확장자는 .hwpx이지만 실제로는 PDF 형식이라 읽을 수 없습니다.");
        }
        if (!startsWith(data, ZIP_SIGNATURE)) {
            throw new ExternalApiException("HWPX(ZIP) 형식이 아니라 읽을 수 없습니다.");
        }
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static void appendSectionText(byte[] xml, StringBuilder out, int maxChars) {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        // 외부 엔터티·DTD를 처리하지 않아 XXE 공격을 막는다.
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        XMLStreamReader reader = null;
        try {
            reader = factory.createXMLStreamReader(new ByteArrayInputStream(xml));
            int textDepth = 0;
            while (reader.hasNext() && out.length() < maxChars) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    switch (reader.getLocalName()) {
                        case "t" -> textDepth++;
                        case "tab" -> out.append(' ');
                        case "lineBreak" -> out.append('\n');
                        default -> {
                        }
                    }
                }
                else if (event == XMLStreamConstants.END_ELEMENT) {
                    String name = reader.getLocalName();
                    if (name.equals("t")) {
                        textDepth--;
                    }
                    else if (name.equals("p") && !out.isEmpty() && out.charAt(out.length() - 1) != '\n') {
                        out.append('\n');
                    }
                }
                else if (textDepth > 0 && (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA)) {
                    out.append(reader.getText());
                }
            }
        }
        catch (XMLStreamException ex) {
            throw new ExternalApiException("HWPX 본문 XML을 해석할 수 없습니다.", ex);
        }
        finally {
            if (reader != null) {
                try {
                    reader.close();
                }
                catch (XMLStreamException ignored) {
                    // 읽기 전용 스트림이라 닫기 실패는 무시한다.
                }
            }
        }
    }

    private static byte[] readLimited(InputStream in) throws IOException {
        byte[] data = in.readNBytes(MAX_SECTION_BYTES + 1);
        if (data.length > MAX_SECTION_BYTES) {
            throw new ExternalApiException("HWPX 본문이 처리 가능한 크기를 초과합니다.");
        }
        return data;
    }
}
