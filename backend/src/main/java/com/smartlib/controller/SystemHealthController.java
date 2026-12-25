package com.smartlib.controller;

import com.smartlib.dto.SystemHealthDto;
import com.smartlib.service.SystemHealthService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Librarian-only system health checkup: database, jobs, invariants, config and algorithms. */
@RestController
@RequestMapping("/api/system")
@RequiredArgsConstructor
public class SystemHealthController {

    private final SystemHealthService systemHealthService;

    @GetMapping("/health")
    @PreAuthorize("hasRole('LIBRARIAN')")
    public SystemHealthDto health() {
        return systemHealthService.check();
    }
}
