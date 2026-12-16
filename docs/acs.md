# ACS + OPA 적용 구조

`feature/acs-opa` 브랜치는 조사·동향·입찰 분석에 공통으로 쓰이는 에이전트의 네 지점에서 OPA 정책을 집행한다. 이 문서는 현재 PoC와 별도 Guardian 서비스로 확장할 때의 설계를 설명한다.

## 현재 구현

```text
Spring 에이전트 → AcsGuard → AcsOpaGuardian → OPA Data API → Rego
```

`AcsOpaGuardian`은 Spring 프로세스 내부 컴포넌트다. 각 훅의 이벤트를 OPA에 HTTP로 보내고, `AcsGuard`가 허용 여부를 해석한다. 모델은 실행할 도구와 인자를 제안하며, 실제 실행은 Spring의 `ToolExecutor`가 제어한다. [Guardian 코드](../src/main/java/com/example/research/tool/AcsOpaGuardian.java) · [정책 집행 코드](../src/main/java/com/example/research/tool/AcsGuard.java)

| 훅                | 검사 시점                                                                                |
| ----------------- | ---------------------------------------------------------------------------------------- |
| `userMessage`     | 실행 요청을 첫 LLM 호출에 전달하기 전                                                    |
| `toolCallRequest` | 모델이 제안한 도구를 실제 실행하기 전. 조사 도구 4개와 입찰 도구 3개가 이 지점을 거친다. |
| `toolCallResult`  | 이미 실행한 도구의 결과 또는 오류를 다음 모델 호출에 전달하기 전                         |
| `agentResponse`   | 출처를 포함한 최종·부분 보고서를 저장하거나 반환하기 전                                  |

[ACS 표준 훅 목록](https://owasp-genai-acs.org/docs/spec/instrument/hooks/#overview)

### 입찰 공고 범위를 확인하는 예

`POST /api/bids/102/analysis`로 실행을 시작하면 Spring은 분석 대상 `102`를 `noticeId`로 보관한다. 모델이 `getBidNotice`에 `bcIdx: "103"`을 넘기면 두 값이 각각 OPA 입력에 들어간다. [입찰 분석 서비스](../src/main/java/com/example/research/bid/BidAnalysisService.java)

```json
{
  "input": {
    "hook": "toolCallRequest",
    "runId": "research-example",
    "agent": "BID",
    "noticeId": "102",
    "tool": "getBidNotice",
    "toolCallId": "call-example",
    "payload": { "bcIdx": "103" }
  }
}
```

Rego 정책은 기본값을 거부로 두고 `input.noticeId == trim_space(args.bcIdx)`가 참일 때만 해당 공고 호출을 허용한다. 위 요청에서 OPA는 `{"result":{"allow":false,"policyVersion":"2"}}`를 반환한다. 사용자가 `103`번 공고 분석을 별도로 시작하면 그 실행의 범위는 `103`이다. 이 정책은 실행별 공고 범위에 더해 도구 허용 목록, 인자 형식, 길이, 일부 자격 증명 패턴을 검사한다. [Rego 정책](../policy/tool_authz.rego)

## ACS Core 구축을 위한 별도 Guardian 구성

이 프로젝트에서는 별도 Guardian 서비스에 표준 JSON-RPC, 핸드셰이크, 서명·재전송 방지, 세션 감사 체인을 적용한다. Spring 클라이언트와 Guardian이 기동·종료, 판단 집행, 연결 상태 확인을 포함한 아래의 ACS Core 요구사항을 충족하고 검증했을 때 **ACS Core를 구축했다**고 할 수 있다. [ACS Core 적합성 요구사항](https://owasp-genai-acs.org/docs/spec/conformance/)

Guardian을 별도 프로세스나 컨테이너로 두는 것은 이 프로젝트의 배치 방식이다. 개발 환경에서는 Spring, Guardian, OPA 세 서비스를 같은 머신에 띄울 수 있다.

```mermaid
flowchart LR
    U[사용자] --> S[Spring 에이전트 서버]
    S -->|서명된 ACS JSON-RPC 요청| G[Guardian 서비스]
    G -->|OPA Data API| O[OPA와 Rego 정책]
    O -->|정책 평가 결과| G
    G -->|서명된 판단과 chain_hash| S
    G --> A[세션별 감사 기록]
```

| 구성 요소       | 담당 역할                                                                                                                                                      |
| --------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Spring 서버     | 기존 훅의 실행 지점을 유지하고 ACS 클라이언트로 Guardian을 호출한다. 응답이 보낸 요청과 일치하는지 확인하고 그 판단을 집행한다.                                |
| Guardian 서비스 | ACS 요청과 서명을 검증하고 세션을 관리한다. 확인된 에이전트 유형과 공고 범위를 현재 Rego 입력으로 변환한다. OPA 판단을 ACS 응답으로 만들고 감사 기록을 남긴다. |
| OPA             | 검증된 입력으로 Rego 정책을 평가한다. 기존 정책의 공고 범위와 도구 인자 규칙을 재사용한다.                                                                     |

OWASP의 Python 예제 Guardian은 서명된 JSON-RPC를 처리하고 OPA를 정책 백엔드로 사용할 수 있다. 예제의 OPA 입력과 응답 형식은 참조 구현에서 정한 계약이므로, 프로젝트의 네 훅과 기존 Rego 입력을 연결하는 변환이 필요하다. [Guardian 참조 구현](https://owasp-genai-acs.org/docs/topics/reference-implementations/)

### ACS Core 통신 흐름

1. **핸드셰이크**로 세션의 통신 조건을 정한다. Spring의 분석 실행 한 건에 ACS `session_id` 하나를 연결하고, 첫 훅 전에 `handshake/hello`를 보낸다. 양측이 지원 버전과 훅을 확인하고 Guardian이 타임아웃과 장애 시 동작을 알려준다. 현재의 차단 방식을 유지하려면 핸드셰이크 실패 시 세션 시작을 거부하고, 시작 후 판단을 받지 못한 단계도 차단하도록 구성한다. 성공하면 `steps/sessionStart`로 감사 체인의 첫 항목을 만든다. [핸드셰이크 명세](https://owasp-genai-acs.org/docs/spec/instrument/specification/#4-capability-negotiation-handshake) · [세션 시작 훅](https://owasp-genai-acs.org/docs/spec/instrument/hooks/#sessionstart)

2. **JSON-RPC 2.0**으로 각 훅을 전달한다. 클라이언트는 `steps/userMessage`, `steps/toolCallRequest`, `steps/toolCallResult`, `steps/agentResponse`와 같은 메서드에 ACS 버전, 세션 ID, 호출별 `request_id`, 시각과 훅별 데이터를 담는다. 도구 결과에는 `request_id_ref`로 앞선 도구 요청을 연결할 수 있다. 예약 실행으로 생성한 작업은 `steps/agentTrigger`로 표현할 수 있다. [공통 메시지와 훅별 스키마](https://owasp-genai-acs.org/docs/spec/instrument/hooks/#common-envelope)

3. **서명과 재전송 검사**로 요청과 응답을 검증한다. 양측은 사전에 설정한 공유 비밀과 `session_id`로 HKDF-SHA256 세션 키를 파생한다. ACS 명세에 따라 서명 필드를 제외하고 JCS로 정규화한 메시지에 HMAC-SHA256을 적용한다. Guardian은 유효 시각 범위를 벗어난 요청과 세션 내 중복 `request_id`를 거부한다. Spring은 서명과 응답의 요청 연결을 검증한 뒤 판단을 적용한다. [서명 명세](https://owasp-genai-acs.org/docs/spec/instrument/specification/#10-cryptographic-signatures) · [재전송 방지](https://owasp-genai-acs.org/docs/spec/instrument/specification/#103-replay-protection)

4. **세션 감사 체인**에 판단의 순서를 남긴다. Guardian은 감사 항목을 순서대로 추가하고 각 항목의 정규화된 내용과 이전 항목의 해시를 묶어 SHA-256을 계산한다. 항목을 추가한 판단 응답에는 최신 `chain_hash`를 포함해 함께 서명한다. Spring이 받은 해시를 보관하면 나중에 감사 기록을 재계산해 당시의 값과 비교할 수 있다. 실행을 마치면 `steps/sessionEnd`로 해당 세션의 기록을 마감한다. [세션 감사 체인 명세](https://owasp-genai-acs.org/docs/spec/instrument/specification/#8-sessioncontext-and-intent)

현재 브랜치에서 검증한 범위는 네 훅과 OPA 정책 집행이다. ACS Core 적합성 검증 범위에는 표준 메시지·핸드셰이크·서명·재전송 방지·감사 체인 외에도 세션 시작과 종료, `system/ping` 또는 명시된 연결 상태 확인 수단, `ASK`·`DEFER` 판단 처리가 포함된다. MCP나 서브에이전트를 사용하는 세션에는 각각에 해당하는 훅 요구사항도 적용된다. [ACS Core 적합성 요구사항](https://owasp-genai-acs.org/docs/spec/conformance/)
