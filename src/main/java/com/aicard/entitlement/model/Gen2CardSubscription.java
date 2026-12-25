package com.aicard.entitlement.model;

import lombok.Data;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;

@Data
@Accessors(chain = true)
public class Gen2CardSubscription {

    private Long id;
    private Long userId;
    /** 1 = Active, 0 = Inactive/Expired */
    private Integer status;
    private LocalDateTime startedAt;
    private LocalDateTime expireAt;
    private String lastOrderNo;
    private String lastIdempotencyKey;

    public boolean isActiveAt(LocalDateTime now) {
        return Integer.valueOf(1).equals(this.status)
                && this.expireAt != null
                && this.expireAt.isAfter(now);
    }
}
