# 실제 요청·응답 파일

모델 서버와 애플리케이션 API에 보낸 JSON 본문과 받은 본문입니다. 인증 헤더는 저장하지 않았습니다.

## 읽기 쉬운 결과

- [bid-direct.answer.md](bid-direct.answer.md)
- [research-direct.answer.md](research-direct.answer.md)
- [bid-30266-agent.report.md](bid-30266-agent.report.md)
- [bid-30270-agent.report.md](bid-30270-agent.report.md)
- [research-agent.report.md](research-agent.report.md)

## API·직접 모델 호출

| 단계 | 요청 | 응답 | 경과 시간 |
| --- | --- | --- | ---: |
| bid-30266-agent-run | [요청](bid-30266-agent-run.request.json) | [응답](bid-30266-agent-run.response.json) | 0.0초 |
| bid-30270-agent-run | [요청](bid-30270-agent-run.request.json) | [응답](bid-30270-agent-run.response.json) | 0.0초 |
| bid-agent-baseline | [요청](bid-agent-baseline.request.json) | [응답](bid-agent-baseline.response.json) | 0.0초 |
| bid-agent-final | [요청](bid-agent-final.request.json) | [응답](bid-agent-final.response.json) | 0.0초 |
| bid-agent-start | [요청](bid-agent-start.request.json) | [응답](bid-agent-start.response.json) | 0.0초 |
| bid-direct | [요청](bid-direct.request.json) | [응답](bid-direct.response.json) | 154.9초 |
| research-agent | [요청](research-agent.request.json) | [응답](research-agent.response.json) | 228.1초 |
| research-direct | [요청](research-direct.request.json) | [응답](research-direct.response.json) | 107.0초 |

## 캡처 프록시를 거친 모델 호출 (입찰)

| 호출 | 공고 / 단계 | 요청 | 응답 | 입력 / 출력 / 총 토큰 | 시간 |
| --- | --- | --- | --- | ---: | ---: |
| 0001-direct-bid-self-scan | all / direct | [요청](model-calls/0001-direct-bid-self-scan.request.json) | [응답](model-calls/0001-direct-bid-self-scan.response.json) | 62,345 / 5,645 / 67,990 | 154.9초 |
| 0002-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0002-agent-bid-pipeline.request.json) | [응답](model-calls/0002-agent-bid-pipeline.response.json) | 4,614 / 47 / 4,661 | 2.1초 |
| 0003-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0003-agent-bid-pipeline.request.json) | [응답](model-calls/0003-agent-bid-pipeline.response.json) | 6,708 / 76 / 6,784 | 2.0초 |
| 0004-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0004-agent-bid-pipeline.request.json) | [응답](model-calls/0004-agent-bid-pipeline.response.json) | 11,927 / 61 / 11,988 | 2.7초 |
| 0005-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0005-agent-bid-pipeline.request.json) | [응답](model-calls/0005-agent-bid-pipeline.response.json) | 10,778 / 102 / 10,880 | 3.9초 |
| 0006-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0006-agent-bid-pipeline.request.json) | [응답](model-calls/0006-agent-bid-pipeline.response.json) | 11,483 / 199 / 11,682 | 6.7초 |
| 0007-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0007-agent-bid-pipeline.request.json) | [응답](model-calls/0007-agent-bid-pipeline.response.json) | 12,827 / 97 / 12,924 | 4.1초 |
| 0008-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0008-agent-bid-pipeline.request.json) | [응답](model-calls/0008-agent-bid-pipeline.response.json) | 14,971 / 528 / 15,499 | 11.0초 |
| 0009-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0009-agent-bid-pipeline.request.json) | [응답](model-calls/0009-agent-bid-pipeline.response.json) | 16,289 / 683 / 16,972 | 16.0초 |
| 0010-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0010-agent-bid-pipeline.request.json) | [응답](model-calls/0010-agent-bid-pipeline.response.json) | 15,996 / 347 / 16,343 | 9.9초 |
| 0011-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0011-agent-bid-pipeline.request.json) | [응답](model-calls/0011-agent-bid-pipeline.response.json) | 15,727 / 489 / 16,216 | 11.9초 |
| 0012-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0012-agent-bid-pipeline.request.json) | [응답](model-calls/0012-agent-bid-pipeline.response.json) | 17,788 / 438 / 18,226 | 10.8초 |
| 0013-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0013-agent-bid-pipeline.request.json) | [응답](model-calls/0013-agent-bid-pipeline.response.json) | 18,052 / 204 / 18,256 | 6.2초 |
| 0014-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0014-agent-bid-pipeline.request.json) | [응답](model-calls/0014-agent-bid-pipeline.response.json) | 20,833 / 8,129 / 28,962 | 198.1초 |
| 0015-agent-bid-pipeline | 30270 / fit | [요청](model-calls/0015-agent-bid-pipeline.request.json) | [응답](model-calls/0015-agent-bid-pipeline.response.json) | 8,452 / 1,740 / 10,192 | 39.5초 |
| 0016-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0016-agent-bid-pipeline.request.json) | [응답](model-calls/0016-agent-bid-pipeline.response.json) | 4,614 / 65 / 4,679 | 2.5초 |
| 0017-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0017-agent-bid-pipeline.request.json) | [응답](model-calls/0017-agent-bid-pipeline.response.json) | 6,713 / 1,970 / 8,683 | 34.5초 |
| 0018-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0018-agent-bid-pipeline.request.json) | [응답](model-calls/0018-agent-bid-pipeline.response.json) | 17,307 / 754 / 18,061 | 17.2초 |
| 0019-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0019-agent-bid-pipeline.request.json) | [응답](model-calls/0019-agent-bid-pipeline.response.json) | 27,235 / 1,184 / 28,419 | 31.8초 |
| 0020-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0020-agent-bid-pipeline.request.json) | [응답](model-calls/0020-agent-bid-pipeline.response.json) | 22,970 / 1,315 / 24,285 | 36.7초 |
| 0021-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0021-agent-bid-pipeline.request.json) | [응답](model-calls/0021-agent-bid-pipeline.response.json) | 28,671 / 18,935 / 47,606 | 472.3초 |
| 0022-agent-bid-pipeline | 30266 / fit | [요청](model-calls/0022-agent-bid-pipeline.request.json) | [응답](model-calls/0022-agent-bid-pipeline.response.json) | 10,513 / 1,449 / 11,962 | 35.1초 |
