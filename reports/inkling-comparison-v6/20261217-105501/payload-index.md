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
| bid-direct | [요청](bid-direct.request.json) | [응답](bid-direct.response.json) | 260.2초 |
| research-agent | [요청](research-agent.request.json) | [응답](research-agent.response.json) | 191.7초 |
| research-direct | [요청](research-direct.request.json) | [응답](research-direct.response.json) | 118.4초 |

## 캡처 프록시를 거친 모델 호출 (입찰)

| 호출 | 공고 / 단계 | 요청 | 응답 | 입력 / 출력 / 총 토큰 | 시간 |
| --- | --- | --- | --- | ---: | ---: |
| 0001-direct-bid-self-scan | all / direct | [요청](model-calls/0001-direct-bid-self-scan.request.json) | [응답](model-calls/0001-direct-bid-self-scan.response.json) | 62,345 / 10,668 / 73,013 | 260.2초 |
| 0002-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0002-agent-bid-pipeline.request.json) | [응답](model-calls/0002-agent-bid-pipeline.response.json) | 4,210 / 69 / 4,279 | 2.5초 |
| 0003-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0003-agent-bid-pipeline.request.json) | [응답](model-calls/0003-agent-bid-pipeline.response.json) | 6,860 / 109 / 6,969 | 2.7초 |
| 0004-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0004-agent-bid-pipeline.request.json) | [응답](model-calls/0004-agent-bid-pipeline.response.json) | 7,033 / 72 / 7,105 | 1.1초 |
| 0005-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0005-agent-bid-pipeline.request.json) | [응답](model-calls/0005-agent-bid-pipeline.response.json) | 12,248 / 60 / 12,308 | 2.5초 |
| 0006-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0006-agent-bid-pipeline.request.json) | [응답](model-calls/0006-agent-bid-pipeline.response.json) | 10,504 / 71 / 10,575 | 3.1초 |
| 0007-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0007-agent-bid-pipeline.request.json) | [응답](model-calls/0007-agent-bid-pipeline.response.json) | 11,178 / 240 / 11,418 | 7.5초 |
| 0008-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0008-agent-bid-pipeline.request.json) | [응답](model-calls/0008-agent-bid-pipeline.response.json) | 11,482 / 2,474 / 13,956 | 53.8초 |
| 0009-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0009-agent-bid-pipeline.request.json) | [응답](model-calls/0009-agent-bid-pipeline.response.json) | 14,554 / 91 / 14,645 | 5.1초 |
| 0010-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0010-agent-bid-pipeline.request.json) | [응답](model-calls/0010-agent-bid-pipeline.response.json) | 15,042 / 1,229 / 16,271 | 30.7초 |
| 0011-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0011-agent-bid-pipeline.request.json) | [응답](model-calls/0011-agent-bid-pipeline.response.json) | 16,906 / 955 / 17,861 | 24.3초 |
| 0012-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0012-agent-bid-pipeline.request.json) | [응답](model-calls/0012-agent-bid-pipeline.response.json) | 17,952 / 1,574 / 19,526 | 34.5초 |
| 0013-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0013-agent-bid-pipeline.request.json) | [응답](model-calls/0013-agent-bid-pipeline.response.json) | 19,914 / 1,503 / 21,417 | 35.3초 |
| 0014-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0014-agent-bid-pipeline.request.json) | [응답](model-calls/0014-agent-bid-pipeline.response.json) | 22,060 / 8,399 / 30,459 | 187.1초 |
| 0015-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0015-agent-bid-pipeline.request.json) | [응답](model-calls/0015-agent-bid-pipeline.response.json) | 30,873 / 1,226 / 32,099 | 32.4초 |
| 0016-agent-bid-pipeline | 30270 / analysis | [요청](model-calls/0016-agent-bid-pipeline.request.json) | [응답](model-calls/0016-agent-bid-pipeline.response.json) | 33,300 / 9,867 / 43,167 | 253.8초 |
| 0017-agent-bid-pipeline | 30270 / fit | [요청](model-calls/0017-agent-bid-pipeline.request.json) | [응답](model-calls/0017-agent-bid-pipeline.response.json) | 11,011 / 1,677 / 12,688 | 38.5초 |
| 0018-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0018-agent-bid-pipeline.request.json) | [응답](model-calls/0018-agent-bid-pipeline.response.json) | 4,210 / 65 / 4,275 | 1.0초 |
| 0019-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0019-agent-bid-pipeline.request.json) | [응답](model-calls/0019-agent-bid-pipeline.response.json) | 6,831 / 114 / 6,945 | 3.2초 |
| 0020-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0020-agent-bid-pipeline.request.json) | [응답](model-calls/0020-agent-bid-pipeline.response.json) | 11,526 / 127 / 11,653 | 4.4초 |
| 0021-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0021-agent-bid-pipeline.request.json) | [응답](model-calls/0021-agent-bid-pipeline.response.json) | 11,205 / 125 / 11,330 | 5.2초 |
| 0022-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0022-agent-bid-pipeline.request.json) | [응답](model-calls/0022-agent-bid-pipeline.response.json) | 10,020 / 139 / 10,159 | 4.8초 |
| 0023-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0023-agent-bid-pipeline.request.json) | [응답](model-calls/0023-agent-bid-pipeline.response.json) | 15,741 / 189 / 15,930 | 6.1초 |
| 0024-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0024-agent-bid-pipeline.request.json) | [응답](model-calls/0024-agent-bid-pipeline.response.json) | 13,436 / 156 / 13,592 | 5.7초 |
| 0025-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0025-agent-bid-pipeline.request.json) | [응답](model-calls/0025-agent-bid-pipeline.response.json) | 13,401 / 194 / 13,595 | 6.7초 |
| 0026-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0026-agent-bid-pipeline.request.json) | [응답](model-calls/0026-agent-bid-pipeline.response.json) | 16,638 / 189 / 16,827 | 5.9초 |
| 0027-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0027-agent-bid-pipeline.request.json) | [응답](model-calls/0027-agent-bid-pipeline.response.json) | 16,332 / 177 / 16,509 | 6.6초 |
| 0028-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0028-agent-bid-pipeline.request.json) | [응답](model-calls/0028-agent-bid-pipeline.response.json) | 18,184 / 145 / 18,329 | 7.1초 |
| 0029-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0029-agent-bid-pipeline.request.json) | [응답](model-calls/0029-agent-bid-pipeline.response.json) | 17,752 / 132 / 17,884 | 6.0초 |
| 0030-agent-bid-pipeline | 30266 / analysis | [요청](model-calls/0030-agent-bid-pipeline.request.json) | [응답](model-calls/0030-agent-bid-pipeline.response.json) | 18,609 / 8,516 / 27,125 | 196.5초 |
| 0031-agent-bid-pipeline | 30266 / fit | [요청](model-calls/0031-agent-bid-pipeline.request.json) | [응답](model-calls/0031-agent-bid-pipeline.response.json) | 9,796 / 1,905 / 11,701 | 49.1초 |
