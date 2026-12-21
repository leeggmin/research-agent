# Spring AI vs. LangChain4j — Java 에이전트 개발 기능 비교 (2026-12-17 기준)

## 한눈에 요약

| 관점 | Spring AI | LangChain4j |
|---|---|---|
| 설계 철학 | Spring 생태계 우선, Spring Boot/Spring 도메인 중심 설계 | Plain Java 우선 + 명시적 프레임워크 통합(Spring Boot 포함) |
| 도구 호출 | `ChatClient` + `ToolCallingAdvisor`(고수준), `ChatModel` 직접 호출(저수준), Tool Search Tool(도구 수 대량 축소) | AI Service(인터페이스 기반, `@Tool` 메서드) → `ChatModel` 저수준 직접 제어까지 한 단계씩 통합 |
| 에이전트 패턴 | Tool calling을 기반으로 에이전트적 흐름을 구성 | AI Service 단독(간단한 에이전트) / Workflow(순서·조건·병렬 등, langchain4j-agentic) / Supervisor(모델이 다음 에이전트 결정) |
| MCP | 공식 Reference에 MCP 가이드 및 "Getting Started with MCP" 문서 제공 | 공식 문서에서 MCP 클라이언트 연동(MCP 서버와 도구 제공/실행) 및 MCP 서버 작성 가이드("Building a Java MCP server") 제공 |
| Spring Boot 통합 | Spring 프레임워크 자체 프로젝트로서 부트 중심 설계(Spring AI 2.1.0 stable) | Spring Boot Starter 제공(Quarkus, Helidon, Micronaut, Jakarta EE 등도 지원) |
| 운영 관점 | 대규모 도구 세트용 Tool Search Tool 및 session-ID semantics 문서화 | 운영에서 실행하는 방법과 의존성 선택을 공식 문서가 명시적으로 안내("how to run agents in production") |

**용어 설명**: Spring AI는 Spring 프레임워크 공식 프로젝트로, Spring Boot 생태계 안에서 LLM 기능을 제공하는 라이브러리입니다. LangChain4j는 프레임워크 독립적인 Java 라이브러리로, Plain Java를 기본 모델로 하되 Spring Boot·Quarkus·Helidon·Micronaut·Jakarta EE 등에 공식 통합을 제공합니다.

---

## 1. 도구 호출 (Tool Calling)

### Spring AI
공식 Reference 문서는 도구 호출을 **에이전트형(agentic) AI 시스템의 핵심 구성 요소**로 명시하고 있습니다. 두 가지 진입 경로를 제공합니다.
- **고수준**: `ChatClient` + `ToolCallingAdvisor`로 도구 호출을 자동화하여 개발자 코드의 부담을 낮춤
- **저수준**: `ChatClient`/`ToolCallingAdvisor` 없이 `ChatModel`을 직접 구동하여 메시지 흐름, 파라미터, 응답을 총괄 제어

대량 도구 상황(hundreds of tools)에 대해서는 **Tool Search Tool**로 인덱싱 전략·session-ID semantics·tuning 옵션을 문서화하여 도구가 수백 개로 늘어나는 구조를 고려합니다.

**출처**: [Spring AI Tool Calling 레퍼런스](https://docs.spring.io/spring-ai/reference/2.1-SNAPSHOT/tools/index.html)

### LangChain4j
"When to Use What" 문서의 구조에 따르면:
- **AI Service**: Java 인터페이스를 선언하고 `@Tool` 메서드가 붙은 클래스를 제공한 뒤 `AiServices.builder()`로 조립합니다. AI Service에 도구를 붙이면 그 자체가 **간단한 에이전트**가 됩니다 — 모델이 도구 호출을 스스로 반복 결정하고 답변까지 진행합니다.
- AI Service는 `ChatModel`을 호출하는 **중간 계층**으로, 워크플로우/서바이저 등 상위 에이전트 패턴과도 조합이 가능합니다.
- **저수준 API**: `ChatModel`, 메시지(System/User), ChatMemory 등을 수동으로 조합하여 메시지를 보내고 응답을 직접 처리합니다.

**출처**: [LangChain4j — When to use what](https://docs.langchain4j.dev/when-to-use-what/) · [LangChain4j — AI Agents in Java](https://docs.langchain4j.dev/tutorials/ai-agents-in-java/)

**차이 정리**
- Spring AI는 "스프링 성숙도 높은 통합 + Advisor 기반 도구 호출"이 강점으로 자리합니다.
- LangChain4j는 "인터페이스만으로 간단한 에이전트를 만들되, 제어가 필요하면 저수준까지 스케일링"되는 계층 구조가 강점입니다.

---

## 2. MCP (Model Context Protocol)

### Spring AI
Spring AI의 2.x Reference(2.0-SNAPSHOT 버전) MCP 문서는 MCP를 **AI 모델이 외부 도구와 리소스와 구조화된 방식으로 상호작용하도록 하는 표준 프로토콜**로 정의합니다. 문서 안내는 "Getting Started with MCP 가이드"를 통해 빠른 온보딩을 제공합니다. 2.0-SNAPSHOT 문서는 해당 버전이 stable이 아니며 최신 안정 버전은 **Spring AI 2.1.0**임을 명시합니다.

**출처**: [MCP :: Spring AI Reference](https://docs.spring.io/spring-ai/reference/2.0-SNAPSHOT/api/mcp/mcp-overview.html), [MCP :: Spring AI Reference (원문)](https://docs.spring.io/spring-ai/reference/api/mcp/mcp-overview.html)

### LangChain4j
LangChain4j 공식 문서는 MCP를 통해 **MCP 규격 서버와 통신하여 도구를 제공·실행**할 수 있다고 명시합니다. 문서는 MCP가 정의하는 두 가지 전송 방식을 포함하고 있으며, **MCP 서버도 Java로 작성**할 수 있도록 "Building a Java MCP server" 가이드를 제공합니다.

**출처**: [Java MCP Client :: LangChain4j 문서](https://docs.langchain4j.dev/tutorials/mcp/)

**차이 정리**
- 두 라이브러리 모두 공식 문서 상 MCP 지원을 공개하고 있으며, 둘 다 MCP 서버와의 연동을 중심으로 합니다.
- Spring AI 측은 공식 Reference가 MCP 통합을 설명(클라이언트 중심, "Getting Started" 가이드 존재)하고 있고, LangChain4j 측은 클라이언트뿐만 아니라 **Java MCP 서버 작성 가이드**까지 노출되어 웹에서 두 방향(클라이언트·서버)을 더 명시적으로 기술하고 있습니다.
- ⚠️ 두 라이브러리의 MCP 서버-측 구성 방식, 공식 지원 이벤트 및 릴리스 주기는 공식 문서에서 **완전히 확인하지 못했습니다** — 아래 "미확인 항목" 참조.

---

## 3. Spring Boot / Spring 통합

### Spring AI
Spring AI는 Spring 프레임워크의 공식 프로젝트이며, Spring 에코시스템(Spring Boot, Spring Web MVC 등) 안에서 동작하도록 설계되었습니다. 공식 문서(docs.spring.io/spring-ai)는 현재 latest stable이 **Spring AI 2.1.0**임을 명시하고 있습니다(2.0-SNAPSHOT/2.1-SNAPSHOT는 개발 중).

**출처**: [Spring AI 2.1-SNAPSHOT Tool Calling 문서](https://docs.spring.io/spring-ai/reference/2.1-SNAPSHOT/tools/index.html) · [MCP Reference](https://docs.spring.io/spring-ai/reference/2.0-SNAPSHOT/api/mcp/mcp-overview.html)

### LangChain4j
LangChain4j는 Java 라이브러리 중심으로, Plain Java 기반으로 모델/AI Service/Tool을 빌더 패턴으로 구성하면서, 화면의 프레임워크에 맞춰 **Spring Boot Starter 기반**으로 AI Service를 생성·주입할 수 있게 설계되어 있습니다. 공식 문서는 "Spring Boot: the Spring Boot starters"로 명시하고, Quarkus(확장), Helidon(통합), Micronaut(통합), Jakarta EE(CDI 통합)도 같은 계층으로 제공합니다.

**출처**: [LangChain4j — When to use what (프레임워크 통합)](https://docs.langchain4j.dev/when-to-use-what/)

**차이 정리**
- Spring AI는 Spring Boot·Spring 프로젝트 자체이므로 Spring 프로젝트 안에서 자연스러운 의존성이 가장 강합니다.
- LangChain4j는 Spring 통합도 갖추었지만 Spring 전용은 아니며, Quarkus·Micronaut 등 Spring Boot 이외 생태계에서 동일한 개념(AI Services, tools, chat memory, RAG, agents)을 유지하면서 동작합니다.

---

## 4. 운영 관점

| 관점 | Spring AI | LangChain4j |
|---|---|---|
| 에이전트 패턴 선택 | Tool calling을 중심으로 에이전트적 흐름을 구성(대량 도구용 Tool Search Tool 문서화) | 공식 문서가 명시적으로 "run agents in production" 방법과 의존성 선택을 안내 |
| 처리 예측 가능성 | 미확인(문서 중 구체 패턴은 확인하지 못함) | Workflow(단계가 알려진 작업, 테스트·예측 가능, 단계별 model calls 최소화) vs Supervisor(흐름을 모델이 결정, 예측 불가·모델 호출 증가) 구분 제공 |
| 스케일 | Tool Search Tool(도구 수 대량 증가 시 세션-ID semantics 포함한 인덱싱/튜닝) | AI Service를 기본으로, 복잡도에 따라 Workflow/Supervisor로 계층 분리 |
| 대규모 RAG | Spring AI는 공식 문서 확인 범위 밖(미확인) | Easy RAG(프로토타입/초기 시도) / 커스텀 파이프라인(임베딩 모델·저장소 선택) / Advanced RAG(쿼리 변환, 라우팅, 재정렬) |
| 테스트 친화성 | 미확인 | Workflow는 "predictable... easy to test"를 명시 |

**출처**: [LangChain4j — AI Agents in Java](https://docs.langchain4j.dev/tutorials/ai-agents-in-java/) · [LangChain4j — When to use what](https://docs.langchain4j.dev/when-to-use-what/) · [Spring AI Tool Calling](https://docs.spring.io/spring-ai/reference/2.1-SNAPSHOT/tools/index.html)

---

## 5. 어떤 상황에 무엇이 적합한가?

### Spring AI를 선택하는 경우
- **Spring Boot/Spring 생태계 안で LLM 기능을 밀어 넣고 싶다**
  - Spring 프로젝트 자체 프로젝트, 부트 중심 설계, 최신 안정 버전이 2.1.0으로 명시됨
  - 대량 도구 세트를 위한 Tool Search Tool로 스케일을 문서화
- **도구 호출 자동화·advisor 기반 흐름**을 선호 → `ChatClient` + `ToolCallingAdvisor`로 간편하게
- 제어가 필요하면 `ChatModel` 직접 구동

### LangChain4j를 선택하는 경우
- **Plain Java/비-Spring 스택**에서도 LLM 기능을 쓰고 싶거나, Spring Boot·Quarkus·Helidon·Micronaut·Jakarta EE 중 통합을 선택
- **인터페이스 기반 AI Service로 빠르게 에이전트를 만들고 싶다**
  - `@Tool` 메서드로 간단한 에이전트를 인터페이스만으로 구성("A simple agent is already a model that decides which tools to call, in a loop")
- **단계가 알려진 워크플로우**를 원하고, 테스트 가능성과 예측 가능성이 중요하다 → Workflow 스타일(sequence, loop, parallel, conditional)
- **흐름을 미리 정할 수 없고 모델이 다음 에이전트를 결정**해야 하는 경우 → Supervisor 에이전트(단, 모델 호출이 늘고 예측/테스트가 어려워짐)
- **복잡도 계층화**: 단순 작업은 AI Service, 한국식 워크플로우/슈퍼바이저는 langchain4j-agentic, 세부 제어가 필요하면 low-level ChatModel API
- **RAG를 프로토타입에서 고급 파이프라인으로 올리고 싶다**

### 공통적으로
- **MCP가 필요한 경우**: 양쪽 모두 공식 문서로 지원
- Spring Boot를 사용하면서 가장 자연스러운 Spring 통합이 필요하면 **Spring AI**가 더 적합
- 프레임워크 독립성과 세밀한 계층(AI Service → Workflow/Supervisor → low-level)이 필요하면 **LangChain4j** 적합

---

## 6. 확인하지 못한 항목 (가장 투명하게 표시)

- Spring AI에는 Spring AI MCP 서버 측 구성이 공식 문서에서 어느 정도 제공되는지, 및 릴리스 주기는 확인하지 못했습니다(Getting Started with MCP 가이드의 정확한 내용은 2.0 문서 확인 범위 밖)
- Spring AI의 에이전트 워크플로우/슈퍼바이저 패턴, 관측성(Actuator/Micrometer tracing), Spring Boot 자동구성의 구체 세부사항은 공식 문서에서 직접 확인하지 못했습니다
- Spring AI의 구체 버전 번호(2.1.0 stable은 문서에 명시됨)는 확인됐지만, 특정 2.0 vs 2.1 기능 비교는 확인하지 못했습니다
- LangChain4j의 구체 버전 번호와 코어 모듈 구성(langchain4j-agentic 외 추가 모듈)은 확인하지 못했습니다
- Java 에이전트 vs 비-Java 외부 모듈 간 비교는 요청 범위를 벗어나 확인하지 않았습니다
- 외부 블로그(javacodegeeks 등)는 공식 출처로 간주하지 않고 제외했습니다

---

## 출처 (ReadWebPage 원문 조회 시점: 2026-12-17)

| # | 설명 | URL |
|---|---|---|
| 1 | LangChain4j — Java LLM library 개요 | https://docs.langchain4j.dev/ |
| 2 | LangChain4j — When to use what (AI Service/Agents/RAG/frameworks) | https://docs.langchain4j.dev/when-to-use-what/ |
| 3 | LangChain4j — AI Agents in Java (overview) | https://docs.langchain4j.dev/tutorials/ai-agents-in-java/ |
| 4 | LangChain4j — Java MCP Client 문서 | https://docs.langchain4j.dev/tutorials/mcp/ |
| 5 | LangChain4j — GitHub 공식 저장소 | https://github.com/langchain4j/langchain4j |
| 6 | Spring AI — Tool Calling Reference (2.1-SNAPSHOT) | https://docs.spring.io/spring-ai/reference/2.1-SNAPSHOT/tools/index.html |
| 7 | Spring AI — MCP Reference (2.0-SNAPSHOT / api/mcp) | https://docs.spring.io/spring-ai/reference/2.0-SNAPSHOT/api/mcp/mcp-overview.html |
| 8 | Spring AI — MCP Reference (원문) | https://docs.spring.io/spring-ai/reference/api/mcp/mcp-overview.html |

---

**최종 요약**: 도구 호출과 MCP는 **양쪽 라이브러리가 모두 정식으로 지원**합니다. Spring AI는 **Spring Boot 중심의 Spring 통합**에서 에코시스템 자연스러움과 대량 도구용 Tool Search Tool이 강점이고, LangChain4j는 **Plain Java·프레임워크 독립성·계층화된 에이전트 패턴(AI Service → Workflow → Supervisor → low-level API)·RAG 단계별 구조**가 강점입니다. Spring Boot 중심 팀이면 Spring AI, 프레임워크 유연성과 상세한 에이전트/워크플로우 컨트롤을 원하면 LangChain4j가 더 적합합니다.

---

## 실제 조회한 출처 (자동 기록)

- Model Context Protocol (MCP) :: Spring AI Reference — https://docs.spring.io/spring-ai/reference/api/mcp/mcp-overview.html (WEB_PAGE, 2026-12-17T00:11:26.060811600Z)
- AI Agents in Java | LangChain4j — https://docs.langchain4j.dev/tutorials/ai-agents-in-java/ (WEB_PAGE, 2026-12-17T00:11:26.623591600Z)
- Java MCP Client: Model Context Protocol (MCP) | LangChain4j — https://docs.langchain4j.dev/tutorials/mcp/ (WEB_PAGE, 2026-12-17T00:11:52.451185300Z)
- Model Context Protocol (MCP) :: Spring AI Reference — https://docs.spring.io/spring-ai/reference/2.0-SNAPSHOT/api/mcp/mcp-overview.html (WEB_PAGE, 2026-12-17T00:11:52.663998500Z)
- Tool Calling :: Spring AI Reference — https://docs.spring.io/spring-ai/reference/2.1-SNAPSHOT/tools/index.html (WEB_PAGE, 2026-12-17T00:12:03.341017500Z)
- langchain4j/langchain4j/README.md — https://github.com/langchain4j/langchain4j/blob/HEAD/README.md (GITHUB_FILE, 2026-12-17T00:12:03.652051100Z)
- When to Use What | LangChain4j — https://docs.langchain4j.dev/when-to-use-what/ (WEB_PAGE, 2026-12-17T00:12:15.089774900Z)

### 조회 기록이 없는 인용 URL

아래 URL은 보고서에 인용되었지만 에이전트가 원문을 조회하지 않았습니다. 내용을 직접 확인하세요.

- https://docs.langchain4j.dev/
- https://github.com/langchain4j/langchain4j

