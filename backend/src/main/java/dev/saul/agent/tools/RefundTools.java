package dev.saul.agent.tools;

import dev.saul.agent.refund.RefundService;
import dev.saul.agent.refund.RefundService.Proposal;
import java.math.BigDecimal;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class RefundTools {

    /** ToolContext key for the logged-in user. The model can't see or change it. */
    public static final String USERNAME = "username";

    static final int MAX_REASON = 500;

    private final RefundService refunds;

    RefundTools(RefundService refunds) {
        this.refunds = refunds;
    }

    @Tool(description = """
            Propose a refund for one order. This does NOT create the refund: the app shows the user a card \
            to confirm or cancel it, and then a manager must approve it. No money moves. Call it only when \
            the user asks for a refund, then tell them to confirm it in the app. Never say the refund is done.""")
    public Proposal requestRefund(
            @ToolParam(description = "The order number, for example ORD-1042") String orderNumber,
            @ToolParam(
                            required = false,
                            description =
                                    "Amount to refund, for example 24.99. Leave it out to refund the full order total.")
                    BigDecimal amount,
            @ToolParam(description = "Why the order is refunded, in a few words") String reason,
            ToolContext toolContext) {
        String number = OrderTools.orderNumber(orderNumber);
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Ask the user why the order should be refunded.");
        }
        if (reason.length() > MAX_REASON) {
            throw new IllegalArgumentException("Keep the reason under " + MAX_REASON + " characters.");
        }
        String username = (String) toolContext.getContext().get(USERNAME);
        if (username == null) { // a wiring bug, not something the model can cause
            throw new IllegalStateException("No logged-in user in the tool context.");
        }
        try {
            return refunds.propose(username, number, toCents(amount), reason.strip());
        } catch (ResponseStatusException e) {
            throw new IllegalArgumentException(e.getReason());
        }
    }

    private static Integer toCents(BigDecimal amount) {
        if (amount == null) {
            return null;
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("Amounts have at most 2 decimals, for example 24.99.");
        }
        try {
            return amount.movePointRight(2).intValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("That amount is too large.");
        }
    }
}
