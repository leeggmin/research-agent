package com.example.research.bid;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.example.research.bid.BidDocument.Chunk;
import com.example.research.bid.BidDocument.SearchResult;

class BidDocumentTest {

    @Test
    void searchIgnoresSpacingAndMergesNearbyMatches() {
        String text = "가".repeat(1_000) + "입찰 참가 자격: 소프트웨어사업자" + "나".repeat(100) + "사업기간: 3개월" + "다".repeat(2_000)
                + "평가 방법: 기술 90점";
        BidDocument doc = new BidDocument("1", "2", "제안요청서.hwpx", "https://example.com/2", text);

        SearchResult result = doc.search(List.of("입찰참가자격", "사업 기간", "평가방법", "하도급"));

        assertThat(result.notFound()).containsExactly("하도급");
        // 자격과 기간은 가까워 하나의 구간으로 합쳐지고, 평가는 멀리 떨어져 별도 구간이 된다.
        assertThat(result.passages()).hasSize(2);
        assertThat(result.passages().get(0).text()).contains("입찰 참가 자격: 소프트웨어사업자", "사업기간: 3개월");
        assertThat(result.passages().get(0).offset()).isEqualTo(1_000 - BidDocument.CONTEXT_CHARS);
        assertThat(result.passages().get(1).text()).endsWith("평가 방법: 기술 90점");
    }

    @Test
    void readsDocumentInChunks() {
        String text = "x".repeat(BidDocument.CHUNK_CHARS + 10);
        BidDocument doc = new BidDocument("1", "body", "공고 본문", "https://example.com", text);

        Chunk first = doc.read(0);
        Chunk last = doc.read(first.nextOffset());

        assertThat(first.text()).hasSize(BidDocument.CHUNK_CHARS);
        assertThat(first.nextOffset()).isEqualTo(BidDocument.CHUNK_CHARS);
        assertThat(last.text()).hasSize(10);
        assertThat(last.nextOffset()).isNull();
        assertThat(doc.read(-5).offset()).isZero();
    }
}
