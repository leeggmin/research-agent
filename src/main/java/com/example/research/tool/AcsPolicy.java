package com.example.research.tool;

import java.util.Objects;
import java.util.regex.Pattern;

import com.fasterxml.jackson.annotation.JsonValue;

/** Evaluates an ACS-style hook using trusted application context and a hook-specific payload. */
@FunctionalInterface
public interface AcsPolicy {

    Decision evaluate(Event event);

    enum Agent {
        RESEARCH, BID
    }

    enum Disposition {
        ALLOW, DENY, ASK, DEFER, MODIFY
    }

    enum Hook {
        USER_MESSAGE("userMessage"),
        TOOL_CALL_REQUEST("toolCallRequest"),
        TOOL_CALL_RESULT("toolCallResult"),
        AGENT_RESPONSE("agentResponse");

        private final String method;

        Hook(String method) {
            this.method = method;
        }

        @JsonValue
        public String method() {
            return method;
        }
    }

    /** The application supplies the hook, identifier and scope. Payload contents can be untrusted. */
    record Event(Hook hook, String runId, Agent agent, String noticeId, String tool, String toolCallId, Object payload) {
    }

    record Decision(Disposition disposition, String policyVersion) {

        private static final Pattern VERSION = Pattern.compile("[a-zA-Z0-9_.-]{1,64}");

        public Decision {
            Objects.requireNonNull(disposition);
            if (policyVersion == null || !VERSION.matcher(policyVersion).matches()) {
                throw new IllegalArgumentException("Invalid policy version");
            }
        }
    }
}
