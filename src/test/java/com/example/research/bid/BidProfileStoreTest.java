package com.example.research.bid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.example.research.bid.BidProfileStore.BidProfile;

import tools.jackson.databind.json.JsonMapper;

class BidProfileStoreTest {

    @TempDir
    Path dir;

    @Test
    void usesConfiguredDefaultsUntilKeywordsAreSaved() {
        BidProfileStore store = store();
        assertThat(store.load()).isEqualTo(new BidProfile(List.of("AI", "플랫폼"), List.of("임차")));

        store.save(new BidProfile(List.of(" 클라우드 ", "", "클라우드", "웹"), List.of()));

        // 새 인스턴스(서버 재시작)에서도 저장한 값이 유지된다.
        assertThat(store().load()).isEqualTo(new BidProfile(List.of("클라우드", "웹"), List.of()));
    }

    @Test
    void rejectsEmptyIncludeKeywords() {
        assertThatThrownBy(() -> store().save(new BidProfile(List.of(" "), List.of("임차"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private BidProfileStore store() {
        var properties = new NiaBidProperties(true, "0 30 9 * * *", "Asia/Seoul", "https://www.nia.or.kr", "78336", 30, 5,
                List.of("AI", "플랫폼"), List.of("임차"), Duration.ZERO, dir, 1_000_000, 100_000);
        return new BidProfileStore(properties, JsonMapper.builder().build());
    }
}
