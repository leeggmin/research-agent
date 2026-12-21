# 실제 요청·응답 파일

모델 서버와 애플리케이션 API에 보낸 JSON 본문과 받은 본문입니다. 인증 헤더는 저장하지 않았습니다.

## 읽기 쉬운 결과

- [bid-direct.answer.md](bid-direct.answer.md)
- [bid-model-only.answer.md](bid-model-only.answer.md)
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
| bid-direct | [요청](bid-direct.request.json) | [응답](bid-direct.response.json) | 189.2초 |
| bid-model-only | [요청](bid-model-only.request.json) | [응답](bid-model-only.response.json) | 32.5초 |
| research-agent | [요청](research-agent.request.json) | [응답](research-agent.response.json) | 266.0초 |
| research-direct | [요청](research-direct.request.json) | [응답](research-direct.response.json) | 85.0초 |

## 캡처 프록시를 거친 모델 호출 (입찰)

| 호출 | 공고 / 단계 | 요청 | 응답 | 입력 / 출력 / 총 토큰 | 시간 |
| --- | --- | --- | --- | ---: | ---: |
| 0001-direct-bid-self-scan | all / direct | [요청](model-calls/0001-direct-bid-self-scan.request.json) | [응답](model-calls/0001-direct-bid-self-scan.response.json) | 62,345 / 7,267 / 69,612 | 189.2초 |
| 0002-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0002-agent-bid-pipeline.request.json) | [응답](model-calls/0002-agent-bid-pipeline.response.json) | 4,210 / 47 / 4,257 | 2.1초 |
| 0003-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0003-agent-bid-pipeline.request.json) | [응답](model-calls/0003-agent-bid-pipeline.response.json) | 6,838 / 156 / 6,994 | 4.0초 |
| 0004-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0004-agent-bid-pipeline.request.json) | [응답](model-calls/0004-agent-bid-pipeline.response.json) | 11,085 / 222 / 11,307 | 7.1초 |
| 0005-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0005-agent-bid-pipeline.request.json) | [응답](model-calls/0005-agent-bid-pipeline.response.json) | 11,248 / 128 / 11,376 | 5.4초 |
| 0006-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0006-agent-bid-pipeline.request.json) | [응답](model-calls/0006-agent-bid-pipeline.response.json) | 11,248 / 221 / 11,469 | 7.9초 |
| 0007-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0007-agent-bid-pipeline.request.json) | [응답](model-calls/0007-agent-bid-pipeline.response.json) | 12,082 / 159 / 12,241 | 5.7초 |
| 0008-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0008-agent-bid-pipeline.request.json) | [응답](model-calls/0008-agent-bid-pipeline.response.json) | 16,400 / 162 / 16,562 | 5.3초 |
| 0009-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0009-agent-bid-pipeline.request.json) | [응답](model-calls/0009-agent-bid-pipeline.response.json) | 14,146 / 197 / 14,343 | 6.5초 |
| 0010-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0010-agent-bid-pipeline.request.json) | [응답](model-calls/0010-agent-bid-pipeline.response.json) | 18,683 / 273 / 18,956 | 10.6초 |
| 0011-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0011-agent-bid-pipeline.request.json) | [응답](model-calls/0011-agent-bid-pipeline.response.json) | 13,324 / 390 / 13,714 | 10.1초 |
| 0012-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0012-agent-bid-pipeline.request.json) | [응답](model-calls/0012-agent-bid-pipeline.response.json) | 16,598 / 179 / 16,777 | 5.4초 |
| 0013-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0013-agent-bid-pipeline.request.json) | [응답](model-calls/0013-agent-bid-pipeline.response.json) | 18,333 / 6,913 / 25,246 | 169.6초 |
| 0014-agent-bid-pipeline | 30270 / fit | [요청](model-calls/0014-agent-bid-pipeline.request.json) | [응답](model-calls/0014-agent-bid-pipeline.response.json) | 9,595 / 1,851 / 11,446 | 43.4초 |
| 0015-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0015-agent-bid-pipeline.request.json) | [응답](model-calls/0015-agent-bid-pipeline.response.json) | 4,210 / 64 / 4,274 | 1.0초 |
| 0016-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0016-agent-bid-pipeline.request.json) | [응답](model-calls/0016-agent-bid-pipeline.response.json) | 6,830 / 102 / 6,932 | 3.1초 |
| 0017-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0017-agent-bid-pipeline.request.json) | [응답](model-calls/0017-agent-bid-pipeline.response.json) | 11,659 / 109 / 11,768 | 4.1초 |
| 0018-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0018-agent-bid-pipeline.request.json) | [응답](model-calls/0018-agent-bid-pipeline.response.json) | 10,460 / 117 / 10,577 | 5.3초 |
| 0019-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0019-agent-bid-pipeline.request.json) | [응답](model-calls/0019-agent-bid-pipeline.response.json) | 14,838 / 92 / 14,930 | 3.5초 |
| 0020-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0020-agent-bid-pipeline.request.json) | [응답](model-calls/0020-agent-bid-pipeline.response.json) | 15,481 / 72 / 15,553 | 5.3초 |
| 0021-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0021-agent-bid-pipeline.request.json) | [응답](model-calls/0021-agent-bid-pipeline.response.json) | 15,414 / 137 / 15,551 | 6.4초 |
| 0022-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0022-agent-bid-pipeline.request.json) | [응답](model-calls/0022-agent-bid-pipeline.response.json) | 16,098 / 137 / 16,235 | 6.5초 |
| 0023-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0023-agent-bid-pipeline.request.json) | [응답](model-calls/0023-agent-bid-pipeline.response.json) | 15,978 / 200 / 16,178 | 7.6초 |
| 0024-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0024-agent-bid-pipeline.request.json) | [응답](model-calls/0024-agent-bid-pipeline.response.json) | 17,473 / 343 / 17,816 | 11.7초 |
| 0025-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0025-agent-bid-pipeline.request.json) | [응답](model-calls/0025-agent-bid-pipeline.response.json) | 17,580 / 143 / 17,723 | 6.1초 |
| 0026-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0026-agent-bid-pipeline.request.json) | [응답](model-calls/0026-agent-bid-pipeline.response.json) | 17,103 / 134 / 17,237 | 5.6초 |
| 0027-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0027-agent-bid-pipeline.request.json) | [응답](model-calls/0027-agent-bid-pipeline.response.json) | 19,073 / 12,288 / 31,361 | 291.3초 |
| 0028-agent-bid-pipeline | 30266 / fit | [요청](model-calls/0028-agent-bid-pipeline.request.json) | [응답](model-calls/0028-agent-bid-pipeline.response.json) | 10,141 / 1,572 / 11,713 | 41.3초 |
