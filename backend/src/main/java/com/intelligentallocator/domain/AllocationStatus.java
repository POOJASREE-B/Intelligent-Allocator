package com.intelligentallocator.domain;

import java.util.List;

public enum AllocationStatus {
    PROPOSED,    // employer asked; waiting for the employee
    ACCEPTED,
    DECLINED,
    CANCELLED,
    COMPLETED;

    /**
     * Statuses that hold part of an employee's weekly capacity. Only ACCEPTED: sending a request reserves nothing, so a person is never
     * blocked by an offer they have not answered, and several employers can ask for the same hours. Over-booking is caught when the person accepts.
     */
    public static final List<AllocationStatus> CAPACITY_HOLDING = List.of(ACCEPTED);

    /** Statuses that are still alive: a request waiting for an answer, or work in progress. These can be cancelled and block deleting the problem. */
    public static final List<AllocationStatus> OPEN = List.of(PROPOSED, ACCEPTED);
}
