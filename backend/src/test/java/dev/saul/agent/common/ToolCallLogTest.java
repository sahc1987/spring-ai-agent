package dev.saul.agent.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.observation.ToolCallingObservationContext;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(OutputCaptureExtension.class)
class ToolCallLogTest {

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void logsToolAndUserButNeverTheArguments(CapturedOutput output) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("employee", null));
        var context = ToolCallingObservationContext.builder()
                .toolDefinition(ToolDefinition.builder()
                        .name("requestRefund")
                        .description("d")
                        .inputSchema("{}")
                        .build())
                .toolCallArguments("{\"reason\":\"Customer Jane Roe said it broke\"}")
                .build();

        new ToolCallLog().onStart(context);

        assertThat(output).contains("tool=requestRefund user=employee").doesNotContain("Jane Roe");
    }
}
