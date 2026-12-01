package com.smartlib.dto;

import com.smartlib.model.ResourceScope;
import com.smartlib.model.ResourceType;
import lombok.Data;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Request/response shapes for SmartBridge. */
public final class BridgeDtos {

    private BridgeDtos() {
    }

    @Data
    public static class ResourceRequest {
        private String title;
        private String description;
        private ResourceType type;
        private String url;
        private String source;
        private ResourceScope scope;
        private String bookId;
        private String subject;
    }

    @Data
    public static class ResourceResponse {
        private String id;
        private String title;
        private String description;
        private ResourceType type;
        private String url;
        private String source;
        private ResourceScope scope;
        private String bookId;
        private String bookTitle;
        private String subject;
        private String addedBy;
        private Instant createdAt;
        private boolean active;
        private int clickCount;
    }

    @Data
    public static class StudentResourceItem {
        /** RESOURCE or AVAILABLE_BOOK. */
        private String kind;
        private String id;
        private String resourceId;
        private String title;
        private String description;
        private ResourceType type;
        private String url;
        private String source;
        private ResourceScope scope;
        private String bookId;
        private String bookTitle;
        private String subject;
        private long availableCopies;
        private boolean alreadyRead;
    }

    @Data
    public static class ForBookResponse {
        private String bookId;
        private String bookTitle;
        private String message;
        private List<StudentResourceItem> items;
    }

    @Data
    public static class Suggestion {
        private String title;
        private String author;
        private String url;
        private String source = "Open Library";
        private String confidence;
    }

    @Data
    public static class SuggestResponse {
        private List<Suggestion> suggestions = List.of();
        private String message;
    }

    @Data
    public static class OpenedResourceResponse {
        private String url;
    }

    @Data
    public static class MarkReadResponse {
        private int pointsAwarded;
        private int totalPoints;
        private String message;
    }

    @Data
    public static class MyReadResponse {
        private String resourceId;
        private String title;
        private ResourceType type;
        private String url;
        private String source;
        private String bookId;
        private String bookTitle;
        private String subject;
        private Instant readDate;
        private int pointsAwarded;
    }

    @Data
    public static class OpenedResource {
        private String id;
        private String title;
        private ResourceType type;
        private int clickCount;
    }

    @Data
    public static class CurationItem {
        private String bookId;
        private String title;
        private String subject;
        private long waitlistSize;
    }

    @Data
    public static class StatsResponse {
        private Map<String, Long> byType;
        private List<OpenedResource> mostOpened;
        private long booksWithResources;
        private List<CurationItem> curationTodo;
    }
}
