package com.smartlib.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * A librarian-curated link to a legal, free digital resource. SmartLib stores
 * links only; it never hosts or uploads files for this feature.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "digitalResources")
@CompoundIndex(name = "digital_resource_book_active_idx", def = "{'bookId': 1, 'active': 1}")
@CompoundIndex(name = "digital_resource_subject_active_idx", def = "{'subject': 1, 'active': 1}")
public class DigitalResource {

    @Id
    private String id;

    private String title;
    private String description;
    private ResourceType type;
    private String url;
    private String source;
    private ResourceScope scope;

    /** Set when scope is BOOK. */
    private String bookId;

    /** Set when scope is SUBJECT. */
    private String subject;

    private String addedBy;
    private Instant createdAt;

    @Builder.Default
    private boolean active = true;

    @Builder.Default
    private int clickCount = 0;
}
