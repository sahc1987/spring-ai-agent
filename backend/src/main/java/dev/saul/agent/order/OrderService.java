package dev.saul.agent.order;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class OrderService {

    /** What the agent may see about an order: no customer name or tracking number. */
    public record OrderStatusView(
            String orderNumber,
            String status,
            String carrier,
            LocalDate expectedDeliveryDate,
            LocalDate deliveredOn,
            boolean late) {}

    public record LateOrders(int totalLate, List<OrderStatusView> orders) {}

    // The one definition of "late"; both queries use it.
    private static final String LATE = "status not in ('DELIVERED', 'CANCELLED') and expected_delivery_date < :today";
    private static final String SELECT_VIEW = "select order_number, status, carrier, expected_delivery_date,"
            + " delivered_at::date as delivered_on, (" + LATE + ") as late from orders";

    private final JdbcClient jdbc;
    private final Clock clock;

    public OrderService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public Optional<OrderStatusView> findByOrderNumber(String orderNumber) {
        return jdbc.sql(SELECT_VIEW + " where order_number = :orderNumber")
                .param("orderNumber", orderNumber)
                .param("today", LocalDate.now(clock))
                .query(OrderStatusView.class)
                .optional();
    }

    /** Late orders, most recent expected date first, plus how many are late in total. */
    public LateOrders findLate(int limit) {
        LocalDate today = LocalDate.now(clock);
        List<OrderStatusView> orders = jdbc.sql(SELECT_VIEW + " where " + LATE
                        + " order by expected_delivery_date desc, order_number limit :limit")
                .param("today", today)
                .param("limit", limit)
                .query(OrderStatusView.class)
                .list();
        int total = jdbc.sql("select count(*) from orders where " + LATE)
                .param("today", today)
                .query(Integer.class)
                .single();
        return new LateOrders(total, orders);
    }
}
