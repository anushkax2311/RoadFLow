package com.roadflow.rfi;

import java.time.Instant;

public record AuditEntry(
        long revisionId, String who, String field, String oldValue, String newValue, Instant at) {}
