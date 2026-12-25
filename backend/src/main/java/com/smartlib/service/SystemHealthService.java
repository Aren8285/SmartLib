package com.smartlib.service;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoIterable;
import com.smartlib.config.AppProperties;
import com.smartlib.dto.InvariantViolation;
import com.smartlib.dto.SystemHealthDto;
import com.smartlib.dto.SystemHealthDto.Algorithm;
import com.smartlib.dto.SystemHealthDto.CollectionInfo;
import com.smartlib.dto.SystemHealthDto.DatabaseDto;
import com.smartlib.dto.SystemHealthDto.IndexInfo;
import com.smartlib.dto.SystemHealthDto.Integration;
import com.smartlib.dto.SystemHealthDto.InvariantSummary;
import com.smartlib.dto.SystemHealthDto.MaintenanceJob;
import com.smartlib.dto.SystemHealthDto.MemoryDto;
import com.smartlib.dto.SystemHealthDto.Optimization;
import com.smartlib.dto.SystemHealthDto.RuntimeDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Librarian-only health checkup: runtime, database connectivity and counts,
 * indexes, scheduled maintenance jobs, data consistency, configuration and the
 * algorithms the app relies on.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SystemHealthService {

    private final MongoTemplate mongoTemplate;
    private final InvariantService invariantService;
    private final AppProperties app;

    public SystemHealthDto check() {
        SystemHealthDto dto = new SystemHealthDto();
        dto.setCheckedAt(Instant.now());
        dto.setAppName("SmartLib");
        dto.setJavaVersion(System.getProperty("java.version", "unknown"));
        dto.setOsName(System.getProperty("os.name", "unknown")
                + " " + System.getProperty("os.arch", ""));
        dto.setUptimeSeconds(ManagementFactory.getRuntimeMXBean().getUptime() / 1000);

        DatabaseDto db = databaseHealth();
        dto.setDatabase(db);

        Runtime rt = Runtime.getRuntime();
        long max = rt.maxMemory();
        long used = rt.totalMemory() - rt.freeMemory();
        MemoryDto memory = new MemoryDto();
        memory.setUsedMb(used / (1024 * 1024));
        memory.setMaxMb(max / (1024 * 1024));
        memory.setFreeMb(Math.max(0, max - used) / (1024 * 1024));
        memory.setUsagePercent(max > 0 ? (int) Math.round((used * 100.0) / max) : 0);
        dto.setMemory(memory);

        RuntimeDto runtime = new RuntimeDto();
        runtime.setProcessors(rt.availableProcessors());
        runtime.setThreads(ManagementFactory.getThreadMXBean().getThreadCount());
        dto.setRuntime(runtime);

        InvariantSummary invariants = checkInvariants();
        dto.setInvariants(invariants);
        dto.setMaintenance(maintenanceJobs());
        dto.setIntegrations(integrations());
        dto.setIndexes(indexes());
        dto.setConfiguration(configuration());
        dto.setOptimizations(optimizations());
        dto.setAlgorithms(algorithms());

        if (!"UP".equals(db.getStatus())) {
            dto.setStatus("DOWN");
        } else if (invariants.getCount() > 0) {
            dto.setStatus("DEGRADED");
        } else {
            dto.setStatus("UP");
        }
        return dto;
    }

    private DatabaseDto databaseHealth() {
        DatabaseDto db = new DatabaseDto();
        db.setName(safeDbName());
        long start = System.nanoTime();
        try {
            Document ping = mongoTemplate.executeCommand(new Document("ping", 1));
            Object ok = ping == null ? null : ping.get("ok");
            boolean healthy = ok instanceof Number n ? n.doubleValue() == 1.0 : ok != null;
            db.setStatus(healthy ? "UP" : "DOWN");
            db.setPingMs(Math.max(0, (System.nanoTime() - start) / 1_000_000));
        } catch (Exception e) {
            db.setStatus("DOWN");
            db.setPingMs(-1);
            log.warn("Database health ping failed: {}", e.getMessage());
        }

        List<CollectionInfo> collections = new ArrayList<>();
        try {
            Set<String> names = new TreeSet<>(mongoTemplate.getCollectionNames());
            for (String name : names) {
                if (name.startsWith("system.")) {
                    continue;
                }
                CollectionInfo info = new CollectionInfo();
                info.setName(name);
                try {
                    info.setDocuments(mongoTemplate.getCollection(name).estimatedDocumentCount());
                } catch (Exception e) {
                    info.setDocuments(0);
                }
                collections.add(info);
            }
        } catch (Exception e) {
            log.warn("Could not list collections for health check: {}", e.getMessage());
        }
        db.setCollections(collections);
        return db;
    }

    private String safeDbName() {
        try {
            return mongoTemplate.getDb().getName();
        } catch (Exception e) {
            return "unknown";
        }
    }

    private InvariantSummary checkInvariants() {
        InvariantSummary summary = new InvariantSummary();
        try {
            List<InvariantViolation> violations = invariantService.check();
            summary.setViolations(violations);
            summary.setCount(violations.size());
            summary.setStatus(violations.isEmpty() ? "OK" : "ATTENTION");
        } catch (Exception e) {
            summary.setViolations(List.of(new InvariantViolation("CHECK_FAILED",
                    "Invariant check could not run: " + e.getMessage())));
            summary.setCount(1);
            summary.setStatus("ERROR");
        }
        return summary;
    }

    private List<MaintenanceJob> maintenanceJobs() {
        List<MaintenanceJob> jobs = new ArrayList<>();
        AppProperties.Scheduler s = app.getScheduler();
        jobs.add(job("Pickup expiry", "Every " + (s.getExpiryCheckMs() / 1000) + " s",
                "Expires READY_FOR_PICKUP loans past their deadline and promotes the next waiting student."));
        jobs.add(job("Overdue detection", "Every " + (s.getOverdueCheckMs() / 1000) + " s",
                "Moves ISSUED loans past their due date to OVERDUE so fines start accruing."));
        jobs.add(job("Pickup and due reminders", "Every " + (s.getReminderCheckMs() / 1000) + " s",
                "Sends one-time in-app reminders when pickup is under 6 h away or a due date is under 24 h away."));
        jobs.add(job("Invariant self-check", "Daily at 04:00",
                "Checks the copy/loan/waitlist triangle and logs any violations."));
        jobs.add(job("Notification retention", "Mondays at 03:30",
                "Deletes notifications older than " + app.getNotificationRetentionDays() + " days."));
        jobs.add(job("Startup catch-up", "On every boot",
                "Runs expiry, overdue, reminders and the invariant check once after downtime."));
        return jobs;
    }

    private MaintenanceJob job(String name, String schedule, String detail) {
        MaintenanceJob job = new MaintenanceJob();
        job.setName(name);
        job.setSchedule(schedule);
        job.setDetail(detail);
        return job;
    }

    private List<Integration> integrations() {
        List<Integration> list = new ArrayList<>();
        list.add(integration("MongoDB", "In use",
                "Primary datastore at " + safeDbName() + " with automatic index creation on startup."));
        list.add(integration("Open Library", app.getBridge().isOpenlibraryEnabled() ? "Enabled" : "Disabled",
                app.getBridge().getOpenlibraryBaseUrl() + " — public edition lookup for SmartBridge, timeout "
                        + app.getBridge().getOpenlibraryTimeoutMs() + " ms."));
        list.add(integration("JWT authentication", "Enabled",
                "HS256 tokens, " + app.getJwt().getExpirationMinutes() + " minute lifetime, BCrypt password hashes."));
        list.add(integration("Login rate limiter", app.getRateLimit().isEnabled() ? "Enabled" : "Disabled",
                app.getRateLimit().getAttemptsPerMinute()
                        + " attempts per minute per IP for login and register."));
        list.add(integration("CORS", "Enabled", "Allowed origins: " + app.getCors().getAllowedOrigins()));
        return list;
    }

    private Integration integration(String name, String status, String detail) {
        Integration item = new Integration();
        item.setName(name);
        item.setStatus(status);
        item.setDetail(detail);
        return item;
    }

    private List<IndexInfo> indexes() {
        List<IndexInfo> list = new ArrayList<>();
        try {
            Set<String> names = new TreeSet<>(mongoTemplate.getCollectionNames());
            for (String name : names) {
                if (name.startsWith("system.")) {
                    continue;
                }
                try {
                    MongoCollection<Document> collection = mongoTemplate.getCollection(name);
                    MongoIterable<Document> cursor = collection.listIndexes();
                    List<String> indexNames = new ArrayList<>();
                    for (Document index : cursor) {
                        Object key = index.get("name");
                        if (key != null) {
                            indexNames.add(String.valueOf(key));
                        }
                    }
                    IndexInfo info = new IndexInfo();
                    info.setCollection(name);
                    info.setNames(indexNames);
                    if (!indexNames.isEmpty()) {
                        list.add(info);
                    }
                } catch (Exception ignored) {
                    // Collection missing or not readable: skip it.
                }
            }
        } catch (Exception e) {
            log.warn("Could not list indexes for health check: {}", e.getMessage());
        }
        return list;
    }

    private Map<String, Object> configuration() {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("loanDays", app.getLoanDays());
        c.put("pickupDeadlineHours", app.getPickupDeadlineHours());
        c.put("finePerDay", app.getFinePerDay());
        c.put("lostBookFine", app.getLostBookFine());
        c.put("damagedBookFine", app.getDamagedBookFine());
        c.put("onTimeReturnPoints", app.getOnTimeReturnPoints());
        c.put("reflectionPoints", app.getReflectionPoints());
        c.put("reflectionMinLength", app.getReflectionMinLength());
        c.put("maxActiveLoans", app.getMaxActiveLoans());
        c.put("maxRenewals", app.getMaxRenewals());
        c.put("maxWaitlistEntries", app.getMaxWaitlistEntries());
        c.put("recommendationLimit", app.getRecommendationLimit());
        c.put("notificationRetentionDays", app.getNotificationRetentionDays());
        c.put("bridgePointsPerResource", app.getBridge().getPointsPerResource());
        c.put("bridgeMaxPointsPerDay", app.getBridge().getMaxPointsPerDay());
        c.put("openLibraryEnabled", app.getBridge().isOpenlibraryEnabled());
        c.put("rateLimitEnabled", app.getRateLimit().isEnabled());
        c.put("rateLimitAttemptsPerMinute", app.getRateLimit().getAttemptsPerMinute());
        c.put("seedDemo", app.isSeedDemo());
        return c;
    }

    private List<Optimization> optimizations() {
        List<Optimization> list = new ArrayList<>();
        list.add(optimization("Leaderboard query", "Compound index user_role_points_name_idx (role, points desc, name).",
                "Ranking reads index order directly instead of scanning and sorting every user in memory."));
        list.add(optimization("Waitlist lookups", "Indexes on (bookId, status, joinedAt), (studentId, bookId, status) and loanId.",
                "FIFO position, duplicate checks and estimate queries become index range scans."));
        list.add(optimization("Loan job and desk queries", "Compound indexes on (copyId, status) and (bookId, status).",
                "Invariant checks, delete guards and status jobs use index lookups."));
        list.add(optimization("Waitlist admin view", "One ordered query with positions computed in memory plus one batched user lookup.",
                "Removed the N+1 pattern of counting and fetching the student per queue row."));
        list.add(optimization("Reports", "MongoDB aggregation pipeline ($match, $group, $lookup) with date-bounded matches.",
                "Aggregation runs inside the database instead of loading all documents into the app."));
        list.add(optimization("Redemption writes", "Unique index on redemptions.requestId plus atomic conditional point updates.",
                "Retries are idempotent and the balance can never go negative."));
        return list;
    }

    private Optimization optimization(String area, String change, String benefit) {
        Optimization o = new Optimization();
        o.setArea(area);
        o.setChange(change);
        o.setBenefit(benefit);
        return o;
    }

    private List<Algorithm> algorithms() {
        List<Algorithm> list = new ArrayList<>();
        list.add(algorithm("B-tree index scan", "MongoDB compound indexes",
                "Equality filters and sorted order are served by B-tree indexes (O(log n) seek + sorted scan)."));
        list.add(algorithm("FIFO queue with atomic findAndModify", "WaitlistService.releaseCopy",
                "Claims the oldest WAITING entry in one atomic write; simultaneous returns cannot promote twice."));
        list.add(algorithm("Optimistic conditional update", "LoanService.transition",
                "Each state change matches the expected status; zero matches returns 409, preventing double actions."));
        list.add(algorithm("Atomic balance guard", "Points award and reward redemption",
                "$gte guard and $inc deduction in one write; requestId replay prevents double charges."));
        list.add(algorithm("Wave-based wait estimate", "WaitlistService.buildEstimate",
                "ceil(position / usable copies) waves × average completed wait (or the 14-day loan period)."));
        list.add(algorithm("Scoring and ranking", "RecommendationService",
                "Subject affinity, peer signal and availability weights choose suggestions; popularity fallback for cold start."));
        return list;
    }

    private Algorithm algorithm(String name, String where, String detail) {
        Algorithm a = new Algorithm();
        a.setName(name);
        a.setWhere(where);
        a.setDetail(detail);
        return a;
    }
}
