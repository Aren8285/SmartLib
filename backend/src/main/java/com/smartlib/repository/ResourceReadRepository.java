package com.smartlib.repository;

import com.smartlib.model.ResourceRead;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ResourceReadRepository extends MongoRepository<ResourceRead, String> {

    Optional<ResourceRead> findByStudentIdAndResourceId(String studentId, String resourceId);

    boolean existsByStudentIdAndResourceId(String studentId, String resourceId);

    List<ResourceRead> findByStudentIdOrderByReadDateDesc(String studentId);

    List<ResourceRead> findByStudentIdAndReadDateGreaterThanEqual(String studentId, Instant from);

    List<ResourceRead> findByStudentIdAndResourceIdIn(String studentId, Collection<String> resourceIds);

    long countByStudentId(String studentId);
}
