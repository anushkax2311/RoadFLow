package com.roadflow.rfi;

import java.time.Instant;
import java.util.List;

/** One revision of an RFI as shown to a user. Send {@code version} back with every action. */
public record RevisionView(
        long id,
        long rfiId,
        String reference,
        String packageCode,
        String layerCode,
        int revNo,
        String from,
        String to,
        Status status,
        long version,
        String contractorName,
        Instant submittedAt,
        Instant scheduledFor,
        Instant inspectedAt,
        Instant decidedAt,
        String rejectionCategory,
        String rejectionNote,
        String approvedFrom,
        String approvedTo,
        /** Stretches no longer supported by the layers below; null if there are none. */
        String atRisk,
        /** Why this revision's approval was revoked, if it was. */
        String revocationNote,
        /** Why the earlier revision that this one corrects was rejected or revoked. */
        String correctionReason,
        List<Action> allowedActions) {}
