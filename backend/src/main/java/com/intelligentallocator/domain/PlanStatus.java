package com.intelligentallocator.domain;

public enum PlanStatus { DRAFT, SUBMITTED, APPROVED, CHANGES_REQUESTED,
    /** The project was completed; the plan is closed and read-only. */ COMPLETED,
    /** The allocation was cancelled; the plan is closed and read-only. */ CANCELLED }
