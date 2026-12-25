package com.smartlib;

import com.smartlib.dto.RewardDtos.RedeemResultDto;
import com.smartlib.dto.RewardDtos.RedeemRewardRequest;
import com.smartlib.exception.BusinessRuleException;
import com.smartlib.model.RewardRedemption;
import com.smartlib.model.Role;
import com.smartlib.model.User;
import com.smartlib.repository.RewardRedemptionRepository;
import com.smartlib.repository.UserRepository;
import com.smartlib.service.RewardService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RewardServiceTest {

    private UserRepository userRepository;
    private RewardRedemptionRepository redemptionRepository;
    private MongoTemplate mongoTemplate;
    private RewardService rewardService;
    private User student;

    @BeforeEach
    void setup() {
        userRepository = mock(UserRepository.class);
        redemptionRepository = mock(RewardRedemptionRepository.class);
        mongoTemplate = mock(MongoTemplate.class);
        rewardService = new RewardService(userRepository, redemptionRepository, mongoTemplate);

        student = User.builder().id("s1").name("Aarav").email("aarav@smartlib.test")
                .role(Role.STUDENT).points(100).build();
        when(userRepository.findById("s1")).thenReturn(Optional.of(student));
        when(redemptionRepository.findByRequestId(any())).thenReturn(Optional.empty());
        when(redemptionRepository.save(any(RewardRedemption.class))).thenAnswer(inv -> {
            RewardRedemption r = inv.getArgument(0);
            r.setId("r1");
            return r;
        });
    }

    private RedeemRewardRequest request(String code, String requestId) {
        RedeemRewardRequest r = new RedeemRewardRequest();
        r.setRewardCode(code);
        r.setRequestId(requestId);
        return r;
    }

    @Test
    void redeem_deductsPointsAtomicallyAndSavesRedemption() {
        User after = User.builder().id("s1").name("Aarav").role(Role.STUDENT).points(75).build();
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(User.class))).thenReturn(after);

        RedeemResultDto result = rewardService.redeem("s1", request("BOOKMARK_SET", "req-0001"));

        assertThat(result.getBalance()).isEqualTo(75);
        assertThat(result.isReplayed()).isFalse();
        assertThat(result.getRedemption().getRewardCode()).isEqualTo("BOOKMARK_SET");
        assertThat(result.getRedemption().getCostPoints()).isEqualTo(25);
        assertThat(result.getRedemption().getCode()).startsWith("SL-");
        verify(redemptionRepository).save(any(RewardRedemption.class));
    }

    @Test
    void redeem_insufficientPoints_failsWithoutSaving() {
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(User.class))).thenReturn(null);
        student.setPoints(10);

        assertThatThrownBy(() -> rewardService.redeem("s1", request("TOTE_BAG", "req-0002")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Not enough points");
        verify(redemptionRepository, never()).save(any());
    }

    @Test
    void redeem_retryWithSameRequestIdReturnsExistingWithoutDeductingAgain() {
        RewardRedemption existing = RewardRedemption.builder()
                .id("r9").requestId("req-0003").userId("s1").rewardCode("NOTEBOOK")
                .rewardName("SmartLib notebook").costPoints(60).status("READY_FOR_PICKUP")
                .fulfillment("Pick up at the library desk").code("SL-ABC234")
                .redeemedAt(Instant.now()).build();
        when(redemptionRepository.findByRequestId("req-0003")).thenReturn(Optional.of(existing));
        student.setPoints(40);

        RedeemResultDto result = rewardService.redeem("s1", request("NOTEBOOK", "req-0003"));

        assertThat(result.isReplayed()).isTrue();
        assertThat(result.getBalance()).isEqualTo(40);
        assertThat(result.getRedemption().getCode()).isEqualTo("SL-ABC234");
        verify(mongoTemplate, never()).findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(User.class));
        verify(redemptionRepository, never()).save(any());
    }

    @Test
    void redeem_saveFailure_refundsPointsAndThrows() {
        User after = User.builder().id("s1").name("Aarav").role(Role.STUDENT).points(75).build();
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(User.class))).thenReturn(after);
        when(redemptionRepository.save(any(RewardRedemption.class)))
                .thenThrow(new RuntimeException("db write failed"));

        assertThatThrownBy(() -> rewardService.redeem("s1", request("BOOKMARK_SET", "req-0004")))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("no points were taken");
        verify(mongoTemplate).updateFirst(any(Query.class), any(Update.class), eq(User.class));
    }

    @Test
    void redeem_duplicateRequestRace_refundsAndReturnsWinner() {
        User after = User.builder().id("s1").name("Aarav").role(Role.STUDENT).points(75).build();
        RewardRedemption winner = RewardRedemption.builder()
                .id("r2").requestId("req-0005").userId("s1").rewardCode("BOOKMARK_SET")
                .rewardName("SmartLib bookmark set").costPoints(25).status("READY_FOR_PICKUP")
                .fulfillment("Pick up at the library desk").code("SL-WIN123")
                .redeemedAt(Instant.now()).build();
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(User.class))).thenReturn(after);
        when(redemptionRepository.findByRequestId("req-0005"))
                .thenReturn(Optional.empty(), Optional.of(winner));
        when(redemptionRepository.save(any(RewardRedemption.class)))
                .thenThrow(new DuplicateKeyException("duplicate requestId"));

        RedeemResultDto result = rewardService.redeem("s1", request("BOOKMARK_SET", "req-0005"));

        assertThat(result.isReplayed()).isTrue();
        assertThat(result.getRedemption().getCode()).isEqualTo("SL-WIN123");
        verify(mongoTemplate).updateFirst(any(Query.class), any(Update.class), eq(User.class));
    }
}
