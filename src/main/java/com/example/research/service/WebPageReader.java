package com.example.research.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import com.example.research.config.AgentConfig;
import com.example.research.config.ResearchProperties;

/** 공개 웹 문서를 SSRF 검증 후 조회하고 Jsoup으로 본문을 추출한다. */
@Service
public class WebPageReader {

    public record PageContent(String requestedUrl, String finalUrl, String title, String text, boolean truncated) {
    }

    private record FetchResult(String redirectLocation, byte[] body, MediaType contentType) {
    }

    private final RestClient restClient;
    private final UrlSafetyValidator urlValidator;
    private final ExternalCallExecutor executor;
    private final ResearchProperties.Http properties;

    public WebPageReader(@Qualifier(AgentConfig.WEB_PAGE_REST_CLIENT) RestClient restClient,
            UrlSafetyValidator urlValidator, ExternalCallExecutor executor, ResearchProperties properties) {
        this.restClient = restClient;
        this.urlValidator = urlValidator;
        this.executor = executor;
        this.properties = properties.http();
    }

    public PageContent read(String url) {
        URI current = urlValidator.validate(url);
        for (int redirects = 0; ; redirects++) {
            URI target = current;
            FetchResult result = executor.execute("웹 문서 조회", () -> fetch(target));
            if (result.redirectLocation() == null) {
                return toPageContent(url, current, result);
            }
            if (redirects >= properties.maxRedirects()) {
                throw new ExternalApiException("웹 문서 조회 실패: 리디렉션 횟수가 너무 많습니다.");
            }
            current = urlValidator.validate(target.resolve(result.redirectLocation()).toString());
        }
    }

    private FetchResult fetch(URI uri) {
        return restClient.get()
                .uri(uri)
                .accept(MediaType.TEXT_HTML, MediaType.APPLICATION_XHTML_XML, MediaType.TEXT_PLAIN, MediaType.ALL)
                .exchange((request, response) -> {
                    HttpStatusCode status = response.getStatusCode();
                    HttpHeaders headers = response.getHeaders();
                    if (status.is3xxRedirection()) {
                        String location = headers.getFirst(HttpHeaders.LOCATION);
                        if (location == null || location.isBlank()) {
                            throw new ExternalApiException("웹 문서 조회 실패: Location 헤더 없는 리디렉션");
                        }
                        return new FetchResult(location, null, null);
                    }
                    if (status.value() == 429) {
                        throw HttpClientErrorException.create(status, "Too Many Requests", headers, null, null);
                    }
                    if (status.is5xxServerError()) {
                        throw new HttpServerErrorException(status);
                    }
                    if (!status.is2xxSuccessful()) {
                        throw new ExternalApiException("웹 문서 조회 실패: HTTP " + status.value());
                    }
                    MediaType contentType = headers.getContentType();
                    if (contentType != null && !isTextual(contentType)) {
                        throw new ExternalApiException("웹 문서 조회 실패: 지원하지 않는 문서 형식(" + contentType.toString() + ")");
                    }
                    try (InputStream body = response.getBody()) {
                        return new FetchResult(null, body.readNBytes(properties.maxResponseBytes()), contentType);
                    }
                });
    }

    private PageContent toPageContent(String requestedUrl, URI finalUri, FetchResult result) {
        Charset charset = result.contentType() != null ? result.contentType().getCharset() : null;
        String title;
        String text;
        if (result.contentType() != null && isPlainText(result.contentType())) {
            title = finalUri.getPath();
            text = new String(result.body(), charset != null ? charset : StandardCharsets.UTF_8);
        }
        else {
            Document document;
            try {
                document = Jsoup.parse(new ByteArrayInputStream(result.body()), charset != null ? charset.name() : null,
                        finalUri.toString());
            }
            catch (IOException ex) {
                throw new ExternalApiException("웹 문서 조회 실패: 본문을 해석할 수 없습니다.", ex);
            }
            document.select("script, style, noscript, svg, nav, footer, header, form, iframe, aside").remove();
            Element main = document.selectFirst("main, article, [role=main]");
            title = document.title();
            text = (main != null ? main : document.body()).text();
        }
        text = text.strip();
        boolean truncated = text.length() > properties.maxPageChars();
        if (truncated) {
            text = text.substring(0, properties.maxPageChars());
        }
        return new PageContent(requestedUrl, finalUri.toString(), title, text, truncated);
    }

    private static boolean isTextual(MediaType type) {
        return type.getType().equalsIgnoreCase("text")
                || MediaType.APPLICATION_XHTML_XML.isCompatibleWith(type)
                || MediaType.APPLICATION_XML.isCompatibleWith(type);
    }

    private static boolean isPlainText(MediaType type) {
        return type.getType().equalsIgnoreCase("text") && !type.getSubtype().equalsIgnoreCase("html");
    }
}
