package com.example.research.bid;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

/** 관심·제외 키워드. 웹 화면에서 저장한 값이 있으면 그것을, 없으면 설정 파일의 기본값을 쓴다. */
@Service
public class BidProfileStore {

    public record BidProfile(List<String> include, List<String> exclude) {

        public BidProfile {
            include = normalize(include);
            exclude = normalize(exclude);
        }

        /** 같은 키워드 구성이면 같은 값. 저장된 추천 판단이 현재 키워드 기준인지 확인할 때 쓴다. */
        public String fingerprint() {
            return String.join(",", include) + "|" + String.join(",", exclude);
        }

        private static List<String> normalize(List<String> keywords) {
            Set<String> unique = new LinkedHashSet<>();
            if (keywords != null) {
                for (String k : keywords) {
                    String trimmed = k == null ? "" : k.strip();
                    if (!trimmed.isEmpty()) {
                        unique.add(trimmed);
                    }
                }
            }
            return List.copyOf(unique);
        }
    }

    static final int MAX_KEYWORDS = 30;
    static final int MAX_KEYWORD_LENGTH = 30;

    private final NiaBidProperties properties;
    private final JsonMapper jsonMapper;

    public BidProfileStore(NiaBidProperties properties, JsonMapper jsonMapper) {
        this.properties = properties;
        this.jsonMapper = jsonMapper;
    }

    public synchronized BidProfile load() {
        Path file = file();
        if (Files.isRegularFile(file)) {
            try {
                return jsonMapper.readValue(file.toFile(), BidProfile.class);
            }
            catch (RuntimeException ex) {
                throw new IllegalStateException("관심 키워드 파일을 읽을 수 없습니다: " + file, ex);
            }
        }
        return new BidProfile(properties.includeKeywords(), properties.excludeKeywords());
    }

    public synchronized BidProfile save(BidProfile profile) {
        BidProfile normalized = new BidProfile(profile.include(), profile.exclude());
        if (normalized.include().isEmpty()) {
            throw new IllegalArgumentException("관심 키워드를 1개 이상 입력하세요.");
        }
        if (normalized.include().size() > MAX_KEYWORDS || normalized.exclude().size() > MAX_KEYWORDS) {
            throw new IllegalArgumentException("키워드는 종류별로 최대 " + MAX_KEYWORDS + "개까지 저장할 수 있습니다.");
        }
        if (normalized.include().stream().anyMatch(k -> k.length() > MAX_KEYWORD_LENGTH)
                || normalized.exclude().stream().anyMatch(k -> k.length() > MAX_KEYWORD_LENGTH)) {
            throw new IllegalArgumentException("키워드는 " + MAX_KEYWORD_LENGTH + "자 이하여야 합니다.");
        }
        Path file = file();
        try {
            Files.createDirectories(file.getParent());
            Path temp = Files.createTempFile(file.getParent(), "keywords", ".tmp");
            jsonMapper.writeValue(temp.toFile(), normalized);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        catch (IOException ex) {
            throw new UncheckedIOException("관심 키워드를 저장할 수 없습니다: " + file, ex);
        }
        return normalized;
    }

    private Path file() {
        return properties.outputDir().resolve("keywords.json");
    }
}
