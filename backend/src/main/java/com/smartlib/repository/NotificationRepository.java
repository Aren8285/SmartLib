package com.smartlib.repository;

import com.smartlib.model.Notification;
import com.smartlib.model.NotificationType;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.List;

public interface NotificationRepository extends MongoRepository<Notification, String> {

    List<Notification> findByUserIdOrderByCreatedAtDesc(String userId);

    List<Notification> findByUserIdAndReadFalseOrderByCreatedAtDesc(String userId);

    long countByUserIdAndReadFalse(String userId);

    boolean existsByUserIdAndTypeAndRelatedResourceId(
            String userId, NotificationType type, String relatedResourceId);

    long deleteByCreatedAtBefore(Instant cutoff);
}
