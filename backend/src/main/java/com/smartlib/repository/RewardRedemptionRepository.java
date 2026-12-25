package com.smartlib.repository;

import com.smartlib.model.RewardRedemption;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface RewardRedemptionRepository extends MongoRepository<RewardRedemption, String> {

    Optional<RewardRedemption> findByRequestId(String requestId);

    List<RewardRedemption> findByUserIdOrderByRedeemedAtDesc(String userId);
}
