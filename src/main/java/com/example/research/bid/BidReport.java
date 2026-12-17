package com.example.research.bid;

import java.util.List;
import java.util.function.Consumer;

import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * 입찰공고 분석 결과. 모델은 이 구조의 JSON만 쓰고, 보고서 Markdown은 코드가 만든다.
 *
 * <p>
 * 모델이 Markdown 보고서를 직접 쓰면 표·장식에 출력 토큰을 쓰고 길이가 들쭉날쭉했으며, 참가 자격처럼 꼭 있어야 할 항목이 빠지기도 했다.
 * 항목을 필드로 정해 두면 빠진 값은 "미확인"으로 드러나고, 출력은 사실 값 위주로 짧아진다.
 */
record BidReport(String title, Snapshot snapshot, List<String> overview, List<TaskArea> tasks,
        String requirementSummary, Qualifications qualifications, Evaluation evaluation, Submission submission,
        List<String> cautions, List<String> unverified) {

    record Snapshot(String noticeNumber, String budget, String estimatedPrice, String period, String contractMethod,
            String proposalDeadline, String openingAndEvaluation, String jointContract, String subcontract,
            String department, String source) {
    }

    record TaskArea(String area, List<String> items, String source) {
    }

    record Qualifications(String industry, String companySize, String certification, String jointBid,
            String restrictions, List<String> others, String source) {
    }

    record Evaluation(String weights, String negotiationThreshold, String method, List<String> others, String source) {
    }

    record Submission(String order, List<String> documents, List<String> schedule, String source) {
    }

    /** 시스템 지침에 넣는 답 형식. 각 값은 채울 내용을 설명한다. */
    static final String SCHEMA = """
            {
              "title": "사업명",
              "snapshot": {
                "noticeNumber": "입찰공고번호",
                "budget": "사업금액 (부가가치세 포함 여부까지 문서 그대로)",
                "estimatedPrice": "추정가격",
                "period": "사업기간",
                "contractMethod": "계약방법",
                "proposalDeadline": "제안서·입찰서 제출 마감",
                "openingAndEvaluation": "개찰·제안서 평가 일시와 방식",
                "jointContract": "공동계약 허용 여부와 방식",
                "subcontract": "하도급 허용 여부와 조건",
                "department": "발주 부서와 문의처",
                "source": "근거 (예: 공고 본문 1. 입찰개요)"
              },
              "overview": ["추진 배경과 목적을 요약한 짧은 문장 3~5개"],
              "tasks": [{"area": "과업 영역", "items": ["핵심 과업 내용"], "source": "근거"}],
              "requirementSummary": "요구사항 총 개수와 분류별 개수 (예: 총 81개 — COR 7, MPR 18 …)",
              "qualifications": {
                "industry": "업종 등록 요건 (업종 코드와 명칭을 문서 그대로)",
                "companySize": "기업 규모 제한 (중소기업·소기업 한정, 대기업·중견기업 참여 제한 등)",
                "certification": "직접생산확인 등 인증·증명서 요건",
                "jointBid": "공동수급 허용 여부, 구성원 수, 최소 지분",
                "restrictions": "참여 제한 대상 (부정당업자 등)",
                "others": ["그 밖의 참가 자격 요건"],
                "source": "근거"
              },
              "evaluation": {
                "weights": "기술·가격 평가 비율",
                "negotiationThreshold": "협상적격자 기준",
                "method": "평가 방식 (서면·발표, 발표·질의응답 시간 등)",
                "others": ["차등점수제 등 그 밖의 평가 사항"],
                "source": "근거"
              },
              "submission": {
                "order": "제출 순서 (문서 문장 그대로, 예: 제안서 제출 완료 후 가격입찰서 제출)",
                "documents": ["제출 서류"],
                "schedule": ["일정 항목: 날짜와 시각"],
                "source": "근거"
              },
              "cautions": ["보안·개인정보·하도급·인력 조건 등 참여 시 부담이 되는 조건"],
              "unverified": ["문서에서 확인하지 못한 항목"]
            }""";

    static final String UNVERIFIED = "미확인";

    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
            .enable(JsonReadFeature.ALLOW_TRAILING_COMMA)
            .build();

    /** 모델 응답을 보고서 Markdown으로 바꾼다. JSON으로 해석하지 못하면 응답을 그대로 싣는다. */
    static String toMarkdown(String modelText) {
        BidReport report = parse(modelText);
        if (report == null) {
            return "> **참고:** 모델 응답을 보고서 형식으로 해석하지 못해 응답을 그대로 싣습니다.\n\n" + modelText.strip();
        }
        return report.render();
    }

    static BidReport parse(String modelText) {
        if (modelText == null) {
            return null;
        }
        int start = modelText.indexOf('{');
        int end = modelText.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            return JSON.readValue(modelText.substring(start, end + 1), BidReport.class);
        }
        catch (RuntimeException ex) {
            return null;
        }
    }

    String render() {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(value(title)).append("\n\n");

        Snapshot s = snapshot == null ? new Snapshot(null, null, null, null, null, null, null, null, null, null, null)
                : snapshot;
        sb.append("## 한눈에 보기\n\n| 항목 | 내용 |\n| --- | --- |\n");
        row(sb, "입찰공고번호", s.noticeNumber());
        row(sb, "사업금액", s.budget());
        row(sb, "추정가격", s.estimatedPrice());
        row(sb, "사업기간", s.period());
        row(sb, "계약방법", s.contractMethod());
        row(sb, "제출 마감", s.proposalDeadline());
        row(sb, "개찰·평가", s.openingAndEvaluation());
        row(sb, "공동계약", s.jointContract());
        row(sb, "하도급", s.subcontract());
        row(sb, "발주 부서", s.department());
        source(sb, s.source());

        sb.append("\n## 사업 개요\n\n");
        bullets(sb, overview);

        sb.append("\n## 주요 과업\n\n");
        if (tasks == null || tasks.isEmpty()) {
            sb.append("- ").append(UNVERIFIED).append('\n');
        }
        else {
            for (TaskArea t : tasks) {
                sb.append("- **").append(value(t.area())).append("**");
                if (has(t.source())) {
                    sb.append(" (").append(t.source().strip()).append(')');
                }
                sb.append('\n');
                each(t.items(), item -> sb.append("  - ").append(item).append('\n'));
            }
        }
        if (has(requirementSummary)) {
            sb.append("\n요구사항: ").append(requirementSummary.strip()).append('\n');
        }

        Qualifications q = qualifications == null ? new Qualifications(null, null, null, null, null, null, null)
                : qualifications;
        sb.append("\n## 입찰 참가 자격 요건\n\n");
        check(sb, "업종 등록", q.industry());
        check(sb, "기업 규모", q.companySize());
        check(sb, "인증·증명서", q.certification());
        check(sb, "공동수급", q.jointBid());
        check(sb, "참여 제한", q.restrictions());
        each(q.others(), o -> sb.append("- [ ] ").append(o).append('\n'));
        source(sb, q.source());

        Evaluation e = evaluation == null ? new Evaluation(null, null, null, null, null) : evaluation;
        sb.append("\n## 제안서 평가 방법\n\n");
        sb.append("- 평가 비율: ").append(value(e.weights())).append('\n');
        sb.append("- 협상적격자: ").append(value(e.negotiationThreshold())).append('\n');
        sb.append("- 평가 방식: ").append(value(e.method())).append('\n');
        each(e.others(), o -> sb.append("- ").append(o).append('\n'));
        source(sb, e.source());

        Submission sub = submission == null ? new Submission(null, null, null, null) : submission;
        sb.append("\n## 제출 서류와 일정\n\n");
        sb.append("- 제출 순서: ").append(value(sub.order())).append('\n');
        sb.append("- 제출 서류:\n");
        if (sub.documents() == null || sub.documents().stream().noneMatch(BidReport::has)) {
            sb.append("  - ").append(UNVERIFIED).append('\n');
        }
        each(sub.documents(), d -> sb.append("  - ").append(d).append('\n'));
        sb.append("- 일정:\n");
        if (sub.schedule() == null || sub.schedule().stream().noneMatch(BidReport::has)) {
            sb.append("  - ").append(UNVERIFIED).append('\n');
        }
        each(sub.schedule(), d -> sb.append("  - ").append(d).append('\n'));
        source(sb, sub.source());

        sb.append("\n## 유의 사항\n\n");
        bullets(sb, cautions);

        sb.append("\n## 미확인 항목\n\n");
        if (unverified == null || unverified.stream().noneMatch(BidReport::has)) {
            sb.append("- 없음\n");
        }
        else {
            each(unverified, u -> sb.append("- ").append(u).append('\n'));
        }
        return sb.toString();
    }

    private static void row(StringBuilder sb, String label, String value) {
        sb.append("| ").append(label).append(" | ")
                .append(value(value).replace("|", "\\|").replaceAll("\\s*\\n\\s*", " ")).append(" |\n");
    }

    private static void check(StringBuilder sb, String label, String value) {
        sb.append("- [ ] ").append(label).append(": ").append(value(value)).append('\n');
    }

    private static void bullets(StringBuilder sb, List<String> items) {
        if (items == null || items.stream().noneMatch(BidReport::has)) {
            sb.append("- ").append(UNVERIFIED).append('\n');
            return;
        }
        each(items, item -> sb.append("- ").append(item).append('\n'));
    }

    private static void source(StringBuilder sb, String source) {
        if (has(source)) {
            sb.append("\n근거: ").append(source.strip()).append('\n');
        }
    }

    private static void each(List<String> items, Consumer<String> action) {
        if (items != null) {
            items.stream().filter(BidReport::has).map(String::strip).forEach(action);
        }
    }

    private static boolean has(String value) {
        return value != null && !value.isBlank();
    }

    private static String value(String value) {
        return has(value) ? value.strip() : UNVERIFIED;
    }
}
