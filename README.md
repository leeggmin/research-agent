# Research Agent — V1 Single Agent with Tools

Spring AI 기반 **도구 기반 단일 에이전트**입니다. LLM이 웹 검색·문서 조회·GitHub 조회 도구를 스스로 선택해 반복 실행하고, 출처가 포함된 한국어 Markdown 보고서를 반환합니다. 애플리케이션은 실행 한도, 시간 제한, 오류 처리, 출처 검증을 담당합니다.

## 기술 스택

| 항목         | 버전/선택                                                       |
| ------------ | --------------------------------------------------------------- |
| Java         | 21 (Gradle toolchain)                                           |
| Spring Boot  | 4.2.0                                                           |
| Spring AI    | 2.1.0 (BOM)                                                     |
| LLM          | OpenAI (`spring-ai-starter-model-openai`)                     |
| 웹 검색      | Tavily Search API (`WebSearchService` 인터페이스로 교체 가능) |
| 웹 문서 읽기 | Spring `RestClient` + Jsoup                                   |
| GitHub       | GitHub REST API (읽기 전용)                                     |
| 관측         | Spring Boot Actuator, Micrometer                                |

## 실행

```powershell
$env:OPENAI_API_KEY = "<OpenAI API 키>"
$env:TAVILY_API_KEY = "<Tavily API 키>"        # 없으면 searchWeb 도구가 오류를 반환하고 나머지 도구만 사용
$env:GITHUB_TOKEN   = "<선택: GitHub 토큰>"     # 없으면 비인증 요청(시간당 호출 제한 낮음)
$env:SPRING_AI_OPENAI_CHAT_MODEL = "<선택: 모델명>"  # 도구 호출을 지원하는 모델

.\gradlew.bat bootRun
```

API 키는 환경변수로만 전달하고 Git에 커밋하지 않습니다.

### 로컬 LLM으로 실행 (OpenAI 호환 서버)

OpenAI 대신 vLLM, LM Studio 등 OpenAI 호환 API를 제공하는 로컬 서버를 사용하려면 `local-llm` 프로필로 실행합니다. 설정은 `src/main/resources/application-local-llm.yml`에 있으며, 이 프로필에서는 `OPENAI_API_KEY`가 필요 없습니다.

```powershell
$env:LOCAL_LLM_BASE_URL = "http://192.168.200.230:8002/v1"  # 선택: 기본값과 다를 때만 설정, /v1 까지 포함
$env:LOCAL_LLM_MODEL    = "inkling-2-mini"                  # 선택: 서버의 /v1/models 에 표시되는 모델 ID
$env:LOCAL_LLM_API_KEY  = "<선택: 서버에 인증이 설정된 경우>"

.\gradlew.bat bootRun --args='--spring.profiles.active=local-llm'
```

- 모델과 서버가 도구 호출(tool calling)을 지원해야 합니다. vLLM은 서버 실행 시 `--enable-auto-tool-choice`, `--tool-call-parser` 옵션이 필요합니다.
- 로컬 모델은 응답이 느릴 수 있어 이 프로필에서는 실행 제한 시간을 600초로 늘렸습니다.

### 웹 화면

서버 실행 후 브라우저에서 `http://localhost:8080/`을 열면 질문 입력, 실행 상태·도구 호출 기록, 보고서를 한 화면에서 볼 수 있습니다. 보고서의 Markdown은 CDN의 marked·DOMPurify로 렌더링하며, CDN에 접속할 수 없으면 원문 텍스트로 표시합니다.

### 일일 기술 동향 조사 (예약 실행)

`research.trend.*` 설정에 따라 매일 오전 9시(Asia/Seoul)에 같은 에이전트가 설정된 주제의 최근 24시간 동향을 조사하고, 보고서를 `reports/trends/{날짜}-tech-trends.md`로 저장합니다. 같은 날 다시 실행하면 시각이 붙은 새 파일로 저장하며, `reports/`는 Git에서 제외됩니다. 저장된 보고서는 `http://localhost:8080/trends.html`에서 보고, **지금 실행** 버튼으로 예약 시각을 기다리지 않고 실행할 수 있습니다.

| 설정                               | 기본값                           | 설명                                                                |
| ---------------------------------- | -------------------------------- | ------------------------------------------------------------------- |
| `research.trend.enabled`         | `true`                         | 예약 실행 여부. `false`여도 수동 실행 가능                        |
| `research.trend.cron` / `zone` | `0 0 9 * * *` / `Asia/Seoul` | 실행 시각 (초 분 시 일 월 요일)                                     |
| `research.trend.topics`          | AI 에이전트 프레임워크 외 2개    | 조사 주제 목록                                                      |
| `research.trend.time-range`      | `day`                          | 웹 검색의 발행일 기준 기간 (`day`, `week`, `month`, `year`) |
| `research.trend.output-dir`      | `reports/trends`               | 보고서 저장 폴더 (실행 위치 기준)                                   |

- 최신 자료 검색은 Tavily의 `time_range`를 사용하므로 `TAVILY_API_KEY`가 필요합니다. 키가 없으면 에이전트가 GitHub 릴리스 페이지 등으로 대신 조사하고, 그 사실을 보고서에 적습니다.
- 예약 실행은 서버가 켜져 있어야 동작하며, 그 시각에 꺼져 있었다면 나중에 따로 실행하지 않습니다.
- 주제가 많으면 도구 호출 한도(`research.agent.max-tool-calls`)에 도달해 `PARTIAL`이 될 수 있습니다.

### NIA 입찰공고 키워드 추천

[한국지능정보사회진흥원 입찰공고 게시판](https://www.nia.or.kr/site/nia_kor/ex/bbs/List.do?cbIdx=78336)에서 관심 키워드에 맞는 마감 전 공고를 찾아 적합도, 추천 이유, 3줄 요약과 함께 추천합니다. `http://localhost:8080/bids.html`에서 키워드를 관리하고 추천 결과를 봅니다.

1. **후보 탐색 (LLM 없음):** 최근 `scan-days`(기본 30일) 안에 등록된 공고의 공고명과 본문 입찰개요에서 관심 키워드를 찾습니다. 제외 키워드가 있거나 제출 마감이 지난 공고는 뺍니다. 마감일과 사업금액은 본문에서 읽습니다.
2. **분석 (에이전트):** 후보마다 분석 에이전트가 공고 본문과 첨부(HWPX: 공고서, 제안요청서)에서 필요한 부분을 찾아 읽고 보고서를 씁니다. 도구: `getBidNotice`(기본 정보·문서 목록), `searchBidDocument`(키워드 주변 발췌), `readBidDocument`(위치 지정 읽기). 보고서는 `reports/bids/{bcIdx}.md`로 저장하며, 이미 분석한 공고는 다시 분석하지 않습니다.
3. **추천 판단 (LLM 1회):** 보고서, 공고 본문 앞부분, 관심 키워드를 보고 적합도(1~5), 추천 이유, 3줄 요약을 만듭니다. 결과는 `reports/bids/recommendations.json`에 저장합니다.

- 매일 09:30(Asia/Seoul, `research.bid.enabled`)에 자동 실행되며, 화면의 **지금 추천 받기**로 바로 실행할 수 있습니다(백그라운드 실행, 진행 상황 표시).
- 공고 한 건 분석에 로컬 LLM 기준 수 분이 걸리므로, 1회 실행에서 마감이 가까운 순으로 최대 `max-per-run`(기본 5)건만 새로 분석합니다. 나머지는 '분석 대기'로 표시되고 다음 실행에서 처리합니다. 분석에 실패한 공고도 다음 실행에서 다시 시도합니다.
- 키워드는 화면에서 수정하며 `reports/bids/keywords.json`에 저장됩니다(없으면 `application.yml`의 `include-keywords`, `exclude-keywords` 사용). 키워드를 바꾸면 분석은 재사용하고 적합도만 다시 판단합니다.
- 화면 아래 **전체 공고** 목록에서 공고를 검색하고 개별로 분석할 수도 있습니다.
- 첨부는 HWPX만 읽습니다(최근 공고 첨부는 모두 HWPX). HWP·PDF 첨부는 지원하지 않는다고 에이전트에 알려 주며, 이때는 공고 본문으로 분석합니다.
- 문서가 길면 `research.agent.timeout`(로컬 프로필 600초)에 걸려 분석이 `PARTIAL`이 될 수 있습니다. 이때 추천 카드에 '문서 일부만 확인' 표시가 붙고, 요약은 공고 본문을 함께 참고해 작성합니다.

### 요청 예시

```powershell
$body = [Text.Encoding]::UTF8.GetBytes('{"query":"Spring AI와 LangChain4j의 모델 지원, MCP 연동, 에이전트 구현 방식을 비교해 줘"}')
Invoke-RestMethod -Method Post http://localhost:8080/api/research -ContentType 'application/json; charset=utf-8' -Body $body
```

| API                                           | 설명                                          |
| --------------------------------------------- | --------------------------------------------- |
| `POST /api/research`                        | 조사 실행 (동기). 요청: `{"query": "..."}`  |
| `GET /api/research/{runId}`                 | 최근 실행 결과 조회 (메모리 저장, 최대 100건) |
| `GET /api/trends`                           | 동향 조사 예약 설정과 저장된 보고서 목록      |
| `POST /api/trends/run`                      | 동향 조사 즉시 실행 (동기)                    |
| `GET /api/trends/{fileName}`                | 저장된 동향 보고서 Markdown 조회              |
| `GET /api/bids?page=&keyword=`              | NIA 입찰공고 목록 (분석 여부 포함)            |
| `POST /api/bids/{bcIdx}/analysis`           | 공고 분석 실행 (동기)                         |
| `GET /api/bids/{bcIdx}/analysis`            | 저장된 공고 분석 보고서 Markdown 조회         |
| `GET /api/bids/recommendations`             | 추천 공고 목록과 실행 상태                    |
| `POST /api/bids/recommendations/run`        | 추천 실행 시작 (백그라운드, 실행 중이면 409)  |
| `PUT /api/bids/recommendations/profile`     | 관심·제외 키워드 저장                        |
| `GET /actuator/metrics/research.agent.runs` | 실행 시간/횟수 메트릭                         |

응답 필드: `runId`, `status`(COMPLETED/PARTIAL/FAILED), `stopReason`, `reportMarkdown`, `sources`(실제 조회한 출처), `unverifiedCitations`(조회 없이 인용된 URL), `toolTrace`, `metrics`(durationMs, modelCalls, toolCalls, rejectedToolCalls, 토큰 수), `error`.

## 구조

```text
src/main/java/com/example/research/
├── controller/  ResearchController          REST API
├── agent/       ResearchAgent               실행 제어(시간 제한, 동시 실행 제한, 결과 정리)
│                AgentGuardAdvisor           도구 루프 내부의 매 모델 호출마다 한도 검사·호출/토큰 측정
├── tool/        ResearchTools               @Tool: searchWeb, readWebPage, searchGitHub, readGitHubFile
├── service/     TavilyWebSearchService, WebPageReader, GitHubService,
│                UrlSafetyValidator(SSRF), ExternalCallExecutor(재시도), ReportService
├── state/       ResearchRunState(실행 상태·예산), ResearchRunRepository(메모리)
├── trend/       TrendScheduler(매일 예약 실행), TrendReportService(질문 구성·파일 저장), TrendController
├── bid/         NiaBidClient·NiaBidParser(게시판 조회), HwpxTextExtractor(HWPX 텍스트), BidTools(@Tool),
│                BidAnalysisService(분석·저장), BidMatcher(키워드·마감일 판별), LlmFitAssessor(적합도 판단),
│                BidRecommendationService(추천 실행), BidProfileStore(키워드), BidScheduler, BidController
├── config/      AgentConfig, ResearchProperties
└── dto/         요청·응답 객체
src/main/resources/prompts/research-agent-system.st   에이전트 행동 지침
src/main/resources/prompts/bid-analyst-system.st      입찰공고 분석 에이전트 지침
```

### 에이전트 루프

1. `ChatClient`에 시스템 지침, 사용자 요청, 실행 단위 도구(`ResearchTools`)를 등록하고 호출합니다.
2. Spring AI 2.x의 `ToolCallingAdvisor`가 "모델 호출 → 도구 실행 → 결과를 대화에 추가 → 모델 재호출"을 도구 호출이 없을 때까지 반복합니다. 다음 도구 선택과 종료 판단은 LLM이 합니다(별도 Planner 없음).
3. `AgentGuardAdvisor`(order `HIGHEST_PRECEDENCE + 1000`, 즉 도구 루프 내부)가 매 모델 호출 전 시간·호출 한도를 검사하고 호출 후 사용량을 기록합니다.
4. 최종 응답은 `ReportService`가 후처리합니다: 실제 조회한 출처 목록을 덧붙이고, 조회하지 않은 URL 인용을 `unverifiedCitations`로 분리합니다.

### 실행 제어 (`application.yml`의 `research.agent.*`)

| 설정                     | 기본값 | 동작                                                                                                      |
| ------------------------ | ------ | --------------------------------------------------------------------------------------------------------- |
| `max-tool-calls`       | 12     | 초과 호출은 실행하지 않고 `BUDGET_EXHAUSTED` 결과로 "지금까지 정보로 보고서 작성"을 지시 → `PARTIAL` |
| `max-model-calls`      | 20     | 초과 시 루프 중단, 확보한 정보로 부분 보고서 생성 → `PARTIAL`                                          |
| `timeout`              | 120s   | 초과 시 실행 취소, 부분 보고서 반환 → `PARTIAL`                                                        |
| `final-answer-reserve` | 30s    | 제한 시간 중 이 시간은 보고서 작성용으로 남기고 이후 도구 호출을 거절                                     |
| `max-concurrent-runs`  | 4      | 초과 요청은 `429`                                                                                       |

외부 API는 `research.http.*`의 타임아웃과 제한된 재시도(기본 1회, 네트워크 오류·5xx·429만)를 적용합니다. Spring AI의 `spring.ai.tools.limits.*`는 프레임워크 차원의 안전망으로 설정되어 있습니다.

### 보안

- 도구 결과는 신뢰할 수 없는 데이터로 표시(`notice`)하고, 시스템 지침에서 외부 데이터 내 지시문을 따르지 않도록 명시합니다.
- `readWebPage`: HTTP(S)·기본 포트만 허용, 사용자 정보 포함 URL 차단, 루프백·사설망·링크 로컬(클라우드 메타데이터)·CGNAT·ULA 등으로 해석되는 호스트 차단. 리디렉션은 자동으로 따르지 않고 매 단계 재검증하며 응답 크기를 제한합니다. DNS 재바인딩은 완전히 막지 못하므로 운영 환경에서는 egress 프록시/네트워크 정책을 함께 사용하세요.
- 모든 도구는 읽기 전용이며 파일 저장·명령 실행 도구는 제공하지 않습니다. 보고서는 API 응답으로만 반환합니다.
- 오류 메시지의 API 키/토큰 패턴은 마스킹합니다.

#### NeMo Guardrails SDK

Spring의 `ToolExecutor`가 실제 도구를 실행하기 전에 Python 서비스에 정책 검사를 요청합니다. 서비스는 NeMo Guardrails 0.25 SDK의 `Guardrails.check_async()`를 IORails 엔진으로 호출합니다.

- 에이전트별 허용 목록, 도구 인자의 JSON Schema, `readBidDocument`의 CEL 오프셋 규칙을 검사합니다. 입찰 도구는 애플리케이션이 분석 요청에 지정한 공고만 조회할 수 있습니다. `readWebPage`는 정책 허용 후에도 기존 URL 안전성 검사를 수행합니다.
- 정책 검사는 사전 도구 호출에 적용되며 모델 없이 동작합니다. 검사 거부나 평가 장애 시 도구 결과와 추적에 `BLOCKED`가 표시됩니다. 애플리케이션 로그에서 실행 ID, 도구명, 정책 판단 및 버전을 확인할 수 있습니다.

Python 3.11~3.13 가상 환경에서 아래 명령으로 서비스를 실행합니다. Spring은 `http://127.0.0.1:8765`에 접속합니다.

```sh
python -m pip install -r guardrails/nemo/requirements.txt
DO_NOT_TRACK=1 python -m uvicorn service:app --app-dir guardrails/nemo --host 127.0.0.1 --port 8765
```

```powershell
python -m pip install -r guardrails/nemo/requirements.txt
$env:DO_NOT_TRACK = "1"
python -m uvicorn service:app --app-dir guardrails/nemo --host 127.0.0.1 --port 8765
```

`RESEARCH_TOOL_POLICY_BASE_URL`로 주소를, `RESEARCH_TOOL_POLICY_TIMEOUT_MS`로 타임아웃을 바꿀 수 있습니다. 기본 타임아웃은 2초입니다. 정책 서버는 에이전트에서 접근하는 내부 주소에 바인딩합니다.

[NVIDIA NeMo Guardrails 0.25 검사 API](https://docs.nvidia.com/nemo/guardrails/v0.25.0/run-guardrailed-inference/using-python-apis/check-messages) · [NeMo CEL 가드레일](https://docs.nvidia.com/nemo/guardrails/v0.25.0/configure-guardrails/guardrail-catalog/cel)

## 테스트

LLM과 애플리케이션 서버 없이 정책 클라이언트와 도구 실행기를 포함한 Java 단위 테스트를 실행합니다. 정책 HTTP 응답은 테스트에서 모의합니다.

```sh
./gradlew test --tests 'com.example.research.agent.*' --tests 'com.example.research.bid.*' \
  --tests 'com.example.research.service.*' --tests 'com.example.research.trend.*' \
  --tests 'com.example.research.tool.*'
```

SDK 설치 후 Python 서비스의 정책 검사 함수를 실제 IORails 엔진으로 테스트합니다. 이 테스트에도 모델이나 서버 실행이 필요 없습니다.

```sh
python -B -m unittest discover -s guardrails/nemo -v
```

기존 Spring 컨텍스트 테스트를 포함해 실행하려면 아래 명령을 사용합니다.

```powershell
.\gradlew.bat test
```

- `ResearchAgentTest`: 가짜 `ChatModel`로 도구 선택·반복·종료, 도구 호출 한도, 모델 호출 한도, 시간 초과, 모델 오류 처리 검증
- `UrlSafetyValidatorTest`: SSRF 차단 규칙 검증
- `ReportServiceTest`: 미검증 인용 분리, 부분 보고서 생성 검증
- `TavilyWebSearchServiceTest`: 검색 기간(`time_range`) 전달과 발행일 반환 검증
- `TrendReportServiceTest`: 동향 조사 질문 구성, 보고서 저장·재실행 시 파일 분리, 저장 폴더 밖 파일 조회 차단 검증
- `NiaBidParserTest`·`HwpxTextExtractorTest`·`BidDocumentTest`: 게시판 HTML 파싱, HWPX 텍스트 추출(외부 엔터티 차단 포함), 문서 키워드 검색·구간 읽기 검증
- `BidAnalysisServiceTest`: 분석 보고서 저장, 실패 분석 미저장, 저장 폴더 밖 조회 차단 검증
- `BidMatcherTest`: 공고명·입찰개요 키워드 매칭, 제외 키워드, 공고 형식별 마감일·사업금액 판별 검증
- `BidRecommendationServiceTest`: 추천 후보 선별(기간·마감·제외), 분석 재사용, 키워드 변경 시 적합도만 재판단, 실패 재시도, 중복 실행 방지, 이전 저장 형식 호환 검증
- `BidProfileStoreTest`: 키워드 기본값, 저장 시 정리·유지 검증
