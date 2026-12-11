package dev.saul.agent.order;

import static org.assertj.core.api.Assertions.assertThat;

import dev.saul.agent.order.OrderService.OrderStatusView;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Needs Docker. Runs the real migrations (no demo seed) against Postgres with a fixed clock.
@Testcontainers
class OrderServiceTest {

    @Container
    static final PostgreSQLContainer DB = new PostgreSQLContainer("pgvector/pgvector:pg17");

    static final LocalDate TODAY = LocalDate.of(2026, 12, 15);
    static OrderService service;

    @BeforeAll
    static void setUp() {
        var dataSource = new DriverManagerDataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load()
                .migrate();
        var jdbc = JdbcClient.create(dataSource);
        insert(jdbc, "ORD-1001", "IN_TRANSIT", TODAY.minusDays(3)); // late
        insert(jdbc, "ORD-1002", "CREATED", TODAY.minusDays(1)); // late, most recent
        insert(jdbc, "ORD-1003", "SHIPPED", TODAY.minusDays(9)); // late, oldest
        insert(jdbc, "ORD-1004", "IN_TRANSIT", TODAY); // due today: not late
        insert(jdbc, "ORD-1005", "DELIVERED", TODAY.minusDays(5)); // delivered: never late
        insert(jdbc, "ORD-1006", "CANCELLED", TODAY.minusDays(5)); // cancelled: never late
        service = new OrderService(jdbc, Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void appliesTheLateRule() {
        assertThat(service.findByOrderNumber("ORD-1001"))
                .get()
                .extracting(OrderStatusView::late)
                .isEqualTo(true);
        for (String notLate : new String[] {"ORD-1004", "ORD-1005", "ORD-1006"}) {
            assertThat(service.findByOrderNumber(notLate))
                    .get()
                    .extracting(OrderStatusView::late)
                    .isEqualTo(false);
        }
    }

    @Test
    void returnsTheOrderView() {
        var order = service.findByOrderNumber("ORD-1005").orElseThrow();
        assertThat(order.status()).isEqualTo("DELIVERED");
        assertThat(order.carrier()).isEqualTo("UPS");
        assertThat(order.deliveredOn()).isNotNull();
        assertThat(service.findByOrderNumber("ORD-9999")).isEmpty();
    }

    @Test
    void listsLateOrdersMostRecentFirstWithTotal() {
        var late = service.findLate(2);
        assertThat(late.totalLate()).isEqualTo(3);
        assertThat(late.orders()).extracting(OrderStatusView::orderNumber).containsExactly("ORD-1002", "ORD-1001");
    }

    private static void insert(JdbcClient jdbc, String number, String status, LocalDate expected) {
        jdbc.sql("""
                        insert into orders (order_number, customer_name, carrier, status, total_cents,
                                            expected_delivery_date, delivered_at)
                        values (:number, 'Test Customer', 'UPS', :status, 5000, :expected,
                                case when :status = 'DELIVERED' then now() end)""")
                .param("number", number)
                .param("status", status)
                .param("expected", expected)
                .update();
    }
}
