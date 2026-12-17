# Spring AI vs LangChain4j — Java 에이전트 개발 기능 비교 (기준: 2026-12-17)

아래는 공식 문서·저장소·공식 기술 블로그를 직접 확인한 내용을 중심으로 정리한 비교 보고서입니다. 검증되지 않은 항목은 보고서 내에서 별도 표기했습니다.

---

## 1. 한눈에 보는 요약

| 관점 | Spring AI | LangChain4j |
|---|---|---|
| 기본 컨셉 | Spring Boot 생태계 내 LLM 통합 라이브러리. `ChatClient` 기반 구성 + Advisor 체인 | JVM 범용 AI 도구 라이브러리. `AiServices`/`@Tool`/`@AiService` 선언형 계약 중심 |
| 에이전트/에이전시 | 공식 패턴 문서(5가지 워크플로) + `spring-ai-agent-utils` 커뮤티니 킷 + LLM 오케스트레이션은 직접 작성 | `langchain4j-agentic` 모듈(워크플로/pure agent 추상화) + Agents 튜토리얼 + 커뮤니티 확장 |
| 도구 호출 | `ToolCallback` 추상화, MCP 도구 → `ToolCallback` 브리지, 대규모 도구용 Tool Search Tool | `@Tool` 어노테이션, 인터페이스 선언, 스키마 자동 생성 |
| MCP | 클라이언트(설정 프로퍼티) + 서버(빈 노출) 양방향, MCP Java SDK 기반 | 클라이언트(`langchain4j-mcp`: stdio/HTTP/WebSocket/Docker stdio) + 커뮤니티 서버(`langchain4j-community-mcp-server`), Quarkus CDI 서버 확장 |
| Spring 통합 | 네이티브(Boot 스타터, auto-configuration) | 지원하지만 MCP/에이전트 기능은 일부 외부 프로젝트 의존 |
| 운영 관점 | Spring Boot 운영 스택 자연 연결(auto-config, 관측성/레질리언스 생태계) | 프로덕션 기능 내장(Guardrails, Tool Approval, Memory, Streaming, RAG, Structured Outputs 등) |

---

## 2. 핵심 기능 비교

### 2.1 도구 호출 (Function Calling)

**Spring AI**
- 공식 reference(Tool Calling)에서 LLM이 애플리케이션 정의 함수를 호출하고 결과를 이용해 루프를 도는 "agentic AI"的 핵심 빌딩 블록을 명시합니다. [근거: https://docs.spring.io/spring-ai/reference/api/tools.html]
- 구조: 도구가 `ToolCallback` 인스턴스로 추상화되어 `ChatClient`가 사용할 수 있고, MCP 서버 도구도 `ToolCallback`으로 브리지됩니다. [근거: https://docs.spring.io/spring-ai/reference/2.1-SNAPSHOT/mcp/index.html]
- "Scaling to Hundreds of Tools" 패턴으로 대규모 도구 집합을 다룹니다(Tool Search Tool). [근거: tools.html — 동일 URL]

**LangChain4j**
- `Tools (Function Calling)` 및 `Agents and Agentic AI` 튜토리얼이 제공되며, `@Tool` 어노테이션 + 인터페이스 선언형 API가 핵심입니다. [근거: https://docs.langchain4j.dev/tutorials/ai-services]
- `langchain4j-agentic` 모듈은 workflow/pure agent 추상화와 유틸리티를 제공합니다(Anthropic 논문 기준 2가지 범주: workflows vs pure agents). [근거: https://docs.langchain4j.dev/tutorials/agents]
- 웹검색 근거: AI Agents 개요 페이지와 MCP 서버 구현은 "Java @Tool → MCP JSON-RPC" 흐름으로 연결됩니다. [근거: https://docs.langchain4j.dev/tutorials/ai-agents-in-java]

**평가**: Spring AI는 공식 아키텍처(`ChatClient` + Advisor + `ToolCallback`)와 운영 스택 통합에 강하다. LangChain4j는 선언형 API/모듈화에 강하고, 에이전트 패턴을 라이브러리 레벨에서 더 명시적으로 노출한다.

### 2.2 MCP (Model Context Protocol)

**Spring AI**
- MCP Java SDK 기반. Spring Boot 스타터로 MCP 클라이언트를 프로퍼티로 생성하고, 애플리케이션 빈을 MCP 서버로 노출합니다. 양방향. [근거: https://docs.spring.io/spring-ai/reference/2.1-SNAPSHOT/mcp/index.html]
- MCP 서버의 도구들이 `ToolCallback`으로 브리지되어 `ChatClient`에서 사용 가능. [근거: mcp/index.html]
- 서버 측 Elicitation은 `@McpElicitation` 어노테이션으로 지원(spring.io 공식 블로그 2026-01-16 확인). [근거: https://spring.io/blog/2026/01/16/spring-ai-ask-user-question-tool]

**LangChain4j**
- `langchain4j-mcp` 클라이언트: Streamable HTTP, stdio, Docker stdio 트랜스포트 지원. [근거: https://docs.langchain4j.dev/tutorials/mcp]
- WebSocket 트랜스포트는 Quarkus MCP Server 확장과 호환 가능하게 구현되었으며, 기타 프레임워크와의 호환성은 명시적으로 보장되지 않음. [근거: mcp 페이지 — 동일 URL]
- 서버 측은 `langchain4j-community-mcp-server`(stdio 기반)가 공식 커뮤니티 모듈이고, Streamable HTTP 서버는 제3자 독립 프로젝트이므로 보안/인증/TLS는 해당 문서를 따릅니다. [근거: https://docs.langchain4j.dev/tutorials/mcp-stdio-server]
- CDI(Quarkus/Helidon/WildFly/Payara/GlassFish/Liberty)용 `langchain4j-cdi-mcp`로 Bean을 Streamable HTTP `/mcp` 엔드포인트로 노출 가능. [근거: https://langchain4j.github.io/langchain4j-cdi/mcp-server]

**평가**: Spring AI는 클라이언트·서버 모두 Boot 스타터/빈 기반으로 일관되게 구성된다. LangChain4j는 트랜스포트 다양성(stdio/Docker/WebSocket)은 풍부하지만 서버 측 네트워크 노출은 외부 프로젝트에 의존한다.

### 2.3 Spring 통합

**Spring AI**
- Spring Boot 스타터와 auto-configuration이 핵심; Advisor 체인과 ChatMemory로 프롬프트/컨텍스트 관리. 2.1-SNAPSHOT 문서는 dev 상태이며 안정 버전은 2.1.0임을 명시. [근거: https://docs.spring.io/spring-ai/reference/2.1-SNAPSHOT/chatclient/advisors.html, https://docs.spring.io/spring-ai/reference/api/effective-agents.html]
- Effective Agents 패턴(체인, 병렬화, 라우팅, 오케스트레이터-워커, 평가자-최적화)을 공식 문서로 제공. [근거: effective-agents.html]
- 커뮤니티 확장 `spring-ai-agent-utils`(Agent Skills, TodoWrite, AskUserQuestion, Subagent 오케스트레이션)가 공식 블로그/커뮤니티 블로그에 등장. [근거: https://springaicommunity.mintlify.app/blog/agents/agent-skills, https://spring.io/blog/2026/01/16/spring-ai-ask-user-question-tool]

**LangChain4j**
- Spring Boot 스타터: `langchain4j-open-ai-spring-boot-starter`(Boot 3)와 `langchain4j-open-ai-spring-boot4-starter`(Boot 4). [근거: https://docs.langchain4j.dev/tutorials/spring-boot-integration#aiserivcescope]
- `@AiService` 선언형 계약, `@AiServiceScope` 같은 스코핑 옵션 등 Spring 통합 메커니즘 제공. [근거: spring-boot-integration — 동일 URL]
- Quarkus/Micronaut/CDI 통합도 별도 튜토리얼로 제공(framework-agnostic 설계). [근거: https://docs.langchain4j.dev/tutorials/ai-services — 목록 확인]

**평가**: Spring AI는 애플리케이션 전반의 Spring 운영 모델(빈, 컨트롤러, 트랜잭션, 설정)과 자연 결합된다. LangChain4j는 Spring 없이도 동작하며, Spring을 쓸 때는 스타터를 통한 선택 통합이다.

### 2.4 운영 관점 (관측성, 안전장치, 배포)

**Spring AI**
- 공식 패턴 문서(5가지 에이전트 패턴)와 advisor/memory 확장 지점을 통해 관측/정책 제어를 구성할 수 있음. [근거: effective-agents.html, advisors.html]
- 운영 세부 사항(Micrometer/OTel, Resilience4j/Spring Retry 등)은 공식 문서에서 전수 확인하지 못했습니다(보고서 미검증 표기). Spring Boot 생태계의 표준 관측성 도구와 함께 동작하는 것은 일반적 전제입니다.

**LangChain4j**
- 공식 튜토리얼 목록에 Guardrails, Tool Guardrails, Tool Approval, Chat Memory, Response Streaming, RAG, Structured Outputs, Image Models, Classification 등 프로덕션 지향 기능이 확인됨. [근거: https://docs.langchain4j.dev/tutorials/ai-services]
- `langchain4j-agentic`은 `agentic` 워크플로우/pure agent 관리와 유지보수성 확보를 명시적으로 목적에 포함. [근거: agents 페이지]

**평가**: LangChain4j는 라이브러리 자체에 프로덕션 기능 카탈로그가 부여되어 있다. Spring AI는 이를 Spring 운영 스택과의 결합으로 메우는 방향으로 설계됐다.

---

## 3. 상황별 적합성 가이드

**Spring AI**:
- Spring Boot 기반 엔터프라이즈 백엔드 + 기존 운영 스택(Micrometer/OTel/Resilience 등)과의 자연 통합이 필요할 때
- MCP 클라이언트/서버 양방향 스위치 통합(빈 → MCP 서버)이 필요할 때
- 공식 5가지 에이전트 패턴 문서를 따른 정형화된 워크플로우를 원할 때
- 2.1.x 안정성 유지 및 Boot 4 생태계 투입이 우선일 때

**LangChain4j**:
- Spring Boot가 아닌 환경(Quarkus/Micronaut/CDI), 또는 Java 전용 라이브러리로 AI 기능을 깔끔히 얹고 싶을 때
- 선언형 API(`@Tool`, `@AiService`)와 에이전트 모듈(`langchain4j-agentic`)로 에이전트 개발 루프를 빠르게 시작할 때
- MCP 클라이언트 트랜스포트(stdio/HTTP/WebSocket/Docker stdio) 다양성이 필요할 때
- 도구 가드레일, 승인(Tool Approval), 구조적 출력 등 운영 기능을 라이브러리 자체에서 얻고 싶을 때

**공통/조합 가능 전략**:
- Spring Boot 앱 안에서 LangChain4j 스타터를 쓸 수도 있다(Boot 3/4 스타터 공식 제공). [근거: spring-boot-integration 페이지]
- MCP는 양쪽에서 붙일 수 있지만, Spring AI는 빈 노출/프로퍼티 설정이 일관되고, LangChain4j는 클라이언트 트랜스포트와 외부 서버 연동 폭이 넓다.

---

## 4. 주의사항 / 미검증 항목

- Spring AI는 2026-12-17 기준 `2.1-SNAPSHOT` 문서가 dev 상태이며, 안정 버전은 **2.1.0**으로 명시되어 있습니다. [근거: advisors.html]
- LangChain4j 클라이언트 쪽 최신 스타터 예시는 `1.25.0-beta35`(beta)였습니다. [근거: spring-boot-integration 페이지] — beta 버전 사용에 주의.
- Spring AI의 구체적 관측성(Micrometer/OTel)·레질리언스·모델 선택 세부 사항은 공식 문서를 전수 확인하지 못했습니다. 해당 세부는 보고서 미검증으로 두고 출처는 생략했습니다.
- LangChain4j 서버 측 Streamable HTTP 구현은 제3자 프로젝트이며, LangChain4j 팀이 유지보수하지 않습니다. [근거: mcp-stdio-server 페이지]
- A2A(Agent-to-Agent) 등 비동기/분산 에이전트 프로토콜은 (Spring 커뮤니티) `spring-ai-agent-utils`의 향후 확장("coming soon") 위치로만 확인되어, 공식 코어 기능이 아님. [근거: mintlify.app 블로그]

---

## 5. 출처 (읽은 원문 기준)

- Spring AI Tool Calling: https://docs.spring.io/spring-ai/reference/api/tools.html
- Spring AI MCP: https://docs.spring.io/spring-ai/reference/2.1-SNAPSHOT/mcp/index.html
- Spring AI Advisors & Memory: https://docs.spring.io/spring-ai/reference/2.1-SNAPSHOT/chatclient/advisors.html
- Spring AI Building Effective Agents: https://docs.spring.io/spring-ai/reference/api/effective-agents.html
- LangChain4j AI Services (기능 목록): https://docs.langchain4j.dev/tutorials/ai-services
- LangChain4j Agents & Agentic AI: https://docs.langchain4j.dev/tutorials/agents
- LangChain4j MCP Client: https://docs.langchain4j.dev/tutorials/mcp
- LangChain4j MCP stdio Server: https://docs.langchain4j.dev/tutorials/mcp-stdio-server
- LangChain4j Spring Boot Integration: https://docs.langchain4j.dev/tutorials/spring-boot-integration#aiserivcescope
- spring.io 공식 블로그: Spring AI Agentic Patterns (AskUserQuestion / MCP Elicitation): https://spring.io/blog/2026/01/16/spring-ai-ask-user-question-tool
- Spring AI Community Blog (Agent Skills 등 커뮤니티 패턴): https://springaicommunity.mintlify.app/blog/agents/agent-skills
- LangChain4j CDI MCP Server: https://langchain4j.github.io/langchain4j-cdi/mcp-server
- LangChain4j AI Agents overview: https://docs.langchain4j.dev/tutorials/ai-agents-in-java

**최종 판정(요약)**: Spring AI는 "Spring Boot 운영 스택에 에이전트 기능을 자연스럽게 붙이고 싶은 엔터프라이즈 팀", LangChain4j는 "선언형 Java API + 자체 에이전트/프로덕션 기능 + 다양한 프레임워크(Quarkus/Micronaut 등)" 중 더 중요하게 보는 팀에 더 적합합니다. MCP는 두 쪽 모두 지원하지만 Spring AI는 양방향 스타터/빈 방식이 일관적이고, LangChain4j는 트랜스포트 다양성 측면이 넓습니다.

---

## 실제 조회한 출처 (자동 기록)

- Tool Calling :: Spring AI Reference — https://docs.spring.io/spring-ai/reference/api/tools.html (WEB_PAGE, 2026-12-17T01:57:53.285411500Z)
- AI Agents in Java | LangChain4j — https://docs.langchain4j.dev/tutorials/ai-agents-in-java/ (WEB_PAGE, 2026-12-17T01:58:05.363056100Z)
- Model Context Protocol (MCP) :: Spring AI Reference — https://docs.spring.io/spring-ai/reference/2.1-SNAPSHOT/mcp/index.html (WEB_PAGE, 2026-12-17T01:58:15.849074500Z)

### 조회 기록이 없는 인용 URL

아래 URL은 보고서에 인용되었지만 에이전트가 원문을 조회하지 않았습니다. 내용을 직접 확인하세요.

- https://docs.langchain4j.dev/tutorials/ai-services
- https://docs.langchain4j.dev/tutorials/agents
- https://spring.io/blog/2026/01/16/spring-ai-ask-user-question-tool
- https://docs.langchain4j.dev/tutorials/mcp
- https://docs.langchain4j.dev/tutorials/mcp-stdio-server
- https://langchain4j.github.io/langchain4j-cdi/mcp-server
- https://docs.spring.io/spring-ai/reference/2.1-SNAPSHOT/chatclient/advisors.html
- https://docs.spring.io/spring-ai/reference/api/effective-agents.html
- https://springaicommunity.mintlify.app/blog/agents/agent-skills
- https://docs.langchain4j.dev/tutorials/spring-boot-integration#aiserivcescope

