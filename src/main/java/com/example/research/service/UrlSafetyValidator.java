package com.example.research.service;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;

import org.springframework.stereotype.Component;

/**
 * SSRF 방지를 위한 URL 검증. HTTP(S)와 기본 포트만 허용하고, 호스트가 내부망·루프백·링크 로컬(클라우드 메타데이터 포함) 주소로
 * 해석되면 차단한다.
 *
 * <p>DNS 재바인딩(검증 후 다른 주소로 재해석)은 완전히 막지 못하므로, 운영 환경에서는 egress 프록시나 네트워크 정책을 함께 적용한다.
 */
@Component
public class UrlSafetyValidator {

    @FunctionalInterface
    public interface HostResolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    private static final Set<String> BLOCKED_HOST_SUFFIXES = Set.of(".localhost", ".local", ".internal", ".lan", ".home.arpa");

    private final HostResolver resolver;

    public UrlSafetyValidator() {
        this(InetAddress::getAllByName);
    }

    UrlSafetyValidator(HostResolver resolver) {
        this.resolver = resolver;
    }

    public URI validate(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new UnsafeUrlException("URL이 비어 있습니다.");
        }
        URI uri;
        try {
            uri = new URI(rawUrl.strip()).normalize();
        }
        catch (URISyntaxException ex) {
            throw new UnsafeUrlException("올바르지 않은 URL 형식입니다.");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new UnsafeUrlException("HTTP(S) URL만 허용됩니다.");
        }
        if (uri.getRawUserInfo() != null) {
            throw new UnsafeUrlException("사용자 정보가 포함된 URL은 허용되지 않습니다.");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new UnsafeUrlException("URL에 호스트가 없습니다.");
        }
        int port = uri.getPort();
        if (port != -1 && port != 80 && port != 443) {
            throw new UnsafeUrlException("기본 포트(80, 443) 외의 포트는 허용되지 않습니다.");
        }
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        if (normalizedHost.endsWith(".")) {
            normalizedHost = normalizedHost.substring(0, normalizedHost.length() - 1);
        }
        if (normalizedHost.equals("localhost") || BLOCKED_HOST_SUFFIXES.stream().anyMatch(normalizedHost::endsWith)) {
            throw new UnsafeUrlException("내부 호스트는 조회할 수 없습니다.");
        }
        InetAddress[] addresses;
        try {
            addresses = resolver.resolve(normalizedHost);
        }
        catch (UnknownHostException ex) {
            throw new UnsafeUrlException("호스트를 찾을 수 없습니다: " + normalizedHost);
        }
        if (addresses == null || addresses.length == 0) {
            throw new UnsafeUrlException("호스트를 찾을 수 없습니다: " + normalizedHost);
        }
        for (InetAddress address : addresses) {
            if (isBlocked(address)) {
                throw new UnsafeUrlException("내부망 또는 예약된 주소로 해석되는 호스트는 조회할 수 없습니다.");
            }
        }
        return uri;
    }

    static boolean isBlocked(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            int first = b[0] & 0xff;
            int second = b[1] & 0xff;
            return first == 0                                   // 0.0.0.0/8
                    || (first == 100 && second >= 64 && second <= 127) // 100.64.0.0/10 CGNAT
                    || (first == 192 && second == 0 && (b[2] & 0xff) == 0) // 192.0.0.0/24
                    || (first == 198 && (second == 18 || second == 19))    // 198.18.0.0/15
                    || first >= 240;                            // 240.0.0.0/4, broadcast
        }
        if (address instanceof Inet6Address) {
            if ((b[0] & 0xfe) == 0xfc) {                        // fc00::/7 ULA
                return true;
            }
            boolean ipv4Compatible = true;                      // ::a.b.c.d
            for (int i = 0; i < 12; i++) {
                if (b[i] != 0) {
                    ipv4Compatible = false;
                    break;
                }
            }
            boolean nat64 = (b[0] & 0xff) == 0x00 && (b[1] & 0xff) == 0x64 && (b[2] & 0xff) == 0xff && (b[3] & 0xff) == 0x9b;
            if (ipv4Compatible || nat64) {
                try {
                    return isBlocked(InetAddress.getByAddress(new byte[] { b[12], b[13], b[14], b[15] }));
                }
                catch (UnknownHostException ex) {
                    return true;
                }
            }
        }
        return false;
    }
}
