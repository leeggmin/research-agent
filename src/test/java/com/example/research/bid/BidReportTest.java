package com.example.research.bid;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class BidReportTest {

    @Test
    void rendersFencedJsonAnswerAsReportWithChecklistAndUnverifiedValues() {
        String answer = """
                ```json
                {
                  "title": "2027년 AI 플랫폼 운영",
                  "snapshot": {"noticeNumber": "R26BK01881450-000", "budget": "228,684,820원(부가가치세 포함)",
                    "contractMethod": "제한경쟁 | 협상에 의한 계약", "source": "공고 본문 1. 입찰개요"},
                  "overview": "플랫폼을 안정적으로 운영한다.",
                  "tasks": [{"area": "운영", "items": ["장애 대응", " "], "source": "제안요청서 Ⅰ-3"}],
                  "requirementSummary": "총 2개 — SFR 2",
                  "qualifications": {"industry": "소프트웨어사업자(업종코드 1468)", "companySize": "중소기업",
                    "others": ["직접생산확인증명서 보유"], "source": "공고 본문 3. 입찰참가자격"},
                  "evaluation": {"weights": "기술 90%, 가격 10%", "negotiationThreshold": "기술 85% 이상"},
                  "submission": {"order": "제안서 제출 완료 후 가격입찰서 제출", "documents": ["제안서"], "schedule": []},
                  "cautions": [],
                  "unverified": ["사업기간"],
                  "extra": "무시"
                }
                ```
                """;

        String markdown = BidReport.toMarkdown(answer);

        assertThat(markdown).startsWith("# 2027년 AI 플랫폼 운영\n")
                .contains("| 사업금액 | 228,684,820원(부가가치세 포함) |")
                .contains("| 계약방법 | 제한경쟁 \\| 협상에 의한 계약 |")
                .contains("| 사업기간 | 미확인 |")
                .contains("- 플랫폼을 안정적으로 운영한다.")
                .contains("- **운영** (제안요청서 Ⅰ-3)\n  - 장애 대응\n")
                .contains("요구사항: 총 2개 — SFR 2")
                .contains("- [ ] 업종 등록: 소프트웨어사업자(업종코드 1468)", "- [ ] 기업 규모: 중소기업",
                        "- [ ] 인증·증명서: 미확인", "- [ ] 직접생산확인증명서 보유")
                .contains("근거: 공고 본문 3. 입찰참가자격")
                .contains("- 제출 순서: 제안서 제출 완료 후 가격입찰서 제출")
                .contains("- 일정:\n  - 미확인")
                .contains("## 유의 사항\n\n- 미확인")
                .contains("## 미확인 항목\n\n- 사업기간");
    }

    @Test
    void keepsModelTextWhenAnswerIsNotJson() {
        String markdown = BidReport.toMarkdown("# 보고서\n표 형식으로 썼습니다.");

        assertThat(markdown).startsWith("> **참고:** 모델 응답을 보고서 형식으로 해석하지 못해")
                .endsWith("# 보고서\n표 형식으로 썼습니다.");
    }
}
