package com.aicard.entitlement.enums;

import lombok.Getter;

/**
 * Entry-point context isolating legacy Gen1 hardware rules from embedded Gen2 AICard rules.
 */
@Getter
public enum CardEntryScope {

    GEN1_ENTRY("GEN1_ENTRY", "HostApp Pro Legacy Gen1 Entry"),
    GEN2_EMBEDDED_ENTRY("GEN2_EMBEDDED_ENTRY", "HostApp Pro Embedded AICard Gen2 Entry");

    private final String code;
    private final String desc;

    CardEntryScope(String code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    /**
     * Backward compatibility: older clients omitting entryScope default to GEN1_ENTRY.
     */
    public static CardEntryScope fromCodeOrDefault(String code) {
        if (code == null || code.isBlank()) {
            return GEN1_ENTRY;
        }
        for (CardEntryScope value : values()) {
            if (value.code.equalsIgnoreCase(code.trim())) {
                return value;
            }
        }
        return GEN1_ENTRY;
    }
}
