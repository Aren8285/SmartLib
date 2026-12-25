package com.smartlib.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/** One redeemed reward. The unique requestId makes retries idempotent. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "redemptions")
@CompoundIndex(name = "redemption_user_created_idx", def = "{'userId': 1, 'redeemedAt': -1}")
public class RewardRedemption {

    @Id
    private String id;

    @Indexed(unique = true)
    private String requestId;

    private String userId;
    private String rewardCode;
    private String rewardName;
    private int costPoints;
    private String status;
    private String fulfillment;
    /** Pickup reference or voucher code shown to the student. */
    private String code;
    private Instant redeemedAt;
}
