package com.smartlib.repository;

import com.smartlib.model.DigitalResource;
import com.smartlib.model.ResourceScope;
import com.smartlib.model.ResourceType;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface DigitalResourceRepository extends MongoRepository<DigitalResource, String> {

    List<DigitalResource> findByBookIdAndActiveTrueOrderByCreatedAtAsc(String bookId);

    List<DigitalResource> findBySubjectAndActiveTrueOrderByCreatedAtAsc(String subject);

    boolean existsByBookIdAndActiveTrue(String bookId);

    boolean existsBySubjectAndActiveTrue(String subject);

    boolean existsByUrlAndBookId(String url, String bookId);

    boolean existsByUrlAndSubject(String url, String subject);

    boolean existsByUrlAndBookIdAndIdNot(String url, String bookId, String id);

    boolean existsByUrlAndSubjectAndIdNot(String url, String subject, String id);

    long countByActiveTrue();

    long countByTypeAndActiveTrue(ResourceType type);

    long countByScopeAndActiveTrue(ResourceScope scope);

    List<DigitalResource> findTop5ByActiveTrueOrderByClickCountDesc();
}
