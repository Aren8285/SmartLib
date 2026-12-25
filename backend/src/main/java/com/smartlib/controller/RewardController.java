package com.smartlib.controller;

import com.smartlib.dto.RewardDtos.RedeemResultDto;
import com.smartlib.dto.RewardDtos.RedeemRewardRequest;
import com.smartlib.dto.RewardDtos.RedemptionDto;
import com.smartlib.dto.RewardDtos.RewardStoreDto;
import com.smartlib.service.RewardService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Reward store: the catalogue plus the signed-in student's redemptions. */
@RestController
@RequestMapping("/api/rewards")
@RequiredArgsConstructor
public class RewardController {

    private final RewardService rewardService;

    @GetMapping
    public RewardStoreDto store(Authentication authentication) {
        return rewardService.store(authentication.getName());
    }

    @PostMapping("/redeem")
    @PreAuthorize("hasRole('STUDENT')")
    public RedeemResultDto redeem(Authentication authentication,
                                  @Valid @RequestBody RedeemRewardRequest request) {
        return rewardService.redeem(authentication.getName(), request);
    }

    @GetMapping("/redemptions")
    public List<RedemptionDto> myRedemptions(Authentication authentication) {
        return rewardService.myRedemptions(authentication.getName());
    }
}
