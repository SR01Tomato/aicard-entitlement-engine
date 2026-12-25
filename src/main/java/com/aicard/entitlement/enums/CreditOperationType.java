package com.aicard.entitlement.enums;

import lombok.Getter;

/**
 * Compute-credit ledger operation types (aligned with host billing ledger).
 */
@Getter
public enum CreditOperationType {

    AI_CHAT(20, "Ask AI"),
    MEETING_TRANSCRIPTION(23, "Audio Transcription (per second)"),
    MEETING_SUMMARY(25, "Meeting Summary"),
    DEEP_RESEARCH(35, "Deep Research"),
    GEN2_CARD_PRO_MONTHLY(36, "AICard Gen2 Embedded Pro Monthly Subscription"),
    GEN2_CARD_PAYG_ADDON(37, "AICard Gen2 Pay-As-You-Go Add-on");

    private final Integer type;
    private final String desc;

    CreditOperationType(Integer type, String desc) {
        this.type = type;
        this.desc = desc;
    }
}
