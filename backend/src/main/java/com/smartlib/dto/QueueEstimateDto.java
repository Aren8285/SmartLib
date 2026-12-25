package com.smartlib.dto;

import lombok.Data;

import java.time.Instant;

/**
 * Student-facing wait estimate for one book. Only anonymous counts and times
 * are exposed: never names, ids or any other detail of queued students.
 */
@Data
public class QueueEstimateDto {
    private String bookId;
    /** True when the caller currently has a WAITING entry for this book. */
    private boolean inQueue;
    /** Caller's 1-based queue position, or null when the caller is not in the queue. */
    private Integer position;
    /** People ahead of the caller (or ahead of a new joiner when not in the queue). */
    private int aheadCount;
    private long queueLength;
    /** Copies that can still circulate (excludes LOST and DAMAGED copies). */
    private long copies;
    private long availableCopies;
    /** Average hold time used for the estimate, in days. */
    private double holdDays;
    /** Number of completed queue requests used for the average wait; 0 means the loan period was used. */
    private int sampleSize;
    /** Null when the book has no usable copies, so no wait time can be estimated. */
    private Double estimatedWaitDays;
    private Instant estimatedReadyAt;
    /** Plain-English explanation of how the estimate was calculated. */
    private String basis;
}
