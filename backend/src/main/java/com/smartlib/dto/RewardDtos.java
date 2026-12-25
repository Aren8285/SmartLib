package com.smartlib.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.Instant;
import java.util.List;

/** Request/response shapes for the reward store. */
public final class RewardDtos {

    private RewardDtos() {
    }

    @Data
    public static class RewardItemDto {
        private String code;
        private String name;
        private String description;
        private int costPoints;
        private String category;
        private String fulfillment;
    }

    @Data
    public static class RewardStoreDto {
        private int balance;
        private List<RewardItemDto> items;
    }

    @Data
    public static class RedeemRewardRequest {
        @NotBlank(message = "Choose a reward to redeem.")
        private String rewardCode;

        /**
         * Client-generated idempotency key. A retry after a network failure
         * sends the same value so the points can never be deducted twice.
         */
        @NotBlank(message = "Missing request id.")
        @Size(min = 8, max = 64, message = "requestId must be 8-64 characters.")
        @Pattern(regexp = "[A-Za-z0-9-]+", message = "requestId contains invalid characters.")
        private String requestId;
    }

    @Data
    public static class RedemptionDto {
        private String id;
        private String requestId;
        private String rewardCode;
        private String rewardName;
        private int costPoints;
        private String status;
        private String fulfillment;
        private String code;
        private Instant redeemedAt;
    }

    @Data
    public static class RedeemResultDto {
        private RedemptionDto redemption;
        private int balance;
        /** True when the same requestId was retried and the existing redemption is returned. */
        private boolean replayed;
    }
}
