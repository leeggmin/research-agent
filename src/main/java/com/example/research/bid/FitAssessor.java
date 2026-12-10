package com.example.research.bid;

import java.util.List;

import com.example.research.bid.BidProfileStore.BidProfile;

/** 분석 보고서와 관심 키워드를 보고 공고 적합도와 짧은 요약을 만든다. */
public interface FitAssessor {

    /**
     * @param fitScore 1(키워드만 우연히 포함) ~ 5(관심 분야가 사업의 핵심 과업)
     * @param reason   추천(또는 비추천) 이유 1~2문장
     * @param summary  3줄 요약: 사업 내용, 규모·기간, 참여 요건 핵심
     */
    record FitAssessment(int fitScore, String reason, List<String> summary) {
    }

    FitAssessment assess(String title, String report, String noticeOverview, BidProfile profile,
            List<String> matchedKeywords);
}
