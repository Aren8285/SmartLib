package com.smartlib.dto;

import lombok.Data;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Shape of the librarian-only system health checkup. */
@Data
public class SystemHealthDto {
    /** UP, DEGRADED (data violations) or DOWN (database unreachable). */
    private String status;
    private Instant checkedAt;
    private String appName;
    private long uptimeSeconds;
    private String javaVersion;
    private String osName;

    private DatabaseDto database;
    private MemoryDto memory;
    private RuntimeDto runtime;
    private InvariantSummary invariants;
    private List<MaintenanceJob> maintenance;
    private List<Integration> integrations;
    private List<IndexInfo> indexes;
    private Map<String, Object> configuration;
    private List<Optimization> optimizations;
    private List<Algorithm> algorithms;

    @Data
    public static class CollectionInfo {
        private String name;
        private long documents;
    }

    @Data
    public static class DatabaseDto {
        private String status;
        private long pingMs;
        private String name;
        private List<CollectionInfo> collections;
    }

    @Data
    public static class MemoryDto {
        private long usedMb;
        private long maxMb;
        private long freeMb;
        private int usagePercent;
    }

    @Data
    public static class RuntimeDto {
        private int processors;
        private int threads;
    }

    @Data
    public static class InvariantSummary {
        private String status;
        private int count;
        private List<InvariantViolation> violations;
    }

    @Data
    public static class MaintenanceJob {
        private String name;
        private String schedule;
        private String detail;
    }

    @Data
    public static class Integration {
        private String name;
        private String status;
        private String detail;
    }

    @Data
    public static class IndexInfo {
        private String collection;
        private List<String> names;
    }

    @Data
    public static class Optimization {
        private String area;
        private String change;
        private String benefit;
    }

    @Data
    public static class Algorithm {
        private String name;
        private String where;
        private String detail;
    }
}
