# Inkling 직접 호출과 에이전트 비교 v5

측정: 2026-12-17 (Asia/Seoul) · 모델: `inkling-2-mini` · [v4 결과](inkling_comparison_v4.md) · [v5 원본 및 집계](../reports/inkling-comparison-v5/20261217-090859/payload-index.md)

## 결과 요약

| 작업 | 경로 | v4 시간 | v5 시간 | v4 토큰 | v5 토큰 | v5 결과 |
| --- | --- | ---: | ---: | ---: | ---: | --- |
| 기술 조사 | 도구 없는 직접 호출 | 119.3초 | 85.0초 | 4,211 | 2,942 | 출처 확인 불가를 명시한 비교문 작성 |
| 기술 조사 | 8080 에이전트, 웹 검색 사용 | 400.6초 | 265.8초 | 190,240 | 74,914 | `COMPLETED`, 출처 7건 |
| 입찰 추천 | 자체 NIA 수집 + 직접 호출 1회 | 228.4초 | 208.1초 | 69,232 | 69,612 | 30270·30266 모두 평가 |
| 입찰 추천 | 8081 에이전트 | 첫 실행 1,102.2초, 30270 실패 | 701.4초 | 첫 실행 663,254 | 382,536 | 30270·30266 모두 첫 실행에서 `READY` |
| 입찰 추천 | 도구와 수집 자료 없는 모델 단독 | 24.7초 | 32.5초 | 1,270 | 1,490 | 게시판 접속 불가를 밝히고 추천하지 않음 |

v4에서 30270을 재시도하여 **두 공고를 모두 성공시킨 실행만** 합산하면 입찰 에이전트 비용은 약 803.8초, 633,219토큰이었다. v5는 그 기준으로 시간 약 12.7%, 토큰 약 39.6% 감소했다. v4의 실패한 첫 시도까지 포함하면 차이는 더 크지만, 같은 성공 범위를 비교하기 위해 위 성공 기준을 우선 사용했다.

기술 조사 에이전트는 v4 대비 시간 33.7%, 토큰 60.6% 감소했다. v5의 웹 검색 관련 도구 호출은 12회이고, 그중 문서 URL 한 건이 HTTP 404였다. 보고서에 연결된 출처는 7건이며 미검증 인용은 2건이다(v4는 출처 4건, 미검증 인용 6건). 이는 이번 한 번의 실행 결과이며 성능 차이의 통계적 유의성을 뜻하지 않는다.

도구 없는 직접 호출의 토큰 감소는 성능 수정 효과로 해석할 수 없다. v4·v5 요청은 질문의 기준일(12월 16일/17일) 외에 같고 입력 토큰도 둘 다 162개다. `temperature`나 `seed`를 고정하지 않은 단일 생성에서 응답 길이가 달라졌다. 출력 1,269토큰 차이는 추론 토큰 605개(1,336→731)와 나머지 응답 토큰 664개(2,713→2,049)로 나뉜다. 응답 본문도 4,350자에서 2,999자로 짧아졌다. 동일 요청의 반복 측정이 없어 변동 폭이나 원인을 더 좁혀 단정할 수 없다.

## 동일한 측정 조건과 변경된 조건

- [v4 측정 스크립트](https://github.com/leeggmin/research-agent/blob/01746d7/scripts/compare_inkling_v4.py)와 [집계 스크립트](https://github.com/leeggmin/research-agent/blob/01746d7/scripts/summarize_inkling_v4.py)를 그대로 사용했다. 실행 순서는 `research`, `bids-direct`, `bids-agent`, `model-only`였다. 모델 호출은 순차 실행했다.
- 기술 조사 에이전트는 기존 `localhost:8080`을 사용했다. **웹 검색 도구가 적용된 서버는 8080뿐**이다. 입찰 추천 에이전트는 별도 `localhost:8081`에서 실행했고, 모델 호출은 포트 8999의 캡처 프록시를 거쳐 기록했다. 8081의 입찰 출력은 `reports/compare-bids-v5`로 분리했다.
- 질문의 기준일은 스크립트가 실행일을 넣으므로 v4의 2026-12-16에서 v5의 2026-12-17로 바뀌었다. NIA 후보는 두 실행 모두 30270, 30266으로 같았다. 모델 응답과 외부 검색 결과에는 실행 시점에 따른 변동이 있을 수 있다.
- 토큰은 모델 서버의 `usage`에 보고된 입력과 출력의 합계다. 에이전트 토큰은 각 모델 호출을 합산했다. 입찰 후보 수집 시간과 모델 호출 시간도 함께 계산했다.

## 기술 조사

직접 호출은 웹을 읽을 수 없어 실제 확인 출처를 인용하지 않았다. 8080 에이전트는 웹 검색과 문서 읽기를 사용해 Spring AI와 LangChain4j의 도구 호출, MCP, Spring 연동, 운영 기능을 비교했다. v5는 모델 호출 7회, 도구 호출 12회, 입력 64,086토큰, 출력 10,828토큰이었다. [직접 응답](../reports/inkling-comparison-v5/20261217-090859/research-direct.answer.md) · [에이전트 보고서](../reports/inkling-comparison-v5/20261217-090859/research-agent.report.md)

## NIA 입찰 추천

두 경로 모두 자체 수집에서 30270과 30266을 찾았다. 직접 경로는 공고와 제안요청서 발췌를 한 번의 호출로 평가했고, 에이전트는 공고별 검색·읽기·적합도 평가를 수행했다.

| 공고 | v4 직접 | v4 에이전트 | v5 직접 | v5 에이전트 |
| --- | ---: | ---: | ---: | ---: |
| 30270 온라인 디지털배움터 플랫폼 | 4점 | 첫 실행 실패, 재시도 4점 | 4점 | 4점, 첫 실행 완료 |
| 30266 AI데이터안심활용센터 | 5점 | 3점 | 4점 | 4점, 첫 실행 완료 |

v5 에이전트의 공고별 토큰은 30270 분석 163,242개 + 적합도 11,446개, 30266 분석 196,135개 + 적합도 11,713개다. 합계 382,536개다. 직접 경로의 후보 수집은 16.8초, 문서 준비는 2.1초, 모델 호출은 189.2초였다. 직접 응답은 30270과 30266 모두 사업금액, 기간, 참가 자격을 기재했다. 30266의 점수는 v4와 달라졌으므로 점수 차이만으로 정답률 향상을 판단하지 않았다. [직접 응답](../reports/inkling-comparison-v5/20261217-090859/bid-direct.answer.md) · [에이전트 최종 결과](../reports/inkling-comparison-v5/20261217-090859/bid-agent-final.response.json)

도구 없는 모델 단독 경로는 NIA 게시판이나 첨부 문서를 확인할 수 없다고 밝히고 공고를 지어내지 않았다. [모델 단독 응답](../reports/inkling-comparison-v5/20261217-090859/bid-model-only.answer.md)

## 재현 및 원본

> 아래 명령의 측정 스크립트는 v10 준비 때 지웠다. 되살리는 방법은 [비교 실험 스크립트 기록](inkling_comparison_scripts.md)에 있다.

```powershell
python scripts/inkling_capture_proxy.py --out reports/inkling-comparison-v5/20261217-090859/model-calls --port 8999
.\gradlew.bat bootRun --args="--server.port=8081 --spring.profiles.active=local-llm --spring.ai.openai.base-url=http://127.0.0.1:8999/v1 --research.bid.output-dir=reports/compare-bids-v5 --research.agent.timeout=1200s --research.bid.enabled=false --research.trend.enabled=false"
python scripts/compare_inkling_v4.py research bids-direct bids-agent model-only --out reports/inkling-comparison-v5/20261217-090859 --analysis-dir reports/compare-bids-v5
python scripts/summarize_inkling_v4.py reports/inkling-comparison-v5/20261217-090859
```

원본 요청·응답은 [페이로드 색인](../reports/inkling-comparison-v5/20261217-090859/payload-index.md), 호출별 시간과 토큰은 [집계 JSON](../reports/inkling-comparison-v5/20261217-090859/token-breakdown.json)에 있다. 재실행할 때는 새 출력 디렉터리와 빈 입찰 결과 디렉터리를 사용해야 한다.
