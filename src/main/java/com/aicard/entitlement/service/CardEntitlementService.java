package com.aicard.entitlement.service;

import com.aicard.entitlement.enums.CardEntitlementFeature;
import com.aicard.entitlement.enums.CardEntryScope;
import com.aicard.entitlement.enums.CreditOperationType;
import com.aicard.entitlement.model.EntitlementDecision;
import com.aicard.entitlement.model.HostVipInfo;
import com.aicard.entitlement.port.EntitlementPorts.HostVipGateway;
import lombok.RequiredArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

/**
 * Unified entitlement & compute-credit policy engine for HostApp Pro x AICard (Gen1 + Gen2).
 */
@RequiredArgsConstructor
public class CardEntitlementService {

    public static final String TIER_GEN1_NO_ACCESS = "GEN1_NO_ACCESS";
    public static final String TIER_GEN1_ACTIVE_VIP = "GEN1_ACTIVE_VIP";
    public static final String TIER_GEN2_UNBOUND = "GEN2_UNBOUND";
    public static final String TIER_GEN2_BASIC = "GEN2_BASIC";
    public static final String TIER_GEN2_PRO = "GEN2_PRO";

    private static final BigDecimal GEN1_PER_SECOND_RATE = new BigDecimal("0.05");
    private static final BigDecimal GEN1_ASK_AI_DEFAULT_CREDITS = new BigDecimal("10");

    private final HostVipGateway hostVipGateway;
    private final Gen2CardSubscriptionService gen2SubscriptionService;

    /**
     * Configurable dual-track switch:
     * false (default) = Gen2 Pro is strictly 12,000 credits/month subscription;
     * true = Gen2 Basic users may also pay per-use credits for individual Pro features.
     */
    @Setter
    private boolean payAsYouGoAddonEnabled = false;

    public EntitlementDecision evaluate(
            Long userId,
            CardEntryScope entryScope,
            CardEntitlementFeature feature,
            boolean hasGen2DeviceBound,
            Long durationSeconds,
            Integer usedCount,
            LocalDateTime now
    ) {
        // Backward compatibility: older clients not sending entryScope default to GEN1_ENTRY
        CardEntryScope scope = (entryScope == null) ? CardEntryScope.GEN1_ENTRY : entryScope;
        String tier = resolveTier(userId, scope, hasGen2DeviceBound, now);

        if (TIER_GEN2_UNBOUND.equals(tier)) {
            return deny(tier, "BIND_GEN2_DEVICE", "Bind AICard Gen2 to unlock lifetime Basic tier");
        }
        if (TIER_GEN1_NO_ACCESS.equals(tier)) {
            return deny(tier, "UPGRADE_HOST_VIP", "Active HostApp Pro membership required for Gen1 features");
        }

        if (TIER_GEN2_PRO.equals(tier)) {
            return evaluateGen2Pro(feature);
        }
        if (TIER_GEN2_BASIC.equals(tier)) {
            return evaluateGen2Basic(feature, usedCount);
        }
        return evaluateGen1ActiveVip(feature, durationSeconds, usedCount);
    }

    private String resolveTier(Long userId, CardEntryScope scope, boolean hasGen2DeviceBound, LocalDateTime now) {
        if (scope == CardEntryScope.GEN2_EMBEDDED_ENTRY) {
            if (!hasGen2DeviceBound) {
                return TIER_GEN2_UNBOUND;
            }
            if (gen2SubscriptionService.hasActiveSubscription(userId, now)) {
                return TIER_GEN2_PRO;
            }
            // Non-VIP host users still receive lifetime Basic tier upon binding AICard Gen2
            return TIER_GEN2_BASIC;
        }
        // Tighten legacy Gen1 IgnoreState gap to strict active membership check
        HostVipInfo vip = hostVipGateway.findVipInfoIgnoreState(userId);
        return (vip != null && vip.hasActiveRights(now)) ? TIER_GEN1_ACTIVE_VIP : TIER_GEN1_NO_ACCESS;
    }

    private EntitlementDecision evaluateGen2Pro(CardEntitlementFeature feature) {
        return new EntitlementDecision()
                .setAction(EntitlementDecision.ACTION_ALLOW_SUB)
                .setResolvedTier(TIER_GEN2_PRO)
                .setCreditsRequired(BigDecimal.ZERO)
                .setQuotaLimit(-1)
                .setReason("Included in active AICard Gen2 Pro subscription (12,000 credits/month): " + feature.getDesc());
    }

    private EntitlementDecision evaluateGen2Basic(CardEntitlementFeature feature, Integer usedCount) {
        int used = (usedCount == null) ? 0 : usedCount;
        switch (feature) {
            case AUDIO_TRANSCRIPTION:
            case MEETING_SUMMARY:
            case TODO_EXTRACT:
            case FLASH_NOTE:
                return allowFree(TIER_GEN2_BASIC, -1, "Lifetime free in AICard Gen2 Basic: " + feature.getDesc());

            case SUMMARY_RETENTION:
                return allowFree(TIER_GEN2_BASIC, 30, "30-day retention in AICard Gen2 Basic");

            case ASK_AI:
                int dailyLimit = 3;
                if (used < dailyLimit) {
                    return allowFree(TIER_GEN2_BASIC, dailyLimit, "Within daily free Ask AI quota (3/day)");
                }
                if (payAsYouGoAddonEnabled) {
                    return requirePayg(TIER_GEN2_BASIC, new BigDecimal("10"), "Dual-track PAYG: 10 credits/call");
                }
                return deny(TIER_GEN2_BASIC, "UPGRADE_GEN2_PRO", "Daily free Ask AI limit (3/day) reached");

            case DIGITAL_CARD_CREATE:
                if (used < 1) {
                    return allowFree(TIER_GEN2_BASIC, 1, "1 digital card included in Basic");
                }
                if (payAsYouGoAddonEnabled) {
                    return requirePayg(TIER_GEN2_BASIC, new BigDecimal("500"), "Dual-track PAYG: 500 credits/extra card");
                }
                return deny(TIER_GEN2_BASIC, "UPGRADE_GEN2_PRO", "Basic card limit (1) reached; upgrade to Pro for unlimited");

            case AI_CARD_GENERATE:
                if (used < 3) {
                    return allowFree(TIER_GEN2_BASIC, 3, "Within lifetime free AI card generation quota (3)");
                }
                if (payAsYouGoAddonEnabled) {
                    return requirePayg(TIER_GEN2_BASIC, new BigDecimal("50"), "Dual-track PAYG: 50 credits/generation");
                }
                return deny(TIER_GEN2_BASIC, "UPGRADE_GEN2_PRO", "Basic AI card generation limit (3) reached");

            case DEEP_RESEARCH:
                if (payAsYouGoAddonEnabled) {
                    return requirePayg(TIER_GEN2_BASIC, new BigDecimal("30"), "Dual-track PAYG: 30 credits/call");
                }
                return deny(TIER_GEN2_BASIC, "UPGRADE_GEN2_PRO", "Deep Research requires AICard Gen2 Pro (12,000 credits/month)");

            case CARD_THEME_VIP:
            case MINDMAP_EXPORT:
                return deny(TIER_GEN2_BASIC, "UPGRADE_GEN2_PRO", feature.getDesc() + " requires AICard Gen2 Pro");

            default:
                return deny(TIER_GEN2_BASIC, "UPGRADE_GEN2_PRO", "Unsupported feature");
        }
    }

    private EntitlementDecision evaluateGen1ActiveVip(
            CardEntitlementFeature feature,
            Long durationSeconds,
            Integer usedCount
    ) {
        long secs = (durationSeconds == null || durationSeconds <= 0) ? 0L : durationSeconds;
        int used = (usedCount == null) ? 0 : usedCount;
        switch (feature) {
            case AUDIO_TRANSCRIPTION:
                BigDecimal transCost = GEN1_PER_SECOND_RATE.multiply(BigDecimal.valueOf(secs)).setScale(2, RoundingMode.HALF_UP);
                return requireDeduct(TIER_GEN1_ACTIVE_VIP, transCost, CreditOperationType.MEETING_TRANSCRIPTION.getType(), "Gen1 transcription: 0.05 credits/sec");

            case MEETING_SUMMARY:
                BigDecimal sumCost = GEN1_PER_SECOND_RATE.multiply(BigDecimal.valueOf(secs)).setScale(2, RoundingMode.HALF_UP);
                return requireDeduct(TIER_GEN1_ACTIVE_VIP, sumCost, CreditOperationType.MEETING_SUMMARY.getType(), "Gen1 summary: 0.05 credits/sec");

            case DEEP_RESEARCH:
                return requireDeduct(TIER_GEN1_ACTIVE_VIP, new BigDecimal("30"), CreditOperationType.DEEP_RESEARCH.getType(), "Gen1 deep research: 30 credits/call");

            case ASK_AI:
                return requireDeduct(TIER_GEN1_ACTIVE_VIP, GEN1_ASK_AI_DEFAULT_CREDITS, CreditOperationType.AI_CHAT.getType(), "Gen1 Ask AI: dynamic credits");

            case DIGITAL_CARD_CREATE:
                return (used < 1)
                        ? allowFree(TIER_GEN1_ACTIVE_VIP, 1, "Gen1 active VIP allows 1 digital card")
                        : deny(TIER_GEN1_ACTIVE_VIP, "NONE", "Gen1 digital card limit (1) reached");

            case SUMMARY_RETENTION:
                return allowFree(TIER_GEN1_ACTIVE_VIP, -1, "Gen1 summary permanent retention");

            default:
                return deny(TIER_GEN1_ACTIVE_VIP, "NONE", "Not supported on Gen1: " + feature.getDesc());
        }
    }

    private EntitlementDecision allowFree(String tier, Integer quotaLimit, String reason) {
        return new EntitlementDecision()
                .setAction(EntitlementDecision.ACTION_ALLOW_FREE)
                .setResolvedTier(tier)
                .setCreditsRequired(BigDecimal.ZERO)
                .setQuotaLimit(quotaLimit)
                .setReason(reason);
    }

    private EntitlementDecision requireDeduct(String tier, BigDecimal credits, Integer opType, String reason) {
        return new EntitlementDecision()
                .setAction(EntitlementDecision.ACTION_REQUIRE_CREDIT_DEDUCT)
                .setResolvedTier(tier)
                .setCreditsRequired(credits)
                .setOperationType(opType)
                .setReason(reason);
    }

    private EntitlementDecision requirePayg(String tier, BigDecimal credits, String reason) {
        return requireDeduct(tier, credits, CreditOperationType.GEN2_CARD_PAYG_ADDON.getType(), reason);
    }

    private EntitlementDecision deny(String tier, String ctaAction, String reason) {
        return new EntitlementDecision()
                .setAction(EntitlementDecision.ACTION_DENY)
                .setResolvedTier(tier)
                .setCreditsRequired(BigDecimal.ZERO)
                .setCtaAction(ctaAction)
                .setReason(reason);
    }
}
