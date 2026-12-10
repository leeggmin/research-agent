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

    private HwpxTextExtractor() {
    }

    public static String extract(byte[] hwpx, int maxChars) {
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
