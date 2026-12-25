package com.smartlib.model;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;

import java.time.Instant;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "users")
@CompoundIndex(name = "user_role_points_name_idx",
        def = "{'role': 1, 'points': -1, 'name': 1}")
public class User {

    @Id
    private String id;

    private String name;

    @Indexed(unique = true)
    private String email;

    private Role role;

    @Builder.Default
    private int points = 0;

    // Iteration 3: real authentication + preferences
    private String passwordHash;

    private List<String> preferredSubjects;

    private Instant createdAt;

    @Builder.Default
    private boolean active = true;
}

