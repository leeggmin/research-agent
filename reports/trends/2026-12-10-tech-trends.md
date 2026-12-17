> 생성: 2026-12-10 15:30 (Asia/Seoul) · 상태: COMPLETED · 종료 사유: FINISHED · runId: research-6cd19923-2f33 · 모델 호출 9회 · 도구 호출 12회 · 소요 337초

# 일일 기술 동향 보고서 — 2026-12-10

## 오늘의 요약
- **AI 에이전트 프레임워크**: ServiceNow가 오픈소스 Craft Sharing Protocol을 발표(12/9)했고, 소형 파이썬 프레임워크 JAZ가 등장했으며, Microsoft는 65쪽 분량의 AI 에이전트 안전 규제 프레임워크를 공개(12/9)해 위법 대비 사상법 제정을 촉구했다.
- **Spring AI/Java AI**: Spring이 AI Agent 모듈(Koog 팀 공동 제작)과 스트리밍 라이브러리 Stream Source v0.8.0을 공개(12/8)했고, Spring AI 2.1의 세션 메모리/Event-log 세션 API가 주목받았다.
- **오픈소스 LLM**: vLLM v0.35.0(12/8)과 인증 가능한 작은 모델 Tripwire(4B, 12/9 등장), Nanbeige4.3-3B(12/8)가 최근 주목받는 오픈소스 릴리스다.

---

## 주제별 동향

### 1. AI 에이전트 프레임워크

| 항목 | 발행일 | 근거 |
|---|---|---|
| **ServiceNow Craft Sharing Protocol** | 2026-12-09 | ServiceNow가 개발자 커뮤니티 채널을 통해 오픈소스 프로토콜 발표. 에이전트가 학습한 운영 지식을 구조화해 다른 에이전트/팀이 재사용할 수 있게 하며, AI Agent Fabric/Action Fabric 일부로 공개됨. MCP(모델-도구 연결)와 A2A(에이전트 간 통신)를 보완하는 역할. [Wisevoter 원문](https://wisevoter.com/world/2026/12/09/servicenow-craft-sharing-protocol-ai-agents) |
| **JAZ** — 최소주의 Python 에이전트 프레임워크 | 2026-12-08 등장(아티클 12-09) | jaz-lang.ai에서 공개, 12/8 HN 등재. 초기 관심은 작고(HN 포인트 2) 공개 정보는 희박함. 프로덕션 채택 전 리뷰 권고. [Emergent.sh](https://emergent.sh/news/jaz-minimalist-open-source-python-framework) |
| **Microsoft 65쪽 AI 안전 프레임워크** | 2026-12-09 | "A framework for bold action to protect the public" — 법적 제한, 정부 평가/공시, 종료 메커니즘 필요. 첫 반년 2027년까지 단호한 사상법 제정을 촉구. [Kaer News](https://kaer.news/microsoft-ai-agents-insider-threats?kn_p=1) |
| Laravel Converse + Agent Kit (참고: 조사 창 외) | 발표 2026-12-01 | Laravel 팀이 Converse(Slack/Telegram/GitHub/React·Vue 웹앱 연결, 사람 승인 대기, 큐 처리)와 Agent Kit(AI SDK+MCP+Boost 결합, GitHub/Linear/Playwright MCP 구성·Pest 평가)를 발표. 12/1 발표로 24시간 창 밖. [The Drop Times](https://www.thedroptimes.com/74414/laravel-launches-converse-and-agent-kit-php-ai-agents) |

### 2. Spring AI 및 Java AI 생태계

| 항목 | 발행일 | 근거 |
|---|---|---|
| **Spring AI Agent** (실험 프로젝트) | 2026-12-08 | JetBrains Koog 팀과 공동 제작, `spring-projects-experimental/spring-ai-agent` 에서 인큐베이팅, Spring AI 3.0(2027년 5월 목표)으로 병합 예정. 타입이 있는 `Agent` 추상(`ChatClientAgent`, `ModelGraphAgent`/`GraphAgent`, `A2ARemoteAgent`), `SessionFeature`/`CheckpointFeature` 세션 상태·내구성 체크포인트. [Spring 블로그](https://spring.io/blog/2026/12/08/this-week-in-spring-december-8th-2026), [JavaRubberDuck](https://javarubberduck.com/java/news-2026-12-06-spring) |
| **Spring AI 2.1 Session Memory / Session API** | 2026-12-08 | 세션을 append-only 이벤트 로그로 취급(모델은 프로젝션만 본다). compaction, recall, tool-call history, 재시작 후에도 살아남는 human-in-the-loop. Spring AI 2.1의 핵심 에이전틱 블록. [Spring 블로그](https://spring.io/blog/2026/12/08/this-week-in-spring-december-8th-2026) |
| **Stream Source 라이브러리 v0.8.0** | 2026-12-08 | Loom 친화형 데이터 스트리밍 — Pull 기반 소비 루프(reactive 콜백 대신). SSE, LLM 토큰 스트리밍, MCP 응답에 대응. 1.0은 2027년 5월 예정, Spring AI·MCP Java SDK·Spring Framework 7.2에 향후 채택 예정. [Spring 블로그](https://spring.io/blog/2026/12/08/this-week-in-spring-december-8th-2026) |
| Chainguard Thwart (Project Theseus) | 2026-12-08 언급 | 빌드 타임에 템플릿을 자바로 컴파일해 런타임 SSR 템플릿 주입을 차단하는 Spring 템플릿 엔진. [Spring 블로그](https://spring.io/blog/2026/12/08/this-week-in-spring-december-8th-2026) — 단, 원문(Chainguard 발표 문서)은 별도 확인하지 않음 → 미확인 항목 참조. |

### 3. 오픈소스 LLM

| 항목 | 발행일 | 근거 |
|---|---|---|
| **vLLM v0.35.0** | 2026-12-08 | 571명(193명 첫 기여)·1,709커밋, 24건 보안 수정. HF Transformers 백엔드 최대 확장: Llama·Qwen2 시리즈를 Transformers 백엔드가 네이티브로 서빙(PAIR·vLLM 커널·양자화·LoRA·병렬). Kimi K3.1 Pro(Blackwell/MI355X), DeepSeek-V4.1(A100/H100), Thinking Machines Inkling 2 Small, Tencent HY4/HY4 Flash, Liquid AI LFM3-Omni, MiniCPM5-15B-A2.5B, IBM Granite Docling, NVIDIA Nemotron Shortcut, Nemotron Labs Diffusion 3B/8B, ShieldGemma 2 추가. [Gate News](https://www.gate.com/ja/news/detail/vllm-0350-adds-kimi-k31-pro-deepseek-v41-support-26173885), [Tiwen News](https://tiwen.com/news/en/tech/ai-tripwire-vllm-nanbeige.html) |
| **Tripwire** (Mercity, 4B) | 2026-12-09 등장 | 에이전트 응답이 사업 규칙을 위반하는지 검사하는 4B NLI 모델. 80건 실제 위반 중 Tripwire 67 / Claude Sonnet 5.5 33 / Llama-Guard-3-8B 12. Apache-2.0 LoRA 웨이트, ModernBERT CPU 인코더, CC-BY-4.0 데이터셋, vLLM 레시피, 단일 자체 호스팅 A100 운영, 1% 오양성 상한. [Tiwen News](https://tiwen.com/news/en/tech/ai-tripwire-vllm-nanbeige.html) |
| **Nanbeige4.3-3B** | 2026-12-08 | 분석용 평면 구조, ~3B 비임베딩(4.17B 총)/524,288-토큰 컨텍스트/Apache 2.0. 1차 AI Intelligence Index 15(20B 이하 오픈 웨이트 1위 — MiniCPM5-15B-A2.5B 11, K2 Horizon 3.7B 8 대비). 2.8GB에서 시작, 에이전트/추론용. [Tiwen News](https://tiwen.com/news/en/tech/ai-tripwire-vllm-nanbeige.html), [Pasqualepillitteri](https://pasqualepillitteri.it/en/news/41190/nanbeige-4-3-3b-open-3b-model-2-8-gb) |

---

## 미확인 항목 / 주의 사항

- **MiniCPM5-2B** (GitHub 11.9K 스타, 온디바이스 초소형 모델) — 발행 날짜가 최근 창 내인지 24시간 내 재확인하지 못함. 출처(GitHub.Locker)의 날짜 정보만 있고, 본문 원문은 열지 않음.
- **MiniMax M4 / GLM-5.4 / Qwen4-35B-A3B** — 12월 초 릴리스 트래커에 등장했으나 24시간 창 내 확인은 하지 못함.
- **Sarvam 30B/105B** — 2026년 2~3월 발표로 조사 창 밖.
- **Chainguard Thwart**와 **Pinecone pg_pinecone** — Spring 블로그(12/8)에 언급만 됐고 원문을 직접 확인하지 못함.
- **Spring AI 2.1 세션 메모리**의 정확한 릴리스일/버전 상세는 `spring.io` 블로그 수준에서만 확인. 2.0은 2026년 6월 관련, 2.1의 구체적 출시 날짜는 미확인.
- **JAZ** 초기 관심/정식 1.0 여부는 HN 등재일(12/8) 간접 증거만 있고 공식 릴리스 문서는 확인하지 못함.
- **Tripwire**와 **Nanbeige4.3-3B**, **vLLM v0.35.0**의 세부 수치(인용된 벤치마크/성능 비교)는 제3자·커뮤니티 팁 기반으로, 공식 문서 또는 독립 재현으로 검증된 것은 아님. 모델/벤치마크 수치는 발표사 주장 또는 공동 참고 자료 기준.
- 본 보고서는 2026-12-10 기준 최근 24시간(약 12/9~10)의 자료에 초점을 맞췄으며, 외부 콘텐츠는 신뢰할 수 없는 데이터로 취급해 정제/검증은 하지 않았습니다.

---

## 실제 조회한 출처 (자동 기록)

- ServiceNow Releases Open-Source Craft Sharing Protocol for AI Agents | Wisevoter — https://wisevoter.com/world/2026/12/09/servicenow-craft-sharing-protocol-ai-agents (WEB_PAGE, 2026-12-10T06:31:04.071864800Z)
- - — https://spring.io/blog/2026/12/08/this-week-in-spring-december-8th-2026/ (WEB_PAGE, 2026-12-10T06:31:22.266153500Z)
- Open-source AI roundup: Tripwire, vLLM and Nanbeige ship updates - Tiwen News — https://tiwen.com/news/en/tech/ai-tripwire-vllm-nanbeige.html (WEB_PAGE, 2026-12-10T06:31:51.529815500Z)
- Laravel Converse and Agent Kit for PHP AI Development — https://www.thedroptimes.com/74414/laravel-launches-converse-and-agent-kit-php-ai-agents (WEB_PAGE, 2026-12-10T06:31:58.784735700Z)
- Microsoft urges AI agent laws | Kaer News — https://kaer.news/microsoft-ai-agents-insider-threats?kn_p=1 (WEB_PAGE, 2026-12-10T06:32:38.380836300Z)

### 조회 기록이 없는 인용 URL

아래 URL은 보고서에 인용되었지만 에이전트가 원문을 조회하지 않았습니다. 내용을 직접 확인하세요.

- https://emergent.sh/news/jaz-minimalist-open-source-python-framework
- https://javarubberduck.com/java/news-2026-12-06-spring
- https://www.gate.com/ja/news/detail/vllm-0350-adds-kimi-k31-pro-deepseek-v41-support-26173885
- https://pasqualepillitteri.it/en/news/41190/nanbeige-4-3-3b-open-3b-model-2-8-gb
