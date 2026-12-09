package com.example.research.state;

public class AgentLimitExceededException extends RuntimeException {

    private final StopReason reason;

    public AgentLimitExceededException(StopReason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public StopReason reason() {
        return reason;
    }
}
