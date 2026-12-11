package dev.saul.agent.tools;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import dev.saul.agent.refund.RefundService;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class RefundToolsTest {

    final RefundService refunds = mock(RefundService.class);
    final RefundTools tools = new RefundTools(refunds);
    final ToolContext employee = new ToolContext(Map.of(RefundTools.USERNAME, "employee"));

    @Test
    void usesTheUserFromTheToolContextAndConvertsToCents() {
        tools.requestRefund(" ord-1042 ", new BigDecimal("24.99"), " Damaged ", employee);
        verify(refunds).propose("employee", "ORD-1042", 2499, "Damaged");

        tools.requestRefund("ORD-1042", null, "Damaged", employee);
        verify(refunds).propose(anyString(), anyString(), isNull(), anyString());
    }

    @Test
    void rejectsBadInputBeforeCallingTheService() {
        assertThatThrownBy(() -> tools.requestRefund("1042", null, "x", employee))
                .hasMessageContaining("ORD-1042");
        assertThatThrownBy(() -> tools.requestRefund("ORD-1042", new BigDecimal("1.001"), "x", employee))
                .hasMessageContaining("2 decimals");
        assertThatThrownBy(() -> tools.requestRefund("ORD-1042", null, " ", employee))
                .hasMessageContaining("why");
        assertThatThrownBy(() -> tools.requestRefund("ORD-1042", null, "x".repeat(501), employee))
                .hasMessageContaining("500");
        assertThatThrownBy(() -> tools.requestRefund("ORD-1042", null, "x", new ToolContext(Map.of())))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(refunds);
    }

    @Test
    void passesServiceErrorsToTheModelAsPlainMessages() {
        when(refunds.propose(any(), any(), any(), any()))
                .thenThrow(
                        new ResponseStatusException(HttpStatus.CONFLICT, "This order already has a pending refund."));
        assertThatThrownBy(() -> tools.requestRefund("ORD-1042", null, "x", employee))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("This order already has a pending refund.");
    }
}
