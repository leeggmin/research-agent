package com.example.research.agent;

public class TooManyConcurrentRunsException extends RuntimeException {

    public TooManyConcurrentRunsException(int limit) {
        super("동시에 실행할 수 있는 조사 요청 수(" + limit + ")를 초과했습니다. 잠시 후 다시 시도하세요.");
    }
}
