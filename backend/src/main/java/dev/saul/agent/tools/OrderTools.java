package dev.saul.agent.tools;

import dev.saul.agent.order.OrderService;
import dev.saul.agent.order.OrderService.LateOrders;
import dev.saul.agent.order.OrderService.OrderStatusView;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

// ponytail: errors are thrown as IllegalArgumentException; Spring AI sends only the message
// back to the model (spring.ai.tools.throw-exception-on-error=false, the default).
@Component
public class OrderTools {

    static final int DEFAULT_LATE_RESULTS = 10;
    static final int MAX_LATE_RESULTS = 50;
    private static final Pattern ORDER_NUMBER = Pattern.compile("ORD-\\d{4,6}");

    private final OrderService orders;

    OrderTools(OrderService orders) {
        this.orders = orders;
    }

    @Tool(description = """
            Get the current state of one order: status, carrier, expected delivery date, delivery date \
            and whether it is late. Use it whenever the user asks about a specific order.""")
    public OrderStatusView getOrderStatus(
            @ToolParam(description = "The order number, for example ORD-1042") String orderNumber) {
        String number = orderNumber(orderNumber);
        return orders.findByOrderNumber(number)
                .orElseThrow(() -> new IllegalArgumentException("Order " + number + " not found."));
    }

    /** Normalizes and checks an order number from the model, before any query runs. */
    static String orderNumber(String raw) {
        String number = raw == null ? "" : raw.strip().toUpperCase(Locale.ROOT);
        if (!ORDER_NUMBER.matcher(number).matches()) {
            throw new IllegalArgumentException(
                    "Order numbers look like ORD-1042. Ask the user for the correct order number.");
        }
        return number;
    }

    @Tool(description = """
            List orders that are late: not delivered or cancelled, with an expected delivery date before \
            today. Returns the total number of late orders and the most recent ones first.""")
    public LateOrders listLateOrders(
            @ToolParam(required = false, description = "How many orders to return, 1 to 50. Default 10.")
                    Integer limit) {
        int n = limit == null ? DEFAULT_LATE_RESULTS : limit;
        if (n < 1 || n > MAX_LATE_RESULTS) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_LATE_RESULTS + ".");
        }
        return orders.findLate(n);
    }
}
