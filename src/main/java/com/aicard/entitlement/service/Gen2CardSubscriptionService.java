package com.aicard.entitlement.service;

import com.aicard.entitlement.enums.CreditOperationType;
import com.aicard.entitlement.exception.EntitlementException;
import com.aicard.entitlement.exception.UniqueConstraintViolationException;
import com.aicard.entitlement.model.Gen2CardSubscription;
import com.aicard.entitlement.port.EntitlementPorts.AlertNotifier;
import com.aicard.entitlement.port.EntitlementPorts.CreditAccountGateway;
import com.aicard.entitlement.port.EntitlementPorts.DistributedLockGateway;
import com.aicard.entitlement.port.EntitlementPorts.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * AICard Gen2 embedded Pro monthly subscription lifecycle service (12,000 credits / 30 days).
 * Production-hardened with:
 * 1. Per-user fail-fast distributed lock (try/finally unlock)
 * 2. Idempotency key replay protection
 * 3. Pre-deduction balance hard check (preventing negative overdraft in legacy credit ledger)
 * 4. Unique-index violation & DB failure automatic credit refund + operational alerting
 */
@Slf4j
@RequiredArgsConstructor
public class Gen2CardSubscriptionService {

    public static final BigDecimal MONTHLY_COST_CREDITS = new BigDecimal("12000");
    public static final int MONTHLY_DURATION_DAYS = 30;
    public static final String SUB_LOCK_PREFIX = "aicard:gen2:sub:lock:";

    private final SubscriptionRepository subscriptionRepository;
    private final CreditAccountGateway creditAccountGateway;
    private final DistributedLockGateway lockGateway;
    private final AlertNotifier alertNotifier;

    public boolean hasActiveSubscription(Long userId, LocalDateTime now) {
        Gen2CardSubscription sub = subscriptionRepository.findByUserId(userId);
        return sub != null && sub.isActiveAt(now);
    }

    public Gen2CardSubscription activateOrRenew(
            Long userId,
            boolean hasGen2DeviceBound,
            String idempotencyKey,
            LocalDateTime now
    ) {
        if (!hasGen2DeviceBound) {
            throw new EntitlementException(
                    EntitlementException.CODE_PARAM_ERROR,
                    "Please bind AICard Gen2 before upgrading to Pro"
            );
        }

        // Defense 1: Fail-fast per-user distributed lock (waitSeconds = 0L prevents thread hanging)
        String lockKey = SUB_LOCK_PREFIX + userId;
        if (!lockGateway.tryLock(lockKey, 30L, 0L)) {
            log.warn("Concurrent subscription request rejected by lock, userId={}, key={}", userId, idempotencyKey);
            throw new EntitlementException(EntitlementException.CODE_DUPLICATE_REQUEST, "Duplicate submission");
        }

        try {
            // Defense 2: Idempotency replay
            Gen2CardSubscription existing = subscriptionRepository.findByUserId(userId);
            if (existing != null
                    && idempotencyKey != null
                    && idempotencyKey.equals(existing.getLastIdempotencyKey())) {
                return existing;
            }

            // Defense 3: Balance hard check (legacy credit ledger allows negative balance for live calls)
            BigDecimal available = creditAccountGateway.getAvailableCredits(userId);
            if (available == null || available.compareTo(MONTHLY_COST_CREDITS) < 0) {
                throw new EntitlementException(EntitlementException.CODE_INSUFFICIENT_CREDITS, "Insufficient credits");
            }

            String operationNo = "SUB-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
            Integer opType = CreditOperationType.GEN2_CARD_PRO_MONTHLY.getType();
            creditAccountGateway.deductCredits(
                    userId, opType, MONTHLY_COST_CREDITS, "AICard Gen2 Pro Monthly (30 days)", operationNo
            );

            // Defense 4: Persist subscription with automatic compensating refund + alert on failure
            try {
                Gen2CardSubscription target = (existing != null)
                        ? existing
                        : new Gen2CardSubscription().setUserId(userId);
                if (target.isActiveAt(now)) {
                    target.setExpireAt(target.getExpireAt().plusDays(MONTHLY_DURATION_DAYS));
                } else {
                    target.setStatus(1);
                    target.setStartedAt(now);
                    target.setExpireAt(now.plusDays(MONTHLY_DURATION_DAYS));
                }
                target.setLastOrderNo(operationNo);
                target.setLastIdempotencyKey(idempotencyKey);

                if (target.getId() == null) {
                    subscriptionRepository.insert(target);
                } else {
                    subscriptionRepository.updateById(target);
                }
                return target;
            } catch (UniqueConstraintViolationException e) {
                creditAccountGateway.refundCredits(
                        userId, opType, MONTHLY_COST_CREDITS, "Auto-refund on unique key conflict", operationNo + "_DUP_REFUND"
                );
                alertNotifier.sendWarning("Unique index conflict refunded 12000 credits, userId=" + userId + ", opNo=" + operationNo);
                throw new EntitlementException(EntitlementException.CODE_DUPLICATE_REQUEST, "Duplicate submission");
            } catch (Exception e) {
                creditAccountGateway.refundCredits(
                        userId, opType, MONTHLY_COST_CREDITS, "Auto-refund on DB persistence failure", operationNo + "_REFUND"
                );
                alertNotifier.sendWarning("DB persistence failure refunded 12000 credits, userId=" + userId + ", opNo=" + operationNo);
                throw e;
            }
        } finally {
            lockGateway.unlock(lockKey);
        }
    }
}
