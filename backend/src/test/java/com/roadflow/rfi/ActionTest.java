package com.roadflow.rfi;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.roadflow.error.AppException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The state machine, checked against every combination of role, status and action. */
class ActionTest {

    @Test
    void onlyTheListedTransitionsAreAllowed() {
        List<String> allowed = new ArrayList<>();
        for (Role role : Role.values()) {
            for (Status status : Status.values()) {
                for (Action action : Action.values()) {
                    if (action.allows(role, status)) {
                        allowed.add(role + " " + status + " " + action + " " + action.to());
                    }
                }
            }
        }
        assertEquals(
                List.of(
                        "CONTRACTOR DRAFT SUBMIT SUBMITTED",
                        "CONTRACTOR REJECTED REVISE DRAFT",
                        "CONTRACTOR REVOKED REVISE DRAFT",
                        "ENGINEER SUBMITTED SCHEDULE SCHEDULED",
                        "ENGINEER SCHEDULED INSPECT INSPECTED",
                        "ENGINEER INSPECTED APPROVE APPROVED",
                        "ENGINEER INSPECTED REJECT REJECTED",
                        "ENGINEER INSPECTED PARTLY_APPROVE PARTLY_APPROVED",
                        "ENGINEER APPROVED REVOKE REVOKED",
                        "ENGINEER PARTLY_APPROVED REVOKE REVOKED"),
                allowed);
    }

    @Test
    void wrongRoleIsForbidden() {
        AppException e = assertThrows(AppException.class,
                () -> Action.APPROVE.requireRole(Role.CONTRACTOR));
        assertEquals(403, e.status());
        assertDoesNotThrow(() -> Action.APPROVE.requireRole(Role.ENGINEER));
    }

    @Test
    void wrongStatusIsAConflictWithAReason() {
        AppException e = assertThrows(AppException.class,
                () -> Action.APPROVE.requireStatus(Status.SUBMITTED));
        assertEquals(409, e.status());
        assertEquals("Cannot approve an RFI that is Submitted. It must be Inspected",
                e.getMessage());
    }
}
