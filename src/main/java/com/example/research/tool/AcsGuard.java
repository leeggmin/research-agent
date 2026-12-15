package com.example.research.tool;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.example.research.tool.AcsPolicy.Decision;
import com.example.research.tool.AcsPolicy.Disposition;
import com.example.research.tool.AcsPolicy.Event;

@Component
public final class AcsGuard {

    private static final Logger log = LoggerFactory.getLogger(AcsGuard.class);

    private final AcsPolicy policy;

    public AcsGuard(AcsPolicy policy) {
        this.policy = policy;
    }

    public boolean allows(Event event) {
        try {
            Decision verdict = policy.evaluate(event);
            if (verdict == null) {
                throw new IllegalStateException("Missing policy decision");
            }
            log.info("[{}] ACS 판단 hook={} agent={} tool={} callId={} decision={} version={}",
                    event.runId(), event.hook().method(), event.agent(), event.tool(), event.toolCallId(),
                    verdict.disposition(), verdict.policyVersion());
            return verdict.disposition() == Disposition.ALLOW;
        }
        catch (RuntimeException ex) {
            log.warn("[{}] ACS 평가 실패 hook={} tool={} callId={} ({})", event.runId(), event.hook().method(),
                    event.tool(), event.toolCallId(), ex.getClass().getSimpleName());
            return false;
        }
    }
}
