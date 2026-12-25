package com.aicard.entitlement.model;

import lombok.Data;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;

/**
 * HostApp Pro membership state.
 */
@Data
@Accessors(chain = true)
public class HostVipInfo {

    /** 0: Non-member, 1..4: Paid distribution tiers */
    private Integer level;
    /** 0: None, 1: Preferred */
    private Integer memberType;
    /** 1: Active, 0: Unavailable, -1: Expired */
    private Integer state;
    private LocalDateTime expireTime;

    public boolean hasActiveRights(LocalDateTime now) {
        boolean activeTier = Integer.valueOf(1).equals(this.state)
                && this.level != null && this.level >= 1 && this.level <= 4;
        if (activeTier) {
            return true;
        }
        return Integer.valueOf(1).equals(this.memberType)
                && this.expireTime != null
                && this.expireTime.isAfter(now);
    }
}
