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

OpenAI 대신 vLLM, LM Studio 등 OpenAI 호환 API를 제공하는 로컬 서버를 사용하려면 `local-llm` 프로필로 실행합니다. 아래 명령은 **프로젝트 루트의 PowerShell**에서 실행합니다. 설정은 `src/main/resources/application-local-llm.yml`에 있으며, 이 프로필에서는 `OPENAI_API_KEY`가 필요 없습니다.

1. **JDK 21 확인:** `java -version`으로 확인합니다. 17 등 다른 버전이 나오면 JDK 21을 설치하고 `JAVA_HOME`과 `Path`를 해당 JDK로 설정한 뒤 새 PowerShell을 엽니다.
2. **모델 서버 확인:** 기본 주소는 `http://192.168.200.230:8002/v1`, 기본 모델 ID는 `inkling-2-mini`입니다. 다른 서버를 쓴다면 아래 환경변수를 바꿉니다. `/v1/models`에서 모델 ID가 보이는지 확인합니다.

   ```powershell
   Invoke-RestMethod http://192.168.200.230:8002/v1/models
   ```

3. **OPA 1.x 실행:** 별도 PowerShell에서 아래 명령을 실행한 채로 둡니다. OPA가 설치되어 있지 않다면 Docker Desktop을 켠 뒤 Docker 명령을 사용할 수 있습니다. OPA가 꺼져 있으면 앱이 떠 있어도 에이전트 요청은 정책 검사에서 차단됩니다.

   ```powershell
   # OPA가 설치된 경우
   opa run --server --addr 127.0.0.1:8181 policy/tool_authz.rego

   # Docker를 사용하는 경우 (위 명령 대신 실행)
   docker run --rm --name research-opa -p 127.0.0.1:8181:8181 -v "${PWD}/policy:/policy:ro" openpolicyagent/opa:latest run --server --addr 0.0.0.0:8181 /policy/tool_authz.rego
   ```

4. **앱 실행:** 새 PowerShell에서 실행합니다. 기본 모델 주소와 ID를 쓰면 환경변수 세 줄은 생략할 수 있습니다.

   ```powershell
   # 기본값과 다를 때만 지정
   # $env:LOCAL_LLM_BASE_URL = "http://<모델 서버 주소>:<포트>/v1"
   # $env:LOCAL_LLM_MODEL = "<모델 ID>"
   # $env:LOCAL_LLM_API_KEY = "<서버 인증 키>"

   .\gradlew.bat bootRun --args='--spring.profiles.active=local-llm'
   ```

5. **동작 확인:** `http://localhost:8080/actuator/health`에서 기동 상태를 확인하고, `http://localhost:8080/`에서 질문을 입력합니다. OPA 정책과 연결 방법은 아래 [ACS + OPA 가드레일](#acs--opa-가드레일)을 참고합니다.

- 모델과 서버가 도구 호출(tool calling)을 지원해야 합니다. vLLM은 서버 실행 시 `--enable-auto-tool-choice`, `--tool-call-parser` 옵션이 필요합니다.
- 로컬 모델은 응답이 느릴 수 있어 이 프로필에서는 실행 제한 시간을 600초로 늘렸습니다.

### 웹 화면

서버 실행 후 브라우저에서 `http://localhost:8080/`을 열면 질문 입력, 실행 상태·도구 호출 기록, 보고서를 한 화면에서 볼 수 있습니다. 보고서의 Markdown은 CDN의 marked·DOMPurify로 렌더링하며, CDN에 접속할 수 없으면 원문 텍스트로 표시합니다.

### 일일 기술 동향 조사 (예약 실행)

`research.trend.*` 설정에 따라 매일 오전 9시(Asia/Seoul)에 같은 에이전트가 설정된 주제의 최근 24시간 동향을 조사하고, 보고서를 `reports/trends/{날짜}-tech-trends.md`로 저장합니다. 같은 날 다시 실행하면 시각이 붙은 새 파일로 저장하며, `reports/`는 Git에서 제외됩니다. 저장된 보고서는 `http://localhost:8080/trends.html`에서 보고, **지금 실행** 버튼으로 예약 시각을 기다리지 않고 실행할 수 있습니다.

| 설정 | 기본값 | 설명 |
|---|---|---|
| `research.trend.enabled` | `true` | 예약 실행 여부. `false`여도 수동 실행 가능 |
| `research.trend.cron` / `zone` | `0 0 9 * * *` / `Asia/Seoul` | 실행 시각 (초 분 시 일 월 요일) |
| `research.trend.topics` | AI 에이전트 프레임워크 외 2개 | 조사 주제 목록 |
| `research.trend.time-range` | `day` | 웹 검색의 발행일 기준 기간 (`day`, `week`, `month`, `year`) |
| `research.trend.output-dir` | `reports/trends` | 보고서 저장 폴더 (실행 위치 기준) |

- 최신 자료 검색은 Tavily의 `time_range`를 사용하므로 `TAVILY_API_KEY`가 필요합니다. 키가 없으면 에이전트가 GitHub 릴리스 페이지 등으로 대신 조사하고, 그 사실을 보고서에 적습니다.
- 예약 실행은 서버가 켜져 있어야 동작하며, 그 시각에 꺼져 있었다면 나중에 따로 실행하지 않습니다.
- 주제가 많으면 도구 호출 한도(`research.agent.max-tool-calls`)에 도달해 `PARTIAL`이 될 수 있습니다.

### NIA 입찰공고 키워드 추천

[한국지능정보사회진흥원 입찰공고 게시판](https://www.nia.or.kr/site/nia_kor/ex/bbs/List.do?cbIdx=78336)에서 관심 키워드에 맞는 마감 전 공고를 찾아 적합도, 추천 이유, 3줄 요약과 함께 추천합니다. `http://localhost:8080/bids.html`에서 키워드를 관리하고 추천 결과를 봅니다.

1. **후보 탐색 (LLM 없음):** 최근 `scan-days`(기본 30일) 안에 등록된 공고의 공고명과 본문 입찰개요에서 관심 키워드를 찾습니다. 제외 키워드가 있거나 제출 마감이 지난 공고는 뺍니다. 마감일과 사업금액은 본문에서 읽습니다.
2. **분석 (에이전트):** 후보마다 분석 에이전트가 공고 본문과 첨부(HWP·HWPX: 공고서, 제안요청서)에서 필요한 부분을 찾아 읽고 보고서를 씁니다. 도구: `getBidNotice`(기본 정보·문서 목록), `searchBidDocument`(키워드 주변 발췌), `readBidDocument`(위치 지정 읽기). 보고서는 `reports/bids/{bcIdx}.md`로 저장하며, 이미 분석한 공고는 다시 분석하지 않습니다.
3. **추천 판단 (LLM 1회):** 보고서, 공고 본문 앞부분, 관심 키워드를 보고 적합도(1~5), 추천 이유, 3줄 요약을 만듭니다. 결과는 `reports/bids/recommendations.json`에 저장합니다.

- 매일 09:30(Asia/Seoul, `research.bid.enabled`)에 자동 실행되며, 화면의 **지금 추천 받기**로 바로 실행할 수 있습니다(백그라운드 실행, 진행 상황 표시).
- 공고 한 건 분석에 로컬 LLM 기준 수 분이 걸리므로, 1회 실행에서 마감이 가까운 순으로 최대 `max-per-run`(기본 5)건만 새로 분석합니다. 나머지는 '분석 대기'로 표시되고 다음 실행에서 처리합니다. 분석에 실패한 공고도 다음 실행에서 다시 시도합니다.
- 키워드는 화면에서 수정하며 `reports/bids/keywords.json`에 저장됩니다(없으면 `application.yml`의 `include-keywords`, `exclude-keywords` 사용). 키워드를 바꾸면 분석은 재사용하고 적합도만 다시 판단합니다.
- 화면 아래 **전체 공고** 목록에서 공고를 검색하고 개별로 분석할 수도 있습니다.
- 첨부는 HWPX와 구형 HWP(5.0)를 읽습니다. 형식은 확장자가 아니라 파일 내용으로 판별합니다(확장자가 .hwpx인 구형 HWP도 있음). 구형 HWP는 [hwplib](https://github.com/neolord0/hwplib)로 읽고, 문단과 표 칸마다 한 줄로 뽑습니다. PDF 등 다른 형식과 DRM 문서는 지원하지 않는다고 에이전트에 알려 주며, 이때는 공고 본문으로 분석합니다.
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
| `GET /api/trends`                            | 동향 조사 예약 설정과 저장된 보고서 목록      |
| `POST /api/trends/run`                       | 동향 조사 즉시 실행 (동기)                    |
| `GET /api/trends/{fileName}`                 | 저장된 동향 보고서 Markdown 조회              |
| `GET /api/bids?page=&keyword=`               | NIA 입찰공고 목록 (분석 여부 포함)            |
| `POST /api/bids/{bcIdx}/analysis`            | 공고 분석 실행 (동기)                         |
| `GET /api/bids/{bcIdx}/analysis`             | 저장된 공고 분석 보고서 Markdown 조회         |
| `GET /api/bids/recommendations`              | 추천 공고 목록과 실행 상태                    |
| `POST /api/bids/recommendations/run`         | 추천 실행 시작 (백그라운드, 실행 중이면 409)  |
| `PUT /api/bids/recommendations/profile`      | 관심·제외 키워드 저장                         |
| `GET /actuator/metrics/research.agent.runs` | 실행 시간/횟수 메트릭                         |

응답 필드: `runId`, `status`(COMPLETED/PARTIAL/FAILED), `stopReason`, `reportMarkdown`, `sources`(실제 조회한 출처), `unverifiedCitations`(보고서에 적혔지만 원문 조회 기록은 없는 URL), `toolTrace`, `metrics`(durationMs, modelCalls, toolCalls, rejectedToolCalls, 토큰 수), `error`.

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
├── bid/         NiaBidClient·NiaBidParser(게시판 조회), HwpxTextExtractor·HwpTextExtractor(HWPX·HWP 텍스트), BidTools(@Tool),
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
4. 최종 응답은 `ReportService`가 후처리합니다: 실제 조회한 출처 목록을 덧붙이고, 보고서에 적혔지만 원문 조회 기록은 없는 URL을 `unverifiedCitations`로 분리합니다.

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


#### ACS + OPA 가드레일

이 브랜치는 ACS의 네 가지 훅과 판단 집행 구조를 현재 에이전트에 적용한 PoC입니다. Spring 내부 Guardian이 각 훅에서 OPA Data API를 호출합니다.

| 훅 | 검사 시점 | 차단 동작 |
| --- | --- | --- |
| `userMessage` | 사용자 입력 또는 동향·입찰 작업에서 만든 요청을 첫 모델 호출에 전달하기 전 | 모델 호출 없이 `POLICY_BLOCKED` 반환 |
| `toolCallRequest` | 모델이 제안한 도구를 실행하기 전 | 도구를 실행하지 않고 `BLOCKED` 반환 |
| `toolCallResult` | 실행한 도구의 결과 또는 오류를 다음 모델 호출에 전달하기 전 | `BLOCKED` 반환. 결과에서 만든 출처와 관찰 기록도 보관하지 않음 |
| `agentResponse` | 출처를 포함한 최종·부분 보고서를 저장하거나 반환하기 전 | 원문과 관련 필드를 제외하고 `POLICY_BLOCKED` 반환 |

#### 현재 구현의 실행 흐름과 예시

아래는 `POST /api/research`에 `{"query":"Spring AI 도구 호출 방식을 조사해 줘"}`를 보내고 모델이 `searchWeb`을 선택한 경우의 흐름입니다. Spring이 각 훅의 `hook`, 실행 ID(`runId`), 에이전트 종류(`RESEARCH` 또는 `BID`), 검사할 내용(`payload`)을 OPA의 `/v1/data/research_agent/tool_authz/decision`으로 보냅니다. 도구 훅에는 도구 이름과 같은 `toolCallId`도 보냅니다. OPA의 `allow: true`일 때만 다음 단계로 갑니다.

| 순서 | 훅과 OPA에 전달하는 내용 | 현재 정책의 판단 예시 | 거부되면 |
| --- | --- | --- | --- |
| 1 | `userMessage`: `/api/research`에서는 사용자가 입력한 질문(앞뒤 공백 제거). 예약 동향 조사에서는 앱이 만든 날짜·주제별 조사 요청, 입찰 분석에서는 앱이 만든 특정 공고 분석 요청 | 요청 문장이 비어 있지 않고 8,000자 이하이며 아래에 설명한 키·토큰 형태가 없으면 허용. 이 규칙은 `RESEARCH`와 `BID`에 모두 적용 | 모델을 호출하지 않음. 응답은 `FAILED` / `POLICY_BLOCKED`이며 요청 문장을 반환하지 않음 |
| 2 | `toolCallRequest`: 모델이 선택한 `searchWeb`의 인자(예: `{"query":"Spring AI tool calling"}`) | `RESEARCH`에 허용된 도구이고 검색어가 비어 있지 않으며 1,000자 이하면 허용 | 검색을 실행하지 않고 모델에는 `BLOCKED` 도구 응답을 전달. 실행 기록은 `BLOCKED` |
| 3 | `toolCallResult`: 검색 실행 후 `result`, `sources`, `observations`를 묶은 내용. 도구 실행 오류도 `result.status: "ERROR"`로 이 검사를 거침 | `result.status`가 `OK` 또는 `ERROR`이고 출처·관찰 목록이 배열이며 아래 키·토큰 형태가 없으면 허용 | 결과 원문은 모델에 전달하지 않고 `BLOCKED`만 전달. 해당 출처와 관찰도 실행 상태에 추가하지 않음 |
| 4 | `agentResponse`: `ResearchResponse` 전체. 보고서 본문(`reportMarkdown`), 실제 조회한 출처(`sources`), 보고서에 적혔지만 이번 실행에서 원문을 조회한 기록은 없는 URL(`unverifiedCitations`) 등이 포함됨. 시간 초과 등의 부분 보고서도 검사 | 비어 있지 않은 `reportMarkdown`이 200,000자 이하이고 아래 키·토큰 형태가 없으면 허용 | 보고서 원문 대신 `FAILED` / `POLICY_BLOCKED` 응답을 저장·반환 |

**키·토큰 형태 검사를 하는 이유:** 질문이나 외부 웹페이지의 내용에 API 키가 섞여 들어오면 모델 입력에 전달되거나, 도구 호출에 실려 외부로 나가거나, 최종 보고서에 노출될 수 있습니다. 이를 막으려고 OPA가 각 단계에서 OpenAI 키(`sk-...`), GitHub 토큰(`ghp_...`, `github_pat_...` 등), AWS 액세스 키 ID(`AKIA...`), `Bearer ...` 인증 헤더처럼 생긴 긴 문자열을 찾고 해당 단계를 거부합니다. `policy/tool_authz.rego`의 정규식에 맞는 형태만 찾으므로 모든 종류의 비밀값을 판별하는 기능은 아닙니다.

**원문 조회 기록이 없는 URL (`unverifiedCitations`):** 예를 들어 모델이 보고서에 `https://example.com/article`을 근거로 적었지만 이번 실행에서 `readWebPage`로 그 페이지를 열지 않았다면, 앱은 그 URL을 별도 목록에 넣고 보고서에도 직접 확인하라고 표시합니다. 이는 **페이지를 실제로 읽었는지** 구분하는 기록입니다. URL이 조회 목록에 있어도 보고서의 주장 자체가 사실인지 자동으로 검증하는 것은 아닙니다.

입찰 분석에서는 `Agent.BID`와 분석 대상 공고 번호(`noticeId`)를 앱이 지정합니다. 예를 들어 `noticeId`가 `102`인데 모델이 `getBidNotice`에 `{"bcIdx":"103"}`을 넣으면 `toolCallRequest`에서 거부되어 103번 공고를 조회하지 않습니다. 같은 범위 검사는 `searchBidDocument`와 `readBidDocument`에도 적용됩니다. 도구 호출 예산이 이미 소진된 경우에는 정책 호출 전에 예산 응답을 반환하므로 해당 도구의 훅은 실행하지 않습니다.

- `policy/tool_authz.rego`는 인자, 허용된 도구, 요청·보고서 길이, 위에 열거한 키·토큰 형태를 검사합니다. 입찰 도구는 애플리케이션이 분석 요청에 지정한 공고만 조회합니다. `readWebPage`는 정책 허용 후에도 기존 URL 안전성 검사를 수행합니다.
- 평가 장애 시 차단합니다. 로그에서 실행 ID, 훅, 도구 호출 ID, 정책 판단 및 버전을 확인할 수 있습니다.
- 훅 이벤트는 이 PoC의 OPA 입력 형식을 사용합니다. ACS Core의 표준 JSON-RPC 통신, 핸드셰이크, 서명과 세션 감사 체인은 적용 범위 밖입니다.

애플리케이션을 실행할 때 이 브랜치의 Rego 정책으로 OPA 1.x를 먼저 시작합니다. 정책 판단 엔드포인트는 Spring에서 `http://127.0.0.1:8181`을 기본으로 사용합니다.

`RESEARCH_TOOL_POLICY_BASE_URL`로 주소를, `RESEARCH_TOOL_POLICY_TIMEOUT_MS`로 타임아웃을 바꿀 수 있습니다. 기본 타임아웃은 2초입니다. 정책 서버는 에이전트에서 접근하는 내부 주소에 바인딩합니다.

[OWASP ACS 훅 명세](https://owasp-genai-acs.org/docs/spec/instrument/hooks/) · [OPA Data API](https://www.openpolicyagent.org/docs/rest-api#data-api)

## 테스트

LLM과 애플리케이션 서버 없이 정책 클라이언트와 도구 실행기를 포함한 Java 단위 테스트를 실행합니다. 정책 HTTP 응답은 테스트에서 모의합니다.

```sh
./gradlew test --tests 'com.example.research.agent.*' --tests 'com.example.research.bid.*' \
  --tests 'com.example.research.service.*' --tests 'com.example.research.trend.*' \
  --tests 'com.example.research.tool.*'
```

서버를 시작하지 않고 Rego 정책을 검사합니다.

```sh
opa test policy -v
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
- `NiaBidParserTest`·`HwpxTextExtractorTest`·`HwpTextExtractorTest`·`BidDocumentTest`: 게시판 HTML 파싱, HWPX 텍스트 추출(외부 엔터티 차단 포함), 구형 HWP 텍스트 추출(표 칸 줄바꿈, 내용 기준 형식 판별), 문서 키워드 검색·구간 읽기 검증
- `BidAnalysisServiceTest`: 분석 보고서 저장, 실패 분석 미저장, 저장 폴더 밖 조회 차단 검증
- `BidMatcherTest`: 공고명·입찰개요 키워드 매칭, 제외 키워드, 공고 형식별 마감일·사업금액 판별 검증
- `BidRecommendationServiceTest`: 추천 후보 선별(기간·마감·제외), 분석 재사용, 키워드 변경 시 적합도만 재판단, 실패 재시도, 중복 실행 방지, 이전 저장 형식 호환 검증
- `BidProfileStoreTest`: 키워드 기본값, 저장 시 정리·유지 검증
