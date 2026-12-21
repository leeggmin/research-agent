# 비교 실험 스크립트 기록

Inkling 직접 호출과 에이전트 비교(v3~v10)에 쓴 스크립트를 정리한다. v10 준비(2026-12-17) 때 더 쓰지 않는 스크립트를 지웠다. 지운 파일은 커밋 `01746d7`에 그대로 남아 있다.

## 지금 쓰는 스크립트 (`scripts/`)

| 파일 | 하는 일 |
| --- | --- |
| [inkling_v10.py](../scripts/inkling_v10.py) | v10 단계별 명령. `check`(자료 수집·모델 상한 확인), `bids-direct`·`bids-agent`(입찰 사람 방식·8081 추천), `research-direct`·`research-agent`(기술 조사 plain·docs·8081 `/api/research`), `research-check`(관점·인용 검사), `summarize`, `progress`(진행 기록 문서), `aggregate` |
| [run_inkling_v10.py](../scripts/run_inkling_v10.py) | v10 반복 측정. 상한을 확인하지 못했거나 요청이 상한을 넘거나 `TAVILY_API_KEY`가 없으면 시작하지 않는다. 단계마다 `status.json`·`progress.md`를 고치고 회차마다 `RUN n/N DONE`을 출력한다. 앱 키워드는 `inkling_v10.PROFILE`을 `keywords.json`으로 넣어 맞춘다. `--tag`를 주면 회차 이름이 `<tag>-r<n>`이 되고 이전 진행 기록에 이어 붙는다(다른 입력 정책의 보조 회차용) |
| [research_sources.json](../scripts/research_sources.json) | 기술 조사 docs 직접 호출에 붙이는 공식 문서 13건(Spring AI 9건·LangChain4j 4건, 관점별). Spring AI 2.0 개편 뒤 개요 + 핵심 하위 페이지로 바꿈(2026-12-18) |
| [nia_scan.py](../scripts/nia_scan.py) | NIA 게시판 후보 수집, 공고 상세, 첨부 글자 추출(HWPX, 구형 HWP). 앱과 같은 규칙 |
| [inkling_capture_proxy.py](../scripts/inkling_capture_proxy.py) | 모델 호출을 가로채 요청·응답·시간을 기록하는 프록시(포트 8999) |
| [check_bid_report_facts.py](../scripts/check_bid_report_facts.py) + [bid_facts.json](../scripts/bid_facts.json) | 보고서의 핵심 사실 포함 여부와 제출 순서 검사. 공고별 사실은 JSON에 있다 |
| [check_bid_report_numbers.py](../scripts/check_bid_report_numbers.py) | 보고서의 금액·코드·날짜가 원문에 있는지 검사 |
| [requirements.txt](../scripts/requirements.txt) | `requests`, `beautifulsoup4`, `olefile` |

v10 준비 때 바꾼 점은 다음과 같다.

- `nia_scan.py`
  - 구형 HWP를 읽는다. 앱의 `HwpTextExtractor`와 같은 모양으로 뽑는다. 30270 공고서에서 두 결과가 글자 하나까지 같았다(21,931자).
  - 첨부 형식을 확장자가 아니라 파일 내용으로 판별한다.
  - Python 3.10에서도 돈다. f-string 안의 역슬래시를 없앴다.
- 검사 스크립트 두 개
  - 회차 폴더의 `bid-<공고>-<경로>.report.md`를 모두 찾는다.
  - v8·v9 폴더도 그대로 검사된다. v9를 다시 검사한 결과가 기록과 같았다.
- `inkling_capture_proxy.py`: 모델 서버 응답 대기 한도를 1,500초에서 3,600초로 늘렸다. v10 직접 호출(재시도 없음)이 프록시에서 끊기지 않게 하기 위해서다.

## 지운 스크립트

| 파일 | 쓴 버전 | 하던 일 |
| --- | --- | --- |
| [compare_inkling_v3.py](https://github.com/leeggmin/research-agent/blob/01746d7/scripts/compare_inkling_v3.py) | v3 | 기술 조사: 도구 없는 직접 호출과 8080 에이전트 응답 기록 |
| [compare_inkling_v3_bids.py](https://github.com/leeggmin/research-agent/blob/01746d7/scripts/compare_inkling_v3_bids.py) | v3 | 입찰: 에이전트가 찾은 후보로 직접 추천 1회 vs 에이전트 |
| [compare_inkling_direct_self_fetch.py](https://github.com/leeggmin/research-agent/blob/01746d7/scripts/compare_inkling_direct_self_fetch.py) | v3 | 도구 없는 모델에 NIA 게시판을 직접 조회하라고 요청 |
| [summarize_inkling_v3.py](https://github.com/leeggmin/research-agent/blob/01746d7/scripts/summarize_inkling_v3.py) | v3 | v3 집계 |
| [compare_inkling_v4.py](https://github.com/leeggmin/research-agent/blob/01746d7/scripts/compare_inkling_v4.py) | v4~v8 | `research`, `bids-direct`(자체 스캔, 본문 앞 14,000자 + 제안요청서 앞 24,000자, 두 공고 묶음 추천 JSON 1회), `bids-agent`, `model-only` |
| [summarize_inkling_v4.py](https://github.com/leeggmin/research-agent/blob/01746d7/scripts/summarize_inkling_v4.py) | v4~v9 | 회차별 호출 시간·토큰 집계(`token-breakdown.json`), 페이로드 색인 |
| [run_inkling_bids_repeat.py](https://github.com/leeggmin/research-agent/blob/01746d7/scripts/run_inkling_bids_repeat.py) | v8 | 입찰 경로 3회 반복 실행 |
| [aggregate_inkling_repeats.py](https://github.com/leeggmin/research-agent/blob/01746d7/scripts/aggregate_inkling_repeats.py) | v8 | v8 반복 집계 |
| [compare_inkling_v9.py](https://github.com/leeggmin/research-agent/blob/01746d7/scripts/compare_inkling_v9.py) | v9 | 에이전트 요청을 녹화했다가 도구 절만 빼고 다시 보내는 직접 경로(`templates`, `direct-matched`, `verify`). `BidReport` 렌더링의 Python 이식본 포함 |
| [run_inkling_v9.py](https://github.com/leeggmin/research-agent/blob/01746d7/scripts/run_inkling_v9.py) | v9 | v9 반복 실행. 유휴 대기·부하 기록·순서 교대는 `run_inkling_v10.py`로 옮겼다 |
| [aggregate_inkling_v9.py](https://github.com/leeggmin/research-agent/blob/01746d7/scripts/aggregate_inkling_v9.py) | v9 | v9 집계 |

예전 측정을 다시 돌리려면 지운 파일을 되살린다. `compare_inkling_v9.py`는 `compare_inkling_v4.py`를 불러 쓰므로 함께 되살려야 한다.

```
git checkout 01746d7 -- scripts/compare_inkling_v4.py scripts/summarize_inkling_v4.py
```

측정 결과(`reports/`)는 지우지 않았다. 예전 문서의 스크립트 링크는 커밋 `01746d7`의 GitHub 주소로 바꿨다.
