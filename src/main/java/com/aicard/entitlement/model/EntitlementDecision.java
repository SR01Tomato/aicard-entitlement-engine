package com.aicard.entitlement.model;

import lombok.Data;
import lombok.experimental.Accessors;

import java.math.BigDecimal;

/**
 * Unified entitlement decision returned by CardEntitlementService.
 */
@Data
@Accessors(chain = true)
public class EntitlementDecision {

    public static final String ACTION_ALLOW_FREE = "ALLOW_FREE";
    public static final String ACTION_ALLOW_SUB = "ALLOW_SUB";
    public static final String ACTION_REQUIRE_CREDIT_DEDUCT = "REQUIRE_CREDIT_DEDUCT";
    public static final String ACTION_DENY = "DENY";

    private String action;
    private String resolvedTier;
    private BigDecimal creditsRequired = BigDecimal.ZERO;
    private Integer operationType;
    private Integer quotaLimit;
    private String ctaAction;
    private String reason;

    public boolean isAllowed() {
        return !ACTION_DENY.equals(this.action);
    }

    public boolean requiresCreditDeduct() {
        return ACTION_REQUIRE_CREDIT_DEDUCT.equals(this.action)
                && this.creditsRequired != null
                && this.creditsRequired.compareTo(BigDecimal.ZERO) > 0;
    }
}
