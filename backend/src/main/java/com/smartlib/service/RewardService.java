package com.smartlib.service;

import com.smartlib.dto.RewardDtos.RedeemResultDto;
import com.smartlib.dto.RewardDtos.RedeemRewardRequest;
import com.smartlib.dto.RewardDtos.RedemptionDto;
import com.smartlib.dto.RewardDtos.RewardItemDto;
import com.smartlib.dto.RewardDtos.RewardStoreDto;
import com.smartlib.exception.BusinessRuleException;
import com.smartlib.exception.ResourceNotFoundException;
import com.smartlib.model.RewardRedemption;
import com.smartlib.model.Role;
import com.smartlib.model.User;
import com.smartlib.repository.RewardRedemptionRepository;
import com.smartlib.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Reward store: students spend reading points on accessories and gift cards.
 *
 * <p>Safeguards against double spending and network failures:</p>
 * <ul>
 *   <li>The balance check and deduction happen in one atomic conditional write
 *       ({@code _id + role + points >= cost} with {@code $inc -cost}). Two
 *       simultaneous redemptions cannot both pass the balance check.</li>
 *   <li>Every request carries a client idempotency key ({@code requestId}) with a
 *       unique index on the redemption. A retry after a lost response returns the
 *       original redemption instead of charging again.</li>
 *   <li>If saving the redemption fails, the points are refunded with a
 *       compensating {@code $inc +cost} write before the error is returned.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RewardService {

    private static final String REQUEST_ID_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final RewardRedemptionRepository redemptionRepository;
    private final MongoTemplate mongoTemplate;

    public record RewardItem(String code, String name, String description, int costPoints,
                             String category, String fulfillment) {
    }

    private static final List<RewardItem> CATALOGUE = List.of(
            new RewardItem("BOOKMARK_SET", "SmartLib bookmark set",
                    "Four brass-and-green reading room bookmarks.",
                    25, "Accessory", "Pick up at the library desk"),
            new RewardItem("NOTEBOOK", "SmartLib notebook",
                    "A5 lined notebook with the SmartLib crest.",
                    60, "Accessory", "Pick up at the library desk"),
            new RewardItem("TOTE_BAG", "SmartLib canvas tote",
                    "Sturdy canvas tote for your stack of books.",
                    100, "Accessory", "Pick up at the library desk"),
            new RewardItem("MUG", "Reading room mug",
                    "Ceramic mug for long study sessions.",
                    120, "Accessory", "Pick up at the library desk"),
            new RewardItem("CAFE_GIFT_50", "Campus café gift card (₹50)",
                    "Digital voucher code for the campus café.",
                    150, "Gift card", "Digital voucher code"),
            new RewardItem("BOOKSTORE_GIFT_100", "Campus bookstore gift card (₹100)",
                    "Digital voucher code for the campus bookstore.",
                    300, "Gift card", "Digital voucher code")
    );

    public RewardStoreDto store(String studentId) {
        User user = userRepository.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + studentId));
        RewardStoreDto dto = new RewardStoreDto();
        dto.setBalance(user.getPoints());
        dto.setItems(CATALOGUE.stream().map(this::toDto).collect(Collectors.toList()));
        return dto;
    }

    public List<RedemptionDto> myRedemptions(String studentId) {
        return redemptionRepository.findByUserIdOrderByRedeemedAtDesc(studentId).stream()
                .map(this::toDto)
                .collect(Collectors.toList());
    }

    public RedeemResultDto redeem(String studentId, RedeemRewardRequest request) {
        RewardItem item = findItem(request.getRewardCode());
        User user = userRepository.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + studentId));
        if (user.getRole() != Role.STUDENT) {
            throw new BusinessRuleException("Only students can redeem points.");
        }

        // Fast path: a retry of a request that already completed returns the same result.
        Optional<RewardRedemption> existing = redemptionRepository.findByRequestId(request.getRequestId());
        if (existing.isPresent()) {
            return replay(studentId, existing.get());
        }

        // Atomic check + deduction: no read-modify-write, so two parallel clicks cannot overspend.
        Query guard = Query.query(Criteria.where("_id").is(studentId)
                .and("role").is(Role.STUDENT)
                .and("points").gte(item.costPoints()));
        User afterDeduction = mongoTemplate.findAndModify(guard,
                new Update().inc("points", -item.costPoints()),
                FindAndModifyOptions.options().returnNew(true), User.class);
        if (afterDeduction == null) {
            int balance = userRepository.findById(studentId).map(User::getPoints).orElse(0);
            throw new BusinessRuleException("Not enough points. \"" + item.name() + "\" costs "
                    + item.costPoints() + " points, and your balance is " + balance + ".");
        }

        RewardRedemption redemption = RewardRedemption.builder()
                .requestId(request.getRequestId())
                .userId(studentId)
                .rewardCode(item.code())
                .rewardName(item.name())
                .costPoints(item.costPoints())
                .status("READY_FOR_PICKUP")
                .fulfillment(item.fulfillment())
                .code(newRedemptionCode(item))
                .redeemedAt(Instant.now())
                .build();
        try {
            redemption = redemptionRepository.save(redemption);
        } catch (DuplicateKeyException duplicate) {
            // Another identical retry won the race: refund this deduction and return the winner.
            refund(studentId, item.costPoints());
            RewardRedemption winner = redemptionRepository.findByRequestId(request.getRequestId())
                    .orElseThrow(() -> new BusinessRuleException(
                            "This request was already processed. Refresh your balance."));
            return replay(studentId, winner);
        } catch (RuntimeException e) {
            // Saving the record failed: give the points back so the student never loses them silently.
            refund(studentId, item.costPoints());
            log.error("Redemption save failed for student {} ({}); points refunded.",
                    studentId, item.code(), e);
            throw new BusinessRuleException(
                    "The redemption could not be recorded, so no points were taken. Please try again.");
        }

        log.info("Student {} redeemed {} for {} points (code {}).",
                studentId, item.code(), item.costPoints(), redemption.getCode());
        RedeemResultDto result = new RedeemResultDto();
        result.setRedemption(toDto(redemption));
        result.setBalance(afterDeduction.getPoints());
        result.setReplayed(false);
        return result;
    }

    private RedeemResultDto replay(String studentId, RewardRedemption existing) {
        if (!existing.getUserId().equals(studentId)) {
            throw new BusinessRuleException("This request id was already used.");
        }
        int balance = userRepository.findById(studentId).map(User::getPoints).orElse(0);
        RedeemResultDto result = new RedeemResultDto();
        result.setRedemption(toDto(existing));
        result.setBalance(balance);
        result.setReplayed(true);
        return result;
    }

    private void refund(String studentId, int points) {
        try {
            mongoTemplate.updateFirst(Query.query(Criteria.where("_id").is(studentId)),
                    new Update().inc("points", points), User.class);
        } catch (Exception e) {
            log.error("CRITICAL: could not refund {} points to student {}.", points, studentId, e);
        }
    }

    private RewardItem findItem(String code) {
        if (code == null || code.isBlank()) {
            throw new BusinessRuleException("Choose a reward to redeem.");
        }
        String normalized = code.trim().toUpperCase();
        return CATALOGUE.stream()
                .filter(item -> item.code().equals(normalized))
                .findFirst()
                .orElseThrow(() -> new BusinessRuleException("Reward not found: " + code));
    }

    private String newRedemptionCode(RewardItem item) {
        StringBuilder sb = new StringBuilder(item.category().equals("Gift card") ? "GIFT-" : "SL-");
        for (int i = 0; i < 6; i++) {
            sb.append(REQUEST_ID_CHARS.charAt(RANDOM.nextInt(REQUEST_ID_CHARS.length())));
        }
        return sb.toString();
    }

    private RewardItemDto toDto(RewardItem item) {
        RewardItemDto dto = new RewardItemDto();
        dto.setCode(item.code());
        dto.setName(item.name());
        dto.setDescription(item.description());
        dto.setCostPoints(item.costPoints());
        dto.setCategory(item.category());
        dto.setFulfillment(item.fulfillment());
        return dto;
    }

    private RedemptionDto toDto(RewardRedemption r) {
        RedemptionDto dto = new RedemptionDto();
        dto.setId(r.getId());
        dto.setRequestId(r.getRequestId());
        dto.setRewardCode(r.getRewardCode());
        dto.setRewardName(r.getRewardName());
        dto.setCostPoints(r.getCostPoints());
        dto.setStatus(r.getStatus());
        dto.setFulfillment(r.getFulfillment());
        dto.setCode(r.getCode());
        dto.setRedeemedAt(r.getRedeemedAt());
        return dto;
    }

    /** Exposed for the system health page (read-only description of the catalogue). */
    public List<RewardItemDto> catalogue() {
        List<RewardItemDto> list = new ArrayList<>();
        CATALOGUE.forEach(item -> list.add(toDto(item)));
        return list;
    }
}
