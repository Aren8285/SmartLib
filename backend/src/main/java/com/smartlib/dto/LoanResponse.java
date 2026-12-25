package com.smartlib.dto;

import com.smartlib.model.LoanStatus;
import lombok.Data;

import java.time.Instant;

@Data
public class LoanResponse {
    private String id;
    private String studentId;
    private String studentName;
    private String bookId;
    private String bookTitle;
    private String copyId;
    private LoanStatus status;
    private Instant requestDate;
    private Instant issueDate;
    private Instant dueDate;
    private Instant returnDate;
    private Instant pickupDeadline;
    private Integer queuePosition;
    /** Number of students ahead of this WAITLISTED loan in the FIFO queue. */
    private Integer queueAhead;
    /** Estimated wait in days (anonymous estimate, see WaitlistService). */
    private Double estimatedWaitDays;
    private Instant estimatedReadyAt;
    private Double accruedFine;
    private FineDto fine;
    private int renewalCount;
    private int renewalLimit;
    private boolean canRenew;
    /** True when a WAITLISTED request has a book- or subject-scoped SmartBridge link. */
    private boolean bridgeAvailable;
    private String message;
}

