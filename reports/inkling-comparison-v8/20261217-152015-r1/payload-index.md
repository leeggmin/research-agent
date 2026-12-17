# 실제 요청·응답 파일

모델 서버와 애플리케이션 API에 보낸 JSON 본문과 받은 본문입니다. 인증 헤더는 저장하지 않았습니다.

## 읽기 쉬운 결과

- [bid-direct.answer.md](bid-direct.answer.md)
- [bid-30266-agent.report.md](bid-30266-agent.report.md)
- [bid-30270-agent.report.md](bid-30270-agent.report.md)

## API·직접 모델 호출

| 단계 | 요청 | 응답 | 경과 시간 |
| --- | --- | --- | ---: |
| bid-30266-agent-run | [요청](bid-30266-agent-run.request.json) | [응답](bid-30266-agent-run.response.json) | 0.0초 |
| bid-30270-agent-run | [요청](bid-30270-agent-run.request.json) | [응답](bid-30270-agent-run.response.json) | 0.0초 |
| bid-agent-baseline | [요청](bid-agent-baseline.request.json) | [응답](bid-agent-baseline.response.json) | 0.0초 |
| bid-agent-final | [요청](bid-agent-final.request.json) | [응답](bid-agent-final.response.json) | 0.0초 |
| bid-agent-start | [요청](bid-agent-start.request.json) | [응답](bid-agent-start.response.json) | 0.0초 |
| bid-direct | [요청](bid-direct.request.json) | [응답](bid-direct.response.json) | 142.3초 |

## 캡처 프록시를 거친 모델 호출 (입찰)

| 호출 | 공고 / 단계 | 요청 | 응답 | 입력 / 출력 / 총 토큰 | 시간 |
| --- | --- | --- | --- | ---: | ---: |
| 0001-direct-bid-self-scan | all / direct | [요청](model-calls/0001-direct-bid-self-scan.request.json) | [응답](model-calls/0001-direct-bid-self-scan.response.json) | 62,345 / 5,386 / 67,731 | 142.2초 |
| 0002-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0002-agent-bid-pipeline.request.json) | [응답](model-calls/0002-agent-bid-pipeline.response.json) | 37,735 / 5,317 / 43,052 | 165.0초 |
| 0003-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0003-agent-bid-pipeline.request.json) | [응답](model-calls/0003-agent-bid-pipeline.response.json) | 53,066 / 9,950 / 63,016 | 267.7초 |
| 0004-agent-bid-pipeline | 30270 / fit | [요청](model-calls/0004-agent-bid-pipeline.request.json) | [응답](model-calls/0004-agent-bid-pipeline.response.json) | 11,453 / 2,624 / 14,077 | 61.0초 |
| 0005-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0005-agent-bid-pipeline.request.json) | [응답](model-calls/0005-agent-bid-pipeline.response.json) | 36,392 / 906 / 37,298 | 34.9초 |
| 0006-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0006-agent-bid-pipeline.request.json) | [응답](model-calls/0006-agent-bid-pipeline.response.json) | 42,311 / 7,461 / 49,772 | 206.1초 |
| 0007-agent-bid-pipeline | 30266 / fit | [요청](model-calls/0007-agent-bid-pipeline.request.json) | [응답](model-calls/0007-agent-bid-pipeline.response.json) | 10,670 / 1,527 / 12,197 | 38.4초 |
