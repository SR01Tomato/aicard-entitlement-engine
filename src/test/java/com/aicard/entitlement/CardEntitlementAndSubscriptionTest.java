package com.aicard.entitlement;

import com.aicard.entitlement.enums.CardEntitlementFeature;
import com.aicard.entitlement.enums.CardEntryScope;
import com.aicard.entitlement.enums.CreditOperationType;
import com.aicard.entitlement.exception.EntitlementException;
import com.aicard.entitlement.exception.UniqueConstraintViolationException;
import com.aicard.entitlement.model.EntitlementDecision;
import com.aicard.entitlement.model.Gen2CardSubscription;
import com.aicard.entitlement.model.HostVipInfo;
import com.aicard.entitlement.port.EntitlementPorts.AlertNotifier;
import com.aicard.entitlement.port.EntitlementPorts.CreditAccountGateway;
import com.aicard.entitlement.port.EntitlementPorts.DistributedLockGateway;
import com.aicard.entitlement.port.EntitlementPorts.HostVipGateway;
import com.aicard.entitlement.port.EntitlementPorts.SubscriptionRepository;
import com.aicard.entitlement.service.CardEntitlementService;
import com.aicard.entitlement.service.Gen2CardSubscriptionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CardEntitlementAndSubscriptionTest {

    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private CreditAccountGateway creditAccountGateway;

    @Mock
    private HostVipGateway hostVipGateway;

    @Mock
    private DistributedLockGateway lockGateway;

    @Mock
    private AlertNotifier alertNotifier;

    private Gen2CardSubscriptionService subscriptionService;
    private CardEntitlementService entitlementService;
    private final LocalDateTime now = LocalDateTime.of(2026, 11, 27, 10, 0);

    @BeforeEach
    void setUp() {
        lenient().when(lockGateway.tryLock(anyString(), anyLong(), anyLong())).thenReturn(true);
        subscriptionService = new Gen2CardSubscriptionService(
                subscriptionRepository, creditAccountGateway, lockGateway, alertNotifier
        );
        entitlementService = new CardEntitlementService(hostVipGateway, subscriptionService);
    }

    @Test
    void nonHostVipWithGen2BoundGetsLifetimeBasic() {
        when(subscriptionRepository.findByUserId(1001L)).thenReturn(null);

        EntitlementDecision trans = entitlementService.evaluate(
                1001L, CardEntryScope.GEN2_EMBEDDED_ENTRY,
                CardEntitlementFeature.AUDIO_TRANSCRIPTION, true, 600L, 0, now
        );
        assertTrue(trans.isAllowed());
        assertEquals(EntitlementDecision.ACTION_ALLOW_FREE, trans.getAction());
        assertEquals(CardEntitlementService.TIER_GEN2_BASIC, trans.getResolvedTier());

        EntitlementDecision retention = entitlementService.evaluate(
                1001L, CardEntryScope.GEN2_EMBEDDED_ENTRY,
                CardEntitlementFeature.SUMMARY_RETENTION, true, null, 0, now
        );
        assertEquals(30, retention.getQuotaLimit());
    }

    @Test
    void hostVipWithoutGen2BoundBlockedAtGen2Entry() {
        EntitlementDecision decision = entitlementService.evaluate(
                1002L, CardEntryScope.GEN2_EMBEDDED_ENTRY,
                CardEntitlementFeature.AUDIO_TRANSCRIPTION, false, 600L, 0, now
        );
        assertFalse(decision.isAllowed());
        assertEquals("BIND_GEN2_DEVICE", decision.getCtaAction());
    }

    @Test
    void gen2BasicAskAiLimit3PerDay() {
        when(subscriptionRepository.findByUserId(1003L)).thenReturn(null);

        EntitlementDecision third = entitlementService.evaluate(
                1003L, CardEntryScope.GEN2_EMBEDDED_ENTRY,
                CardEntitlementFeature.ASK_AI, true, null, 2, now
        );
        assertTrue(third.isAllowed());

        EntitlementDecision fourth = entitlementService.evaluate(
                1003L, CardEntryScope.GEN2_EMBEDDED_ENTRY,
                CardEntitlementFeature.ASK_AI, true, null, 3, now
        );
        assertFalse(fourth.isAllowed());
        assertEquals("UPGRADE_GEN2_PRO", fourth.getCtaAction());
    }

    @Test
    void upgradeGen2ProDeducts12000AndReleasesLock() {
        when(subscriptionRepository.findByUserId(1004L)).thenReturn(null);
        when(creditAccountGateway.getAvailableCredits(1004L)).thenReturn(new BigDecimal("15000"));

        Gen2CardSubscription sub = subscriptionService.activateOrRenew(1004L, true, "KEY-001", now);

        assertEquals(1, sub.getStatus());
        assertEquals(now.plusDays(30), sub.getExpireAt());
        verify(creditAccountGateway, times(1)).deductCredits(
                eq(1004L),
                eq(CreditOperationType.GEN2_CARD_PRO_MONTHLY.getType()),
                eq(new BigDecimal("12000")),
                anyString(),
                anyString()
        );
        verify(lockGateway, times(1)).unlock(Gen2CardSubscriptionService.SUB_LOCK_PREFIX + 1004L);
    }

    @Test
    void upgradeInsufficientCreditsBlockedBeforeNegativeOverdraft() {
        when(subscriptionRepository.findByUserId(1005L)).thenReturn(null);
        when(creditAccountGateway.getAvailableCredits(1005L)).thenReturn(new BigDecimal("11999"));

        EntitlementException ex = assertThrows(
                EntitlementException.class,
                () -> subscriptionService.activateOrRenew(1005L, true, "KEY-002", now)
        );
        assertEquals(EntitlementException.CODE_INSUFFICIENT_CREDITS, ex.getCode());
        verify(creditAccountGateway, never()).deductCredits(any(), any(), any(), any(), any());
        verify(lockGateway, times(1)).unlock(Gen2CardSubscriptionService.SUB_LOCK_PREFIX + 1005L);
    }

    @Test
    void upgradeIdempotencyPreventsDoubleCharge() {
        Gen2CardSubscription existing = new Gen2CardSubscription()
                .setId(1L)
                .setUserId(1006L)
                .setStatus(1)
                .setExpireAt(now.plusDays(30))
                .setLastIdempotencyKey("SAME-KEY-999");
        when(subscriptionRepository.findByUserId(1006L)).thenReturn(existing);

        Gen2CardSubscription replay = subscriptionService.activateOrRenew(1006L, true, "SAME-KEY-999", now);

        assertEquals(existing, replay);
        verify(creditAccountGateway, never()).deductCredits(any(), any(), any(), any(), any());
    }

    @Test
    void upgradeDbFailureTriggersAutomaticRefundAndAlert() {
        when(subscriptionRepository.findByUserId(1007L)).thenReturn(null);
        when(creditAccountGateway.getAvailableCredits(1007L)).thenReturn(new BigDecimal("12000"));
        doThrow(new RuntimeException("DB connection lost")).when(subscriptionRepository).insert(any());

        assertThrows(RuntimeException.class, () -> subscriptionService.activateOrRenew(1007L, true, "KEY-FAIL", now));

        verify(creditAccountGateway, times(1)).refundCredits(
                eq(1007L),
                eq(CreditOperationType.GEN2_CARD_PRO_MONTHLY.getType()),
                eq(new BigDecimal("12000")),
                anyString(),
                anyString()
        );
        verify(alertNotifier, times(1)).sendWarning(anyString());
    }

    @Test
    void gen1ExpiredVipBlockedAndNullScopeFallsBackToGen1() {
        HostVipInfo expired = new HostVipInfo().setLevel(1).setState(-1).setExpireTime(now.minusDays(1));
        when(hostVipGateway.findVipInfoIgnoreState(1008L)).thenReturn(expired);

        EntitlementDecision d = entitlementService.evaluate(
                1008L, null, CardEntitlementFeature.DEEP_RESEARCH, false, 600L, 0, now
        );
        assertFalse(d.isAllowed());
        assertEquals(CardEntitlementService.TIER_GEN1_NO_ACCESS, d.getResolvedTier());
    }

    @Test
    void dualTrackPaygToggleEnablesDeepResearchForBasic() {
        when(subscriptionRepository.findByUserId(1009L)).thenReturn(null);
        entitlementService.setPayAsYouGoAddonEnabled(true);

        EntitlementDecision d = entitlementService.evaluate(
                1009L, CardEntryScope.GEN2_EMBEDDED_ENTRY,
                CardEntitlementFeature.DEEP_RESEARCH, true, null, 0, now
        );
        assertTrue(d.requiresCreditDeduct());
        assertEquals(new BigDecimal("30"), d.getCreditsRequired());
    }

    @Test
    void upgradeConcurrentLockFailRejectedWithoutDeduct() {
        when(lockGateway.tryLock(eq(Gen2CardSubscriptionService.SUB_LOCK_PREFIX + 1010L), anyLong(), anyLong()))
                .thenReturn(false);

        EntitlementException ex = assertThrows(
                EntitlementException.class,
                () -> subscriptionService.activateOrRenew(1010L, true, "KEY-CONCURRENT", now)
        );
        assertEquals(EntitlementException.CODE_DUPLICATE_REQUEST, ex.getCode());
        verify(creditAccountGateway, never()).deductCredits(any(), any(), any(), any(), any());
        verify(lockGateway, never()).unlock(anyString());
    }

    @Test
    void upgradeDuplicateKeyTriggersRefundAndAlert() {
        when(subscriptionRepository.findByUserId(1011L)).thenReturn(null);
        when(creditAccountGateway.getAvailableCredits(1011L)).thenReturn(new BigDecimal("12000"));
        doThrow(new UniqueConstraintViolationException("Duplicate entry for uk_user_id"))
                .when(subscriptionRepository).insert(any());

        EntitlementException ex = assertThrows(
                EntitlementException.class,
                () -> subscriptionService.activateOrRenew(1011L, true, "KEY-DUP", now)
        );
        assertEquals(EntitlementException.CODE_DUPLICATE_REQUEST, ex.getCode());
        verify(creditAccountGateway, times(1)).refundCredits(
                eq(1011L),
                eq(CreditOperationType.GEN2_CARD_PRO_MONTHLY.getType()),
                eq(new BigDecimal("12000")),
                anyString(),
                anyString()
        );
        verify(alertNotifier, times(1)).sendWarning(contains("Unique index conflict"));
        verify(lockGateway, times(1)).unlock(Gen2CardSubscriptionService.SUB_LOCK_PREFIX + 1011L);
    }
}
