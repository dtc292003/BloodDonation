package com.example.blooddonation.enums;

import java.util.Set;

public enum EventRegistrationStatus {
    PENDING, APPROVED, REJECTED, CANCELLED, CHECKED_IN;

    public static final Set<EventRegistrationStatus> OCCUPYING_STATUSES =
            Set.of(PENDING, APPROVED, CHECKED_IN);

    public boolean canCancel() {
        return this == PENDING || this == APPROVED;
    }
}