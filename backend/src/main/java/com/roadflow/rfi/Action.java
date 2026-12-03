package com.roadflow.rfi;

import com.roadflow.error.AppException;
import java.util.List;
import java.util.stream.Collectors;

/** The whole state machine: who may do what, from which status, and where it leads. */
public enum Action {
    SUBMIT(Role.CONTRACTOR, Status.SUBMITTED, "submit", Status.DRAFT),
    SCHEDULE(Role.ENGINEER, Status.SCHEDULED, "schedule", Status.SUBMITTED),
    INSPECT(Role.ENGINEER, Status.INSPECTED, "inspect", Status.SCHEDULED),
    APPROVE(Role.ENGINEER, Status.APPROVED, "approve", Status.INSPECTED),
    REJECT(Role.ENGINEER, Status.REJECTED, "reject", Status.INSPECTED),
    PARTLY_APPROVE(Role.ENGINEER, Status.PARTLY_APPROVED, "partly approve", Status.INSPECTED),
    /** Withdraws an approval, for example after a failed lab test. */
    REVOKE(Role.ENGINEER, Status.REVOKED, "revoke the approval of",
            Status.APPROVED, Status.PARTLY_APPROVED),
    /** Leaves the old revision unchanged and creates a new one in {@code to}. */
    REVISE(Role.CONTRACTOR, Status.DRAFT, "revise", Status.REJECTED, Status.REVOKED);

    private final Role role;
    private final Status to;
    private final String verb;
    private final List<Status> from;

    Action(Role role, Status to, String verb, Status... from) {
        this.role = role;
        this.to = to;
        this.verb = verb;
        this.from = List.of(from);
    }

    public Status to() {
        return to;
    }

    public boolean allows(Role actor, Status current) {
        return actor == role && from.contains(current);
    }

    public void requireRole(Role actor) {
        if (actor != role) {
            throw AppException.forbidden(
                    "Only the " + role.name().toLowerCase() + " role can " + verb + " an RFI");
        }
    }

    public void requireStatus(Status current) {
        if (!from.contains(current)) {
            throw AppException.conflict("Cannot " + verb + " an RFI that is " + current.label()
                    + ". It must be "
                    + from.stream().map(Status::label).collect(Collectors.joining(" or ")));
        }
    }
}
