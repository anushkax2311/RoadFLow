package com.roadflow.rfi;

public enum Status {
    DRAFT("Draft"),
    SUBMITTED("Submitted"),
    SCHEDULED("Scheduled"),
    INSPECTED("Inspected"),
    APPROVED("Approved"),
    REJECTED("Rejected"),
    PARTLY_APPROVED("Partly approved"),
    /** The approval was withdrawn after a failed test. */
    REVOKED("Revoked");

    private final String label;

    Status(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
