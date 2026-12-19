package dev.saul.agent.refund;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.saul.agent.refund.RefundService.RefundView;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Needs Docker. Real migrations (V1 seeds the users `employee` and `manager`); each test uses its own orders.
@Testcontainers
class RefundServiceTest {

    @Container
    static final PostgreSQLContainer DB = new PostgreSQLContainer("pgvector/pgvector:pg17");

    static JdbcClient jdbc;
    static RefundService service;

    @BeforeAll
    static void setUp() {
        var dataSource = new DriverManagerDataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load()
                .migrate();
        jdbc = JdbcClient.create(dataSource);
        for (int i = 1; i <= 11; i++) {
            jdbc.sql("""
                            insert into orders (order_number, customer_name, carrier, status, total_cents,
                                                expected_delivery_date)
                            values (:number, 'Test Customer', 'UPS', 'IN_TRANSIT', 5000, current_date)""").param("number", "ORD-" + (2000 + i)).update();
        }
        jdbc.sql("""
                        insert into orders (order_number, customer_name, carrier, status, total_cents,
                                            expected_delivery_date)
                        values ('ORD-2099', 'Test Customer', 'UPS', 'CANCELLED', 5000, current_date)""").update();
        service = new RefundService(jdbc);
    }

    @Test
    void cancelledOrdersCantBeRefunded() {
        assertStatus(() -> service.propose("employee", "ORD-2099", null, "x"), 409);
    }

    @Test
    void approvedRefundsNeverAddUpToMoreThanTheTotal() {
        // A full refund approved: nothing is left on the order
        long full = service.confirm(
                        "employee",
                        service.propose("employee", "ORD-2010", null, "x").id())
                .id();
        service.decide(full, "manager", true, null);
        assertStatus(() -> service.propose("employee", "ORD-2010", 100, "x"), 409);
        assertStatus(() -> service.propose("employee", "ORD-2010", null, "x"), 409);

        // A partial refund approved: only the rest can still be refunded
        long part = service.confirm(
                        "employee",
                        service.propose("employee", "ORD-2011", 3000, "x").id())
                .id();
        service.decide(part, "manager", true, null);
        assertStatus(() -> service.propose("employee", "ORD-2011", 2001, "x"), 400);
        assertThat(service.propose("employee", "ORD-2011", null, "x").amountCents())
                .as("no amount means what's left")
                .isEqualTo(2000);
    }

    @Test
    void storesNothingUntilTheUserConfirms() {
        var proposal = service.propose("employee", "ORD-2001", 1500, "Damaged");
        assertThat(count("refunds")).isZero();

        RefundView refund = service.confirm("employee", proposal.id());
        assertThat(refund.status()).isEqualTo("PENDING");
        assertThat(refund.amountCents()).isEqualTo(1500);
        assertThat(refund.requestedBy()).isEqualTo("employee");
        assertThat(events(refund.id())).isEqualTo("REQUESTED");
        assertThat(service.openProposal("employee")).isEmpty();
    }

    @Test
    void checksTheAmount() {
        assertStatus(() -> service.propose("employee", "ORD-2002", 0, "x"), 400);
        assertStatus(() -> service.propose("employee", "ORD-2002", 5001, "x"), 400);
        assertStatus(() -> service.propose("employee", "ORD-9999", 100, "x"), 404);
        assertThat(service.propose("employee", "ORD-2002", null, "x").amountCents())
                .as("no amount means the full total")
                .isEqualTo(5000);
    }

    @Test
    void allowsOnePendingRefundPerOrder() {
        service.confirm(
                "employee", service.propose("employee", "ORD-2003", 100, "x").id());
        assertStatus(() -> service.propose("manager", "ORD-2003", 100, "x"), 409);
    }

    @Test
    void onlyConfirmsYourOwnLatestProposal() {
        var proposal = service.propose("employee", "ORD-2004", 100, "x");
        assertStatus(() -> service.confirm("manager", proposal.id()), 404);
        assertStatus(() -> service.confirm("employee", UUID.randomUUID()), 404);
        service.cancelProposal("employee");
        assertStatus(() -> service.confirm("employee", proposal.id()), 404);
        assertThat(count("refunds where order_id = (select id from orders where order_number = 'ORD-2004')"))
                .isZero();
    }

    @Test
    void onlyAManagerWhoDidNotRequestItDecides() {
        long employees = service.confirm(
                        "employee",
                        service.propose("employee", "ORD-2005", 100, "x").id())
                .id();
        long managers = service.confirm(
                        "manager",
                        service.propose("manager", "ORD-2006", 100, "x").id())
                .id();

        assertStatus(() -> service.decide(employees, "employee", true, null), 403);
        assertStatus(() -> service.decide(managers, "manager", true, null), 403);

        RefundView approved = service.decide(employees, "manager", true, "Photos checked");
        assertThat(approved.status()).isEqualTo("APPROVED");
        assertThat(approved.decidedBy()).isEqualTo("manager");
        assertThat(events(employees)).isEqualTo("REQUESTED,APPROVED");
        assertStatus(() -> service.decide(employees, "manager", false, null), 409);
    }

    @Test
    void denyWritesAnEvent() {
        long id = service.confirm(
                        "employee",
                        service.propose("employee", "ORD-2007", 100, "x").id())
                .id();
        assertThat(service.decide(id, "manager", false, "Too late").status()).isEqualTo("DENIED");
        assertThat(events(id)).isEqualTo("REQUESTED,DENIED");
    }

    @Test
    void employeesSeeOnlyTheirOwnPendingRefunds() {
        service.confirm(
                "manager", service.propose("manager", "ORD-2008", 100, "x").id());
        service.confirm(
                "employee", service.propose("employee", "ORD-2009", 100, "x").id());
        assertThat(service.pending("employee")).allMatch(r -> r.requestedBy().equals("employee"));
        assertThat(service.pending("manager"))
                .extracting(RefundView::orderNumber)
                .contains("ORD-2008", "ORD-2009");
    }

    private static void assertStatus(Runnable call, int status) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(status));
    }

    private static long count(String fromWhere) {
        return jdbc.sql("select count(*) from " + fromWhere).query(Long.class).single();
    }

    private static String events(long refundId) {
        return jdbc.sql("select string_agg(event_type, ',' order by id) from refund_events where refund_id = :id")
                .param("id", refundId)
                .query(String.class)
                .single();
    }
}
