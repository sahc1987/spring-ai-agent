package dev.saul.agent.refund;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.NOT_FOUND;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Refunds only change records; no money moves. The agent can only propose a refund. It is stored when the person
 * confirms it, and only a manager who did not request it can approve or deny it.
 */
@Service
public class RefundService {

    /** A refund the agent proposed. Nothing is stored until the person confirms it. */
    public record Proposal(UUID id, String orderNumber, int amountCents, String reason) {}

    public record RefundView(
            long id,
            String orderNumber,
            int amountCents,
            String reason,
            String status,
            String requestedBy,
            String decidedBy,
            String decisionNote,
            OffsetDateTime createdAt,
            OffsetDateTime decidedAt) {}

    private record OrderRef(long id, int totalCents, String status) {}

    private static final Log log = LogFactory.getLog(RefundService.class);
    private static final String SELECT_VIEW = """
            select r.id, o.order_number, r.amount_cents, r.reason, r.status,
                   ru.username as requested_by, du.username as decided_by,
                   r.decision_note, r.created_at, r.decided_at
            from refunds r
            join orders o on o.id = r.order_id
            join users ru on ru.id = r.requested_by
            left join users du on du.id = r.decided_by""";

    // ponytail: in memory, one open proposal per user (a new one replaces the old), lost on restart.
    // Move to a table if proposals must survive restarts or the app runs as 2+ instances.
    private final Map<String, Proposal> proposals = new ConcurrentHashMap<>();
    private final JdbcClient jdbc;

    public RefundService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Checks the refund and keeps it for the user to confirm. A null amount means everything still refundable. */
    public Proposal propose(String username, String orderNumber, Integer amountCents, String reason) {
        int amount = check(findOrder(orderNumber), amountCents);
        var proposal = new Proposal(UUID.randomUUID(), orderNumber, amount, reason);
        proposals.put(username, proposal);
        return proposal;
    }

    public Optional<Proposal> openProposal(String username) {
        return Optional.ofNullable(proposals.get(username));
    }

    public void cancelProposal(String username) {
        proposals.remove(username);
    }

    /** Stores the user's own open proposal as a PENDING refund. The client only sends the id, never the amount. */
    @Transactional
    public RefundView confirm(String username, UUID proposalId) {
        Proposal proposal = proposals.get(username);
        if (proposal == null || !proposal.id().equals(proposalId)) {
            throw new ResponseStatusException(NOT_FOUND, "No refund is waiting for your confirmation.");
        }
        OrderRef order = findOrder(proposal.orderNumber());
        check(order, proposal.amountCents()); // another refund may have been approved since the proposal
        long id;
        try {
            id = jdbc.sql("""
                            insert into refunds (order_id, amount_cents, reason, requested_by)
                            values (:orderId, :amount, :reason, (select id from users where username = :username))
                            returning id""")
                    .param("orderId", order.id())
                    .param("amount", proposal.amountCents())
                    .param("reason", proposal.reason())
                    .param("username", username)
                    .query(Long.class)
                    .single();
        } catch (DuplicateKeyException e) { // two confirms at once: the partial unique index keeps one
            throw pendingExists();
        }
        addEvent(id, "REQUESTED", username, null);
        proposals.remove(username, proposal);
        return find(id);
    }

    /** Managers see every pending refund; employees see their own. */
    public List<RefundView> pending(String username) {
        return jdbc.sql(
                        SELECT_VIEW
                                + " where r.status = 'PENDING' and (:all or ru.username = :username) order by r.created_at desc")
                .param("all", isManager(username))
                .param("username", username)
                .query(RefundView.class)
                .list();
    }

    @Transactional
    public RefundView decide(long refundId, String username, boolean approve, String note) {
        if (!isManager(username)) {
            throw new ResponseStatusException(FORBIDDEN, "Only managers can approve or deny refunds.");
        }
        RefundView refund = find(refundId);
        if (!refund.status().equals("PENDING")) {
            throw new ResponseStatusException(CONFLICT, "This refund was already " + refund.status() + ".");
        }
        if (refund.requestedBy().equals(username)) {
            throw new ResponseStatusException(FORBIDDEN, "You can't decide a refund you requested.");
        }
        String status = approve ? "APPROVED" : "DENIED";
        int updated = jdbc.sql("""
                        update refunds
                        set status = :status, decided_by = (select id from users where username = :username),
                            decision_note = :note, decided_at = now(), updated_at = now()
                        where id = :id and status = 'PENDING'""")
                .param("status", status)
                .param("username", username)
                .param("note", note)
                .param("id", refundId)
                .update();
        if (updated == 0) { // another manager decided it in the meantime
            throw new ResponseStatusException(CONFLICT, "This refund was already decided.");
        }
        addEvent(refundId, status, username, note);
        return find(refundId);
    }

    /**
     * Returns the amount to refund: the one asked for, or everything still refundable when it's null. Approved refunds
     * count against the order total. A pending refund blocks new ones, so two refunds can never race for the rest.
     */
    private int check(OrderRef order, Integer amountCents) {
        if (order.status().equals("CANCELLED")) {
            throw new ResponseStatusException(CONFLICT, "A cancelled order can't be refunded.");
        }
        RefundTotals totals =
                jdbc.sql("""
                        select exists (select 1 from refunds where order_id = :id and status = 'PENDING') as pending,
                               (select coalesce(sum(amount_cents), 0) from refunds
                                where order_id = :id and status = 'APPROVED') as approved_cents""").param("id", order.id()).query(RefundTotals.class).single();
        if (totals.pending()) {
            throw pendingExists();
        }
        long left = order.totalCents() - totals.approvedCents();
        if (left <= 0) {
            throw new ResponseStatusException(CONFLICT, "This order was already fully refunded.");
        }
        int amount = amountCents == null ? (int) left : amountCents;
        if (amount <= 0) {
            throw new ResponseStatusException(BAD_REQUEST, "The refund amount must be more than 0.");
        }
        if (amount > left) {
            throw new ResponseStatusException(
                    BAD_REQUEST,
                    "The refund can't be more than what's left to refund on this order (" + left + " cents).");
        }
        return amount;
    }

    private record RefundTotals(boolean pending, long approvedCents) {}

    private static ResponseStatusException pendingExists() {
        return new ResponseStatusException(CONFLICT, "This order already has a pending refund.");
    }

    private OrderRef findOrder(String orderNumber) {
        return jdbc.sql("select id, total_cents, status from orders where order_number = :orderNumber")
                .param("orderNumber", orderNumber)
                .query(OrderRef.class)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Order " + orderNumber + " not found."));
    }

    private RefundView find(long id) {
        return jdbc.sql(SELECT_VIEW + " where r.id = :id")
                .param("id", id)
                .query(RefundView.class)
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Refund " + id + " not found."));
    }

    // The role comes from the database, so a check never depends on what the model or the client says.
    private boolean isManager(String username) {
        return jdbc.sql("select exists (select 1 from users where username = :username and role = 'MANAGER')")
                .param("username", username)
                .query(Boolean.class)
                .single();
    }

    private void addEvent(long refundId, String type, String username, String note) {
        jdbc.sql("""
                        insert into refund_events (refund_id, event_type, actor_id, note)
                        values (:refundId, :type, (select id from users where username = :username), :note)""")
                .param("refundId", refundId)
                .param("type", type)
                .param("username", username)
                .param("note", note)
                .update();
        log.info("Refund " + refundId + " " + type + " by " + username);
    }
}
