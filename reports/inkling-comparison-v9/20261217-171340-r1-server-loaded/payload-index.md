# 실제 요청·응답 파일

모델 서버와 애플리케이션 API에 보낸 JSON 본문과 받은 본문입니다. 인증 헤더는 저장하지 않았습니다.

## 읽기 쉬운 결과

- [direct-matched-30266-analysis.answer.md](direct-matched-30266-analysis.answer.md)
- [direct-matched-30266-fit.answer.md](direct-matched-30266-fit.answer.md)
- [direct-matched-30270-analysis.answer.md](direct-matched-30270-analysis.answer.md)
- [direct-matched-30270-fit.answer.md](direct-matched-30270-fit.answer.md)
- [bid-30266-agent.report.md](bid-30266-agent.report.md)
- [bid-30266-direct-matched.report.md](bid-30266-direct-matched.report.md)
- [bid-30270-agent.report.md](bid-30270-agent.report.md)
- [bid-30270-direct-matched.report.md](bid-30270-direct-matched.report.md)

## API·직접 모델 호출

| 단계 | 요청 | 응답 | 경과 시간 |
| --- | --- | --- | ---: |
| bid-30266-agent-run | [요청](bid-30266-agent-run.request.json) | [응답](bid-30266-agent-run.response.json) | 0.0초 |
| bid-30270-agent-run | [요청](bid-30270-agent-run.request.json) | [응답](bid-30270-agent-run.response.json) | 0.0초 |
| bid-agent-baseline | [요청](bid-agent-baseline.request.json) | [응답](bid-agent-baseline.response.json) | 0.0초 |
| bid-agent-final | [요청](bid-agent-final.request.json) | [응답](bid-agent-final.response.json) | 0.0초 |
| bid-agent-start | [요청](bid-agent-start.request.json) | [응답](bid-agent-start.response.json) | 0.0초 |
| direct-matched-30266-analysis | [요청](direct-matched-30266-analysis.request.json) | [응답](direct-matched-30266-analysis.response.json) | 248.3초 |
| direct-matched-30266-fit | [요청](direct-matched-30266-fit.request.json) | [응답](direct-matched-30266-fit.response.json) | 64.6초 |
| direct-matched-30270-analysis | [요청](direct-matched-30270-analysis.request.json) | [응답](direct-matched-30270-analysis.response.json) | 374.6초 |
| direct-matched-30270-fit | [요청](direct-matched-30270-fit.request.json) | [응답](direct-matched-30270-fit.response.json) | 103.9초 |

## 캡처 프록시를 거친 모델 호출 (입찰)

| 호출 | 공고 / 단계 | 요청 | 응답 | 입력 / 출력 / 총 토큰 | 시간 |
| --- | --- | --- | --- | ---: | ---: |
| 0001-direct-matched-30270-analysis | 30270 / direct-analysis | [요청](model-calls/0001-direct-matched-30270-analysis.request.json) | [응답](model-calls/0001-direct-matched-30270-analysis.response.json) | 36,493 / 14,508 / 51,001 | 374.6초 |
| 0002-direct-matched-30270-fit | 30270 / direct-fit | [요청](model-calls/0002-direct-matched-30270-fit.request.json) | [응답](model-calls/0002-direct-matched-30270-fit.response.json) | 11,184 / 4,875 / 16,059 | 103.8초 |
| 0003-direct-matched-30266-analysis | 30266 / direct-analysis | [요청](model-calls/0003-direct-matched-30266-analysis.request.json) | [응답](model-calls/0003-direct-matched-30266-analysis.response.json) | 35,150 / 9,681 / 44,831 | 248.3초 |
| 0004-direct-matched-30266-fit | 30266 / direct-fit | [요청](model-calls/0004-direct-matched-30266-fit.request.json) | [응답](model-calls/0004-direct-matched-30266-fit.response.json) | 10,007 / 2,848 / 12,855 | 64.6초 |
| 0005-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0005-agent-bid-pipeline.request.json) | [응답](model-calls/0005-agent-bid-pipeline.response.json) | 37,735 / 10,902 / 48,637 | 325.3초 |
| 0006-agent-bid-pipeline | 30270 / fit | [요청](model-calls/0006-agent-bid-pipeline.request.json) | [응답](model-calls/0006-agent-bid-pipeline.response.json) | 10,492 / 2,873 / 13,365 | 94.9초 |
| 0007-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0007-agent-bid-pipeline.request.json) | [응답](model-calls/0007-agent-bid-pipeline.response.json) | 36,392 / 2,218 / 38,610 | 99.9초 |
| 0008-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0008-agent-bid-pipeline.request.json) | [응답](model-calls/0008-agent-bid-pipeline.response.json) | 0 / 0 / 0 | 1500.0초 |
| 0009-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0009-agent-bid-pipeline.request.json) | [응답](model-calls/0009-agent-bid-pipeline.response.json) | 0 / 0 / 0 | 1500.0초 |
