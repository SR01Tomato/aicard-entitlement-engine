package com.aicard.entitlement.port;

import com.aicard.entitlement.model.Gen2CardSubscription;
import com.aicard.entitlement.model.HostVipInfo;

import java.math.BigDecimal;

/**
 * Clean hexagonal ports decoupling the entitlement engine from host infrastructure
 * (MyBatis-Plus, Redis, Compute-Credit Ledger, and Webhook Alerting).
 */
public final class EntitlementPorts {

    private EntitlementPorts() {}

    public interface SubscriptionRepository {
        Gen2CardSubscription findByUserId(Long userId);
        void insert(Gen2CardSubscription subscription);
        void updateById(Gen2CardSubscription subscription);
    }

    public interface CreditAccountGateway {
        BigDecimal getAvailableCredits(Long userId);
        void deductCredits(Long userId, Integer operationType, BigDecimal amount, String remark, String operationNo);
        void refundCredits(Long userId, Integer operationType, BigDecimal amount, String remark, String operationNo);
    }

    public interface HostVipGateway {
        HostVipInfo findVipInfoIgnoreState(Long userId);
    }

    public interface DistributedLockGateway {
        boolean tryLock(String key, long timeoutSeconds, long waitSeconds);
        void unlock(String key);
    }

    public interface AlertNotifier {
        void sendWarning(String message);
    }
}
