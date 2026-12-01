package com.smartlib.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/** One student's completion record for one SmartBridge resource. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "resourceReads")
@CompoundIndex(name = "resource_read_student_resource_idx",
        def = "{'studentId': 1, 'resourceId': 1}", unique = true)
@CompoundIndex(name = "resource_read_student_date_idx",
        def = "{'studentId': 1, 'readDate': 1}")
public class ResourceRead {

    @Id
    private String id;

    private String studentId;
    private String resourceId;
    private Instant readDate;
    private int pointsAwarded;
}
