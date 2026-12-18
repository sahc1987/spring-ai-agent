package dev.saul.agent.common;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.observation.ToolCallingObservationContext;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Logs every tool the model calls and for which user (SECURITY.md). Never the arguments or the result: they can hold
 * customer data. The tool runs on the request thread, so the security context still has the logged-in user.
 */
@Component
public class ToolCallLog implements ObservationHandler<ToolCallingObservationContext> {

    private static final Logger log = LoggerFactory.getLogger(ToolCallLog.class);

    @Override
    public boolean supportsContext(Observation.Context context) {
        return context instanceof ToolCallingObservationContext;
    }

    @Override
    public void onStart(ToolCallingObservationContext context) {
        Authentication user = SecurityContextHolder.getContext().getAuthentication();
        log.info("tool call: tool={} user={}", context.getToolDefinition().name(), user == null ? "-" : user.getName());
    }
}
