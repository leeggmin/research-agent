package com.example.research.tool;

import java.util.Objects;
import java.util.regex.Pattern;

/** Evaluates a tool invocation before the application performs any tool I/O. */
@FunctionalInterface
public interface ToolPolicy {

    Decision evaluate(Call call);

    enum Agent {
        RESEARCH, BID
    }

    enum Disposition {
        ALLOW, DENY, ASK, DEFER, MODIFY
    }

    /** The application supplies runId, agent and noticeId. Only arguments come from the model. */
    record Call(String runId, Agent agent, String noticeId, String tool, Object arguments) {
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
