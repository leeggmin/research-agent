# AI 에이전트 아키텍처 및 설계 패턴 조사

이 문서는 AI 에이전트의 구성 요소와 실행 방식을 정리하고, Microsoft와 Spring AI의 설계 가이드를 비교한다. 이어서 Spring AI와 로컬 LLM으로 구현한 기술 조사 에이전트에 이 분류를 적용한다. 패턴별 예시는 설계 방식에 대한 설명이며, 실습에서 구현한 범위는 3장에 별도로 구분했다.

## 1. AI 에이전트의 개념과 구성

### 1.1 모델 호출, 워크플로, 에이전트의 차이

**AI 에이전트**는 목표를 받은 뒤 사용할 도구와 다음 행동을 선택하고, 도구 실행 결과에 따라 행동을 이어 가거나 작업을 종료하는 시스템을 말한다. 언어 모델이 판단을 맡고, 애플리케이션이 도구 실행, 상태 관리, 권한 및 종료 조건을 담당한다.

예를 들어 “Spring AI와 LangChain4j를 비교해 달라”는 요청에 LLM을 직접 호출하면, 시스템은 별도로 연결된 도구가 없는 한 외부 문서를 확인하지 않고 답변을 생성한다. 워크플로는 `두 프로젝트의 README 읽기 → 비교 → 결과 작성`처럼 코드에서 정한 절차를 따른다. 에이전트는 요청과 중간 결과를 보고 README나 공식 문서 중 무엇을 읽을지, 근거가 부족해 추가 조회가 필요한지를 결정한다.

### 1.2 주요 구성 요소

| 구성 요소               | 역할                                                                                   | 고려 사항                                                                                                   |
| ----------------------- | -------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------- |
| 모델과 실행 지침        | 목표를 해석하고 다음 도구 또는 최종 응답을 선택한다.                                   | 작업 범위, 사용할 수 있는 도구, 종료 조건, 산출물 기준을 제공한다.                                          |
| 도구 호출(Tool Calling) | 모델이 도구 이름과 인자를 반환하고, 애플리케이션이 입력을 검사해 실제 작업을 수행한다. | 도구 입력 스키마, 권한, 오류 처리. 모델이 임의로 코드를 실행하는 것과는 다르다.                             |
| 실행 루프와 상태        | 도구 결과를 모델에 돌려주고, 다음 호출 또는 종료까지 반복한다.                         | 도구 결과·조회 출처·호출 횟수 등 실행 상태를 관리한다. 반복에 필요한 상태와 실행 간 장기 메모리는 별개다. |
| 가드레일과 관측         | 실행 범위를 제한하고 수행 내역을 추적한다.                                             | 읽기·쓰기 권한, 시간·호출 예산, 도구 호출 기록과 오류 로그.                                               |
| 트리거                  | 작업을 언제 시작할지 정한다.                                                           | 사용자 API 요청, 예약 스케줄, 웹훅, 메시지 큐 등에서 선택한다.                                              |

## 2. 아키텍처 및 설계 패턴

### 2.1 Microsoft의 시스템 복잡도 분류

| 구분                                                                        | 구성 및 동작                                                                  | 적용 사례                                        | 고려 사항                                                                        |
| --------------------------------------------------------------------------- | ----------------------------------------------------------------------------- | ------------------------------------------------ | -------------------------------------------------------------------------------- |
| **Level 1. 직접 모델 호출** (Direct Model Call)                       | 프롬프트를 전달하고 답변을 받는다. 별도의 에이전트 로직이나 외부 도구가 없다. | 번역, 분류, 이미 제공된 문서 요약                | 가장 단순하다. 한 번의 호출로 요구사항을 충족하면 에이전트가 필요하지 않다.      |
| **Level 2. 도구 기반 단일 에이전트** (Single Agent with Tools)        | 하나의 에이전트가 도구를 선택하고 실행 결과를 보고 다음 행동을 판단한다.      | 주문·데이터 조회, 코딩, 범위가 정해진 기술 조사 | 멀티 에이전트보다 실행 경로를 추적하기 쉽지만 권한·반복·시간 제한이 필요하다.  |
| **Level 3. 멀티 에이전트 오케스트레이션** (Multi-Agent Orchestration) | 여러 전문 에이전트가 역할을 분담하고, 작업 및 결과를 조정한다.                | 다분야 심층 조사, 복합 업무 자동화               | 역할과 권한을 분리할 수 있는 대신, 조정 비용과 지연이 늘고 장애 지점이 많아진다. |

이 분류는 [Microsoft Azure Architecture Center의 설계 가이드][microsoft]를 정리한 것이다. `Level` 번호는 설명을 위해 붙였으며 국제표준이나 성숙도 등급이 아니다. 첫 번째는 엄밀히 에이전트라기보다 모델 호출 방식이다. 가이드의 권고는 요구사항을 안정적으로 충족하는 가장 낮은 복잡도에서 시작하는 것이다.

### 2.2 멀티 에이전트의 다섯 가지 오케스트레이션 패턴

2.1절이 **시스템을 어떻게 구성할지**에 관한 구분이라면, 이 절은 **여러 에이전트가 어떻게 협업할지**에 관한 구분이다. 아래 그림은 [Microsoft Learn 원본][microsoft]에 연결했다.

#### 순차 실행 (Sequential Orchestration)

![앞 단계의 결과가 다음 에이전트로 전달되는 순차 실행](https://learn.microsoft.com/ko-kr/azure/architecture/ai-ml/guide/_images/sequential-pattern.svg)

사전에 정한 순서대로 에이전트를 실행하고, 앞 단계의 결과를 다음 단계에 전달한다. 문서 초안 작성 → 검토 → 수정처럼 단계 간 의존성이 명확할 때 적합하다. 흐름을 예측하기 쉽지만 앞 단계의 오류나 지연이 뒤 단계에 영향을 준다.

#### 병렬 실행 (Concurrent Orchestration)

![여러 에이전트의 독립 결과를 취합하는 병렬 실행](https://learn.microsoft.com/ko-kr/azure/architecture/ai-ml/guide/_images/concurrent-pattern.svg)

여러 에이전트가 동일한 요청을 독립적으로 검토하거나, 독립적인 하위 작업을 동시에 수행한다. 예를 들어 기술·시장·경쟁사 분석을 나눠 수행하고 결과를 종합할 수 있다. 처리 시간을 줄일 수 있지만 결과 충돌이나 중복 작업을 처리해야 한다. 담당자 선택이 동적일 수 있어도, 작업 계획을 지속적으로 갱신하는 관리 루프가 이 패턴의 필수 요소는 아니다.

#### 그룹 대화 (Group Chat Orchestration)

![공유 대화 공간에서 의견을 교환하는 그룹 대화](https://learn.microsoft.com/ko-kr/azure/architecture/ai-ml/guide/_images/group-chat-pattern.svg)

공유 대화 공간에서 서로의 의견을 보고 반론·보완 의견을 낸다. 토론 진행 관리자나 참여 규칙이 발언 순서와 종료 조건을 관리할 수 있으며, 사람이 진행이나 판단에 개입할 수도 있다. 전문가 검토나 다각도 의사결정에 적합하지만, 토론을 반복할수록 모델 호출 비용과 시간이 늘어난다.

#### 업무 이관 (Handoff Orchestration)

![현재 에이전트가 전문 에이전트에게 제어권을 넘기는 업무 이관](https://learn.microsoft.com/ko-kr/azure/architecture/ai-ml/guide/_images/handoff-pattern.svg)

현재 에이전트가 처리 도중 다른 전문 에이전트가 적합하다고 판단하면 업무의 제어권을 넘긴다. 예를 들어 일반 고객 상담 중 환불 요구가 확인되면 환불 담당으로 이관한다. 처리 전에 담당을 확정하기 어려운 사례에 적합하지만, 잘못된 이관이나 두 에이전트 사이의 반복 이관을 방지해야 한다.

#### 동적 계획 및 조정 (Magentic Orchestration)

![관리 에이전트가 작업과 진행 상태를 기록하며 계획을 갱신하는 동적 조정](https://learn.microsoft.com/ko-kr/azure/architecture/ai-ml/guide/_images/magentic-pattern.svg)

관리 에이전트가 목표에 맞춰 작업 계획을 세우고 전문 에이전트를 선택한다. 작업 원장에 계획과 진행 상황을 유지하며, 중간 결과를 보고 새 작업을 추가하거나 순서를 조정하고 목표 달성 여부를 평가한다. 해결 순서를 미리 정하기 어려운 조사에 적합한 반면, 반복적인 계획 변경과 완료 판단을 제어해야 한다.

병렬과 Magentic의 핵심 차이는 담당자를 고정하는지 여부가 아니다. **병렬은 독립 작업을 동시에 수행하는 방식이고, Magentic은 진행 상황을 보고 계획 자체를 반복 갱신하는 방식이다.** 따라서 하나의 시스템에서 Magentic 방식으로 다음 작업을 정하면서 일부 조사를 병렬로 실행할 수도 있다.

## 3. 실습: Spring AI 기반 Research Agent

### 3.1 목적과 구성

[Research Agent 실습 프로젝트][project]는 기술 조사 요청을 받아 웹 문서와 GitHub 저장소를 조회하고, 출처를 포함한 한국어 Markdown 보고서를 반환한다. Java 21, Spring Boot, Spring AI를 사용한다. OpenAI API 대신 로컬 모델을 쓰기 위해 `feature/local-llm` 브랜치의 `local-llm` 프로필에서는 OpenAI 호환 API를 제공하는 vLLM의 `inkling-2-mini`에 연결한다. 모델 접속 설정만 바꾸고 기존 도구와 에이전트 루프는 그대로 사용한다.

### 3.2 1장의 구성 요소와 구현 파일의 대응

1.2절에서 정리한 구성 요소가 이 프로젝트에서 담당하는 역할은 다음과 같다.

| 1.2절의 구성 요소                 | 구현 파일 및 프레임워크                                                                                                                                                                        | 이 프로젝트에서 하는 일                                                                                                                                                                                                                     |
| --------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **모델과 실행 지침**        | [application-local-llm.yml][local-profile], [research-agent-system.st][system-prompt], [ResearchAgent.java][agent]                                                                             | 프로필에서 모델과 접속 주소를 정한다. 시스템 지침은 공식 자료 우선 조회, 조회한 출처 인용, 한국어 Markdown 작성 규칙 등을 전달한다. `ResearchAgent`가 이 지침을 사용자 질문 및 실행별 도구와 함께 `ChatClient`에 넘긴다.                |
| **도구 호출(Tool Calling)** | [ResearchTools.java][tools], [ResearchToolsFactory.java][tool-factory], [GitHubService.java][github-service], [TavilyWebSearchService.java][tavily-service], [WebPageReader.java][page-reader] | 팩토리가 요청별 도구 객체를 만들고, `@Tool` 메서드가 웹 검색·웹 문서 읽기·GitHub 검색·파일 읽기의 이름과 인자를 정의한다. 모델이 이름과 인자를 선택하면 Java가 해당 메서드와 조회 서비스를 실행한다.                                   |
| **실행 루프와 상태**        | [ResearchAgent.java][agent], [ResearchRunState.java][run-state], Spring AI의 `ToolCallingAdvisor`                                                                                            | `ResearchAgent`는 실행 ID와 요청별 상태를 만든다. `ToolCallingAdvisor`가 모델 응답의 도구 호출을 처리하고 그 결과를 다음 모델 호출의 대화에 포함한다. `ResearchRunState`는 조회 출처, 도구 실행 이력과 호출 횟수를 요청별로 기록한다. |
| **가드레일과 관측**         | [AgentGuardAdvisor.java][guard], [ResearchRunState.java][run-state], [UrlSafetyValidator.java][url-safety], [application.yml][app-config]                                                      | 가드가 모델 호출 전 시간·횟수 한도를 확인하고, 호출 후 사용량을 기록한다. 도구도 외부 서비스 호출 전에 실행 예산을 확인한다. 웹 문서 읽기는 공개 URL만 허용한다. 응답의 `toolTrace`와 `metrics`로 실행 내역을 확인할 수 있다.          |
| **트리거**                  | [ResearchController.java][controller], [ResearchRequest.java][request]                                                                                                                         | `POST /api/research`에서 `query`를 받아 검증한 다음 조사를 시작한다. 이 실습에서 자동화되는 것은 요청 이후의 도구 선택과 반복 실행이며, 예약이나 웹훅이 조사를 시작하는 구조는 아니다.                                                  |

조사가 끝나면 [ReportService.java][report-service]가 모델 응답에 실제 조회한 출처를 덧붙이고, 조회 기록이 없는 인용 URL을 별도로 표시한다. [ResearchResponse.java][response]에 응답을 담고 [ResearchRunRepository.java][repository]에 최근 결과를 메모리로 저장한다. 이 저장소는 `GET /api/research/{runId}` 재조회용이며, 다음 조사 요청에 이전 결과를 자동으로 전달하는 장기 메모리는 아니다.

이 구조는 2.1절의 **Level 2: 도구 기반 단일 에이전트**에 해당한다. 요청과 중간 결과에 따라 모델이 다음 도구를 고르지만, 도구나 후처리 서비스가 독립적으로 조사 방향을 결정하지는 않는다. 즉 실행을 제어하는 Java 코드와 여러 도구가 있어도, 조사 판단을 내리는 에이전트는 하나다.

### 3.3 사용자 요청 처리 시나리오

다음은 사용자가 “Spring AI와 LangChain4j를 비교하고, Java 기반 AI 에이전트 개발에 어떤 것이 적합한지 출처와 함께 정리해 줘.”라고 요청한 경우다. 로컬 모델 `inkling-2-mini`로 실행한 결과의 `toolTrace`와 `metrics`를 기준으로 작성했다. 결과는 `COMPLETED`였고, 모델 호출 5회, 도구 호출 8회, 약 177초가 걸렸다. 같은 질문이라도 모델이 고르는 도구와 순서는 실행할 때마다 달라질 수 있다.

![사용자 요청을 받은 Java 애플리케이션이 Spring AI를 통해 로컬 모델을 호출하고, 모델이 요청한 검색·조회 도구를 Tavily, GitHub API, 문서 사이트에 실행해 결과를 돌려주는 과정을 반복한 뒤 보고서를 응답하는 흐름과 실제 도구 호출 8건의 순서](./ai_agent_request_flow.svg)

*그림 1. Spring AI·LangChain4j 비교 요청의 처리 순서. 위쪽은 처리 흐름, 아래쪽 표는 이번 실행의 실제 도구 호출 순서다.*

1. **요청 접수:** `ResearchController`가 `POST /api/research`로 들어온 `query`를 검증한다. `ResearchAgent`가 `runId`와 `ResearchRunState`를 만들고 조사 작업을 시작한다. 이 API는 동기 방식이므로 사용자는 `runId`를 먼저 받지 않고 최종 응답을 기다린다.
2. **후보 탐색 (그림의 1–3):** `ResearchAgent`가 질문, 시스템 지침, 도구 4종을 `ChatClient`에 전달한다. 모델은 답변 대신 도구 호출을 반환한다. 이번 실행에서는 `searchWeb`으로 `Spring AI vs LangChain4j comparison`을 검색했다. 이 요청은 `TavilyWebSearchService`가 Tavily Search API로 보낸다. 이어서 `searchGitHub`로 `spring-ai`, `langchain4j` 저장소를 검색했다. 검색 결과는 제목·URL·요약으로 이루어진 후보 목록이므로 보고서의 출처로 기록하지 않는다.
3. **원문 확인 (그림의 4–7):** 모델은 후보 중 공식 자료를 골라 원문을 읽었다. `readGitHubFile`로 두 저장소의 `README.md`를 GitHub Contents API에서 가져왔다. `readWebPage`로는 Spring AI와 LangChain4j의 Agents 문서를 읽었다. 웹 문서는 Tavily를 거치지 않고 `WebPageReader`가 해당 사이트에 직접 HTTP 요청을 보낸다. 본문이 8,000자를 넘으면 잘라서 전달하며, LangChain4j 문서가 이에 해당했다. 조회에 성공할 때마다 `ResearchTools`가 URL을 `ResearchRunState`의 출처 목록에 기록한다.
4. **보충 검색과 종료 (그림의 8):** 모델은 Spring AI 2.0 GA 시점을 확인하기 위해 `searchWeb`을 한 번 더 호출했다. 이후 다섯 번째 모델 호출에서 도구를 요청하지 않고 보고서를 작성해 루프가 끝났다. 모델 호출 5회 중 앞의 4회는 도구 요청이고 마지막 1회는 최종 답변이다. 도구 호출이 8회이므로 적어도 한 번은 여러 도구를 한꺼번에 요청했다. 다만 어떤 도구가 몇 번째 모델 호출에서 요청됐는지는 `toolTrace`에 기록되지 않는다.
5. **후처리와 응답:** `ReportService`가 실제로 조회한 출처 4건을 보고서 끝에 덧붙인다. 출처는 GitHub README 2건과 공식 문서 2건이다. 모델이 원문을 조회하지 않고 인용한 URL 9건은 ‘조회 기록이 없는 인용 URL’로 분리한다. 여기에는 저장소 메인 페이지와 블로그 글 등이 포함됐다. `ResearchAgent`가 `reportMarkdown`, `sources`, `toolTrace`, `metrics` 등을 응답 객체에 담아 메모리에 저장한다. `ResearchController`가 이 객체를 반환하면 Spring이 JSON으로 변환해 처음 보낸 요청에 응답한다.

## 참고 자료

- [Microsoft Azure Architecture Center: AI 에이전트 오케스트레이션 패턴][microsoft]
- [Spring AI Reference: Building Effective Agents][spring]
- [Research Agent: 구현 및 실행 방법][project]

[microsoft]: https://learn.microsoft.com/ko-kr/azure/architecture/ai-ml/guide/ai-agent-design-patterns
[spring]: https://docs.spring.io/spring-ai/reference/api/effective-agents.html
[project]: https://github.com/leeggmin/research-agent/tree/feature/local-llm
