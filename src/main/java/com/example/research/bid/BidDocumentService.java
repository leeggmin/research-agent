package com.example.research.bid;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.example.research.bid.NiaBidParser.BidAttachment;
import com.example.research.bid.NiaBidParser.BidDetail;
import com.example.research.service.ExternalApiException;

/** 공고 상세와 문서 텍스트를 가져오고, 한 번의 분석에서 같은 문서를 반복 다운로드하지 않도록 최근 항목을 캐시한다. */
@Service
public class BidDocumentService {

    public static final String BODY = "body";
    private static final Pattern BC_IDX = Pattern.compile("\\d{1,10}");
    private static final int CACHE_SIZE = 32;

    private final NiaBidClient client;
    private final NiaBidProperties properties;
    private final Map<String, Object> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Object> eldest) {
            return size() > CACHE_SIZE;
        }
    };

    public BidDocumentService(NiaBidClient client, NiaBidProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    public static String requireBcIdx(String bcIdx) {
        String value = bcIdx == null ? "" : bcIdx.strip();
        if (!BC_IDX.matcher(value).matches()) {
            throw new ExternalApiException("공고 번호(bcIdx)는 숫자여야 합니다.");
        }
        return value;
    }

    public BidDetail detail(String bcIdx) {
        String id = requireBcIdx(bcIdx);
        return cached("detail:" + id, () -> client.detail(id));
    }

    public BidDocument document(String bcIdx, String docId) {
        BidDetail detail = detail(bcIdx);
        String doc = docId == null ? "" : docId.strip().toLowerCase(Locale.ROOT);
        if (doc.equals(BODY)) {
            return new BidDocument(detail.bcIdx(), BODY, "공고 본문", detail.url(), detail.bodyText());
        }
        BidAttachment attachment = detail.attachments().stream()
                .filter(a -> a.fileNo().equals(doc))
                .findFirst()
                .orElseThrow(() -> new ExternalApiException("이 공고에 해당 문서가 없습니다: " + docId
                        + ". getBidNotice가 반환한 documents의 docId를 사용하세요."));
        if (!isSupported(attachment.name())) {
            throw new ExternalApiException("지원하지 않는 첨부 형식입니다: " + attachment.name()
                    + " (HWP·HWPX만 읽을 수 있음). 공고 본문이나 다른 문서를 사용하세요.");
        }
        return cached("doc:" + detail.bcIdx() + ":" + doc, () -> new BidDocument(detail.bcIdx(), doc, attachment.name(),
                attachment.url(), extractText(client.download(detail.bcIdx(), doc), properties.maxDocumentChars())));
    }

    public static boolean isSupported(String fileName) {
        if (fileName == null) {
            return false;
        }
        String name = fileName.toLowerCase(Locale.ROOT);
        return name.endsWith(".hwpx") || name.endsWith(".hwp");
    }

    /** 확장자가 아니라 파일 내용으로 형식을 고른다. 확장자가 .hwpx인 구형 HWP도 있다. */
    static String extractText(byte[] data, int maxChars) {
        return HwpTextExtractor.isOle(data) ? HwpTextExtractor.extract(data, maxChars)
                : HwpxTextExtractor.extract(data, maxChars);
    }

    @SuppressWarnings("unchecked")
    private <T> T cached(String key, Supplier<T> loader) {
        synchronized (cache) {
            Object value = cache.get(key);
            if (value != null) {
                return (T) value;
            }
        }
        T value = loader.get();
        synchronized (cache) {
            cache.put(key, value);
        }
        return value;
    }
}
