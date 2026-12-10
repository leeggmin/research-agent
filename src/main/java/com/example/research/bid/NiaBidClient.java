package com.example.research.bid;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import com.example.research.bid.NiaBidParser.BidDetail;
import com.example.research.bid.NiaBidParser.BidPage;
import com.example.research.config.AgentConfig;
import com.example.research.service.ExternalApiException;
import com.example.research.service.ExternalCallExecutor;

/** NIA 입찰공고 게시판(고정 호스트) 조회. 목록·상세는 HTML, 첨부는 바이트로 가져온다. */
@Service
public class NiaBidClient {

    private final RestClient restClient;
    private final ExternalCallExecutor executor;
    private final NiaBidProperties properties;

    public NiaBidClient(@Qualifier(AgentConfig.API_REST_CLIENT) RestClient restClient, ExternalCallExecutor executor,
            NiaBidProperties properties) {
        this.restClient = restClient;
        this.executor = executor;
        this.properties = properties;
    }

    public BidPage list(int page, String keyword) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("pageIndex", String.valueOf(Math.max(1, page)));
        form.add("searchKey", keyword == null ? "" : keyword.strip());
        form.add("orderbyDiv", "date");
        String html = executor.execute("NIA 입찰공고 목록 조회", () -> restClient.post()
                .uri(properties.baseUrl() + "/site/nia_kor/ex/bbs/List.do?cbIdx={board}", properties.boardId())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(String.class));
        return NiaBidParser.parseList(html == null ? "" : html, properties.baseUrl(), properties.boardId());
    }

    public BidDetail detail(String bcIdx) {
        String html = executor.execute("NIA 입찰공고 상세 조회", () -> restClient.get()
                .uri(NiaBidParser.viewUrl(properties.baseUrl(), properties.boardId(), bcIdx))
                .retrieve()
                .body(String.class));
        try {
            return NiaBidParser.parseDetail(html == null ? "" : html, properties.baseUrl(), properties.boardId(), bcIdx);
        }
        catch (IllegalArgumentException ex) {
            throw new ExternalApiException("존재하지 않는 공고이거나 상세 페이지 형식이 바뀌었습니다 (bcIdx=" + bcIdx + ").", ex);
        }
    }

    public byte[] download(String bcIdx, String fileNo) {
        int max = properties.maxDownloadBytes();
        return executor.execute("NIA 첨부파일 다운로드", () -> restClient.get()
                .uri(properties.baseUrl() + "/common/board/Download.do?bcIdx={bcIdx}&cbIdx={board}&fileNo={fileNo}",
                        bcIdx, properties.boardId(), fileNo)
                .exchange((request, response) -> {
                    if (!response.getStatusCode().is2xxSuccessful()) {
                        throw new ExternalApiException("NIA 첨부파일 다운로드 실패: HTTP " + response.getStatusCode().value());
                    }
                    try (InputStream body = response.getBody()) {
                        byte[] data = body.readNBytes(max + 1);
                        if (data.length > max) {
                            throw new ExternalApiException("첨부파일이 처리 가능한 크기(" + max / (1024 * 1024) + "MB)를 초과합니다.");
                        }
                        if (data.length < 4096 && new String(data, StandardCharsets.UTF_8).contains("<html")) {
                            throw new ExternalApiException("첨부파일 대신 오류 페이지가 반환되었습니다.");
                        }
                        return data;
                    }
                }));
    }
}
