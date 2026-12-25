package com.smartlib.controller;

import com.smartlib.dto.QueueEstimateDto;
import com.smartlib.dto.WaitlistEntryDto;
import com.smartlib.model.WaitlistEntry;
import com.smartlib.model.WaitlistStatus;
import com.smartlib.service.UserService;
import com.smartlib.service.WaitlistService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/waitlist")
@RequiredArgsConstructor
public class WaitlistController {

    private final WaitlistService waitlistService;
    private final UserService userService;

    /**
     * Anonymous wait estimate for one book. Any signed-in user may call it;
     * only counts and times are returned, never details of other students.
     */
    @GetMapping("/estimate/{bookId}")
    public QueueEstimateDto estimate(@PathVariable String bookId, Authentication authentication) {
        return waitlistService.estimateForStudent(bookId, authentication.getName());
    }

    /**
     * Ordered queue for one book (librarian view).
     *
     * <p>Optional filters: {@code q} matches the student name, {@code status}
     * is WAITING (default), FULFILLED, REMOVED or ALL, and {@code from}/{@code to}
     * bound the join time. Positions always refer to the full waiting queue, so
     * filtering never changes what position a student actually holds.</p>
     *
     * <p>Uses one ordered query and one batched name lookup instead of a count
     * query and a user lookup per row.</p>
     */
    @GetMapping("/book/{bookId}")
    @PreAuthorize("hasRole('LIBRARIAN')")
    public List<WaitlistEntryDto> forBook(
            @PathVariable String bookId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String status,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {

        WaitlistStatus wanted = parseStatus(status);
        List<WaitlistEntry> all = waitlistService.allForBook(bookId);

        // Positions are computed once from the full FIFO waiting order.
        Map<String, Integer> positions = new HashMap<>();
        int counter = 0;
        for (WaitlistEntry entry : all) {
            if (entry.getStatus() == WaitlistStatus.WAITING) {
                positions.put(entry.getId(), ++counter);
            }
        }

        List<WaitlistEntry> filtered = new ArrayList<>();
        for (WaitlistEntry entry : all) {
            if (wanted != null && entry.getStatus() != wanted) {
                continue;
            }
            if (from != null && (entry.getJoinedAt() == null || entry.getJoinedAt().isBefore(from))) {
                continue;
            }
            if (to != null && (entry.getJoinedAt() == null || entry.getJoinedAt().isAfter(to))) {
                continue;
            }
            filtered.add(entry);
        }

        Set<String> studentIds = filtered.stream()
                .map(WaitlistEntry::getStudentId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toCollection(HashSet::new));
        Map<String, String> names = userService.namesFor(studentIds);

        String nameFilter = StringUtils.hasText(q) ? q.trim().toLowerCase() : null;
        List<WaitlistEntryDto> result = new ArrayList<>();
        for (WaitlistEntry entry : filtered) {
            String studentName = names.getOrDefault(entry.getStudentId(), "Unknown");
            if (nameFilter != null && !studentName.toLowerCase().contains(nameFilter)) {
                continue;
            }
            WaitlistEntryDto dto = new WaitlistEntryDto();
            dto.setPosition(positions.getOrDefault(entry.getId(), 0));
            dto.setEntryId(entry.getId());
            dto.setStudentId(entry.getStudentId());
            dto.setLoanId(entry.getLoanId());
            dto.setJoinedAt(entry.getJoinedAt());
            dto.setStatus(entry.getStatus());
            dto.setStudentName(studentName);
            result.add(dto);
        }
        return result;
    }

    private WaitlistStatus parseStatus(String status) {
        if (!StringUtils.hasText(status) || "ALL".equalsIgnoreCase(status.trim())) {
            return null;
        }
        String value = status.trim().toUpperCase();
        try {
            return WaitlistStatus.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Unknown waitlist status: " + status + ". Use WAITING, FULFILLED, REMOVED or ALL.");
        }
    }
}
