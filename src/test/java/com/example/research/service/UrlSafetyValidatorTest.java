package com.example.research.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UrlSafetyValidatorTest {

    private static final Map<String, String> DNS = Map.of(
            "docs.spring.io", "104.18.0.1",
            "evil-rebind.example", "10.0.0.5",
            "metadata.example", "169.254.169.254",
            "ula.example", "fd00::1",
            "mapped.example", "::ffff:127.0.0.1",
            "cgnat.example", "100.64.1.1");

    private final UrlSafetyValidator validator = new UrlSafetyValidator(host -> {
        String ip = DNS.get(host);
        if (ip == null) {
            throw new UnknownHostException(host);
        }
        return new InetAddress[] { InetAddress.getByName(ip) };
    });

    @Test
    void allowsPublicHttpsUrl() {
        assertThat(validator.validate("https://docs.spring.io/spring-ai/reference/").getHost()).isEqualTo("docs.spring.io");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "file:///etc/passwd",
            "ftp://docs.spring.io/a",
            "http://localhost/admin",
            "http://127.0.0.1/",
            "http://[::1]/",
            "http://0.0.0.0/",
            "http://169.254.169.254/latest/meta-data/",
            "http://metadata.example/",
            "http://evil-rebind.example/",
            "http://ula.example/",
            "http://mapped.example/",
            "http://cgnat.example/",
            "http://service.internal/",
            "https://user:pass@docs.spring.io/",
            "https://docs.spring.io:8443/",
            "not a url" })
    void blocksUnsafeUrls(String url) {
        assertThatThrownBy(() -> validator.validate(url)).isInstanceOf(UnsafeUrlException.class);
    }
}
