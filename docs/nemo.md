# NeMo Guardrails 도구 호출 정책

이 프로젝트는 NeMo Guardrails 0.25 SDK를 별도 Python 서비스에서 사용한다. Spring 애플리케이션은 도구 실행 직전에 HTTP로 정책 판단을 요청한다. Python 서비스가 SDK를 호출하는 구조이므로, Spring 프로세스가 NeMo SDK를 직접 실행하지는 않는다.

```text
사용자 요청 → 모델이 도구 호출 선택 → Spring ToolExecutor
                                      → Python POST /tool-check
                                      → NeMo Guardrails check_async()
                                      → 허용 시 실제 도구 실행 / 거부 시 차단
```

## 서버 실행과 호출 시점

프로젝트 루트에서 Python 3.11~3.13 환경으로 실행한다. 첫 번째 명령은 의존성 설치이며, 서버 실행 때마다 반복할 필요는 없다.

```powershell
python -m pip install -r guardrails/nemo/requirements.txt
$env:DO_NOT_TRACK = "1"
python -m uvicorn service:app --app-dir guardrails/nemo --host 127.0.0.1 --port 8765
```

`--app-dir guardrails/nemo`는 Python 모듈 검색 경로를 지정하고, `service:app`은 `service.py`의 `app` 객체를 Uvicorn에 전달한다. 서버가 시작되면 FastAPI의 `lifespan`이 `config/config.yml`을 읽어 NeMo 엔진을 생성한다. 이후 `/tool-check` 요청이 올 때마다 `Guardrails.check_async()`가 도구 호출을 검사한다. `DO_NOT_TRACK`은 현재 PowerShell 세션에 설정하는 환경 변수다.

Spring 앱은 별도 터미널에서 실행한다. 기본 정책 서버 주소는 `http://127.0.0.1:8765`이며, `RESEARCH_TOOL_POLICY_BASE_URL`로 변경할 수 있다. 정책 응답 제한 시간은 기본 2초이며 `RESEARCH_TOOL_POLICY_TIMEOUT_MS`로 변경할 수 있다.

검사는 모델이 도구 호출을 선택했을 때만 발생한다. 사용자 요청 접수, 모델의 일반 응답, 최종 보고서 작성 자체는 이 정책 검사의 대상이 아니다. Spring의 `ToolExecutor`가 먼저 도구 호출 예산을 확인하므로 예산을 초과한 호출은 NeMo에 요청하지 않는다. 정책 서버가 응답하지 않거나 판단이 거부되면 실제 도구는 실행하지 않고 호출 결과를 `BLOCKED`로 기록한다.

## 실제 검사 항목

`service.py`의 `ToolCall` 모델이 HTTP 요청 형식을 검증한다. `runId`는 1~64자, `agent`는 `RESEARCH` 또는 `BID`, `tool`은 1~64자, `arguments`는 객체여야 한다. `noticeId`는 선택 항목이며 제공하면 1~10자리 숫자여야 한다. 정의되지 않은 요청 필드는 허용하지 않는다. 형식이 틀린 요청은 FastAPI가 거부하며, Spring은 정책 판단 실패로 해당 도구 호출을 차단한다.

NeMo의 `tool call validation`은 에이전트별 허용 도구와 각 도구의 JSON Schema를 검사한다. 모든 도구에서 정의하지 않은 추가 인자는 허용하지 않는다.

| 검사           | 실제 기준                                                                                                                                                            |
| -------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 요청 형식      | `runId`,`agent`,`tool`,`arguments`등의 타입과 형식이 맞는지 검사                                                                                             |
| 도구 허용 목록 | 조사 에이전트는`searchWeb`,`readWebPage`,`searchGitHub`,`readGitHubFile`만, 입찰 에이전트는`getBidNotice`,`searchBidDocument`,`readBidDocument`만 허용 |
| 도구 인자      | 필수 인자, 타입, 길이, 정규식 형식을 검사하고 정의되지 않은 추가 인자는 거부                                                                                         |
| 입찰공고 범위  | 입찰 도구의`bcIdx`가 현재 분석 중인`noticeId`와 같은지 검사                                                                                                      |
| 문서 읽기 위치 | `readBidDocument`의`offset`이 음수이면 CEL 규칙으로 차단                                                                                                         |

NeMo 검사를 통과한 뒤에도 입찰 도구는 `noticeId`와 인자의 `bcIdx`가 같은지 비교한다. `noticeId`는 Spring이 현재 분석 요청에서 지정한 공고 번호다. 예를 들어 공고 `102` 분석 중 `bcIdx: "103"`을 요청하면 차단한다.

입찰 문서 읽기의 음수 오프셋 차단은 `config/config.yml`의 CEL 표현식 `args.offset < 0`으로 설정되어 있다. `service.py`는 `RailType.TOOL_CALL`만 검사하며, 이 설정의 `models: []`처럼 이 정책 판단에는 LLM을 사용하지 않는다.

## 다른 검사 항목들
[공식 rail 범주](https://docs.nvidia.com/nemo/guardrails/v0.25.0/configure-guardrails/yaml-schema/guardrails-configuration)
[도구 호출 검사 문서](https://docs.nvidia.com/nemo/guardrails/v0.25.0/configure-guardrails/guardrail-catalog/tool-calling)

## 검사 범위와 관련 소스

이 정책은 **도구를 실행하기 전의 이름과 인자**를 검사한다. 도구의 실행 결과, 웹페이지 본문, 모델의 최종 답변을 검사하지 않는다. `readWebPage` URL의 HTTP(S) 문자열 형식은 NeMo에서 검사하지만, 실제 내부망 주소 차단 등 URL 안전성 검사는 Java의 `WebPageReader`가 별도로 수행한다. 도구 호출 횟수와 실행 시간 제한도 Spring의 `ResearchRunState`와 `ToolExecutor`가 관리한다.

| 파일                                                                                                                                                                | 역할                                                                               |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------- |
| [`guardrails/nemo/service.py`](../guardrails/nemo/service.py)                                                                                                      | FastAPI 요청 모델, 도구 허용 목록과 인자 스키마, NeMo SDK 호출, 입찰공고 번호 비교 |
| [`guardrails/nemo/config/config.yml`](../guardrails/nemo/config/config.yml)                                                                                        | NeMo 도구 호출 검증 흐름과 CEL 규칙                                                |
| [`guardrails/nemo/requirements.txt`](../guardrails/nemo/requirements.txt)                                                                                          | NeMo Guardrails SDK 의존성                                                         |
| [`guardrails/nemo/test_service.py`](../guardrails/nemo/test_service.py)                                                                                            | 허용 및 거부 사례 테스트                                                           |
| [`NemoToolPolicy.java`](../src/main/java/com/example/research/tool/NemoToolPolicy.java)                                                                            | Spring에서 `/tool-check`를 호출하고 응답 해석                                    |
| [`ToolExecutor.java`](../src/main/java/com/example/research/tool/ToolExecutor.java)                                                                                | 예산 확인, 정책 호출, 허용 시 도구 실행, 차단 결과 기록                            |
| [`ResearchTools.java`](../src/main/java/com/example/research/tool/ResearchTools.java), [`BidTools.java`](../src/main/java/com/example/research/bid/BidTools.java) | 실제 조사 및 입찰 도구 정의                                                        |

Python 정책 테스트는 `python -B -m unittest discover -s guardrails/nemo -v`로 실행할 수 있다.
