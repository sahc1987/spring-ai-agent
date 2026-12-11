package dev.saul.agent.refund;

import dev.saul.agent.refund.RefundService.RefundView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/refunds")
class RefundController {

    record ConfirmRequest(@NotNull UUID proposalId) {}

    record DecisionRequest(@Size(max = 500) String note) {}

    private final RefundService refunds;

    RefundController(RefundService refunds) {
        this.refunds = refunds;
    }

    /** The person confirms the refund the agent proposed; it becomes PENDING. */
    @PostMapping("/confirm")
    @ResponseStatus(HttpStatus.CREATED)
    RefundView confirm(@Valid @RequestBody ConfirmRequest req, Principal user) {
        return refunds.confirm(user.getName(), req.proposalId());
    }

    @DeleteMapping("/proposal")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(Principal user) {
        refunds.cancelProposal(user.getName());
    }

    @GetMapping("/pending")
    List<RefundView> pending(Principal user) {
        return refunds.pending(user.getName());
    }

    @PostMapping("/{id}/approve")
    RefundView approve(
            @PathVariable long id, @Valid @RequestBody(required = false) DecisionRequest req, Principal user) {
        return refunds.decide(id, user.getName(), true, req == null ? null : req.note());
    }

    @PostMapping("/{id}/deny")
    RefundView deny(@PathVariable long id, @Valid @RequestBody(required = false) DecisionRequest req, Principal user) {
        return refunds.decide(id, user.getName(), false, req == null ? null : req.note());
    }
}
