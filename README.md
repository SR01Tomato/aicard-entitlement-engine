# `aicard-entitlement-engine`

> **Forward Deployed Engineering Case Study**: Embedding a live AI hardware product (**AICard Gen2**) into a legacy multi-module Spring Boot host platform (**HostApp Pro**), unifying dual-generation entitlement systems and migrating monetization from fiat subscription (`$14.99/mo`) to in-ecosystem **compute-credit billing (`12,000 credits/month`)**.

---

## 1. Problem Statement & System Architecture

When embedding **AICard Gen2** into **HostApp Pro** (a 2,600+ file Java 17 / Spring Boot 3.5 modular monolith already serving legacy **AICard Gen1** users), three systemic bottlenecks blocked cross-team delivery:
1. **Scattered Auth Checks**: Legacy AI meeting services duplicated VIP checks across 6 entry points using an `IgnoreState` query (allowing expired VIPs to keep using Gen1 features), directly conflicting with Gen2's rule (*non-VIP host users receive lifetime Basic tier upon binding Gen2*).
2. **Hardcoded Per-Use Billing**: Transcription (`0.05 credits/sec`) and Deep Research (`30 credits/call`) deducted credits inline, unable to accommodate Gen2 Basic (free standard transcription) and Gen2 Pro (`12,000 credits/month` all-inclusive).
3. **Production Concurrency & Overdraft Risks**: The legacy compute-credit ledger intentionally commented out negative-balance rejection for live calls—calling it naively for a `12,000`-credit monthly subscription would let a 0-credit user overdraft to `-12,000`.

### Unified Decoupled Architecture

```mermaid
flowchart LR
    C["HostApp Pro Clients<br/>(GEN1_ENTRY / GEN2_EMBEDDED_ENTRY)"] --> E["CardEntitlementService<br/>Unified Policy Gate"]
    E -->|"ALLOW_FREE / ALLOW_SUB"| F["AI & Card Capabilities<br/>Transcribe / Summary / Ask AI / Deep Research"]
    E -->|"REQUIRE_CREDIT_DEDUCT"| B["CreditAccountGateway<br/>Deduct / Auto-Refund"]
    E -->|"DENY + ctaAction"| UI["Client Upgrade / Bind Modal"]
    U["12,000 Credits/Mo Upgrade"] --> S["Gen2CardSubscriptionService<br/>Redis Lock + Idempotency + Unique Index + Alert"]
    S --> B
```

### Gen2 Pro Subscription State Machine

```mermaid
stateDiagram-v2
    [*] --> GEN2_UNBOUND
    GEN2_UNBOUND --> GEN2_BASIC: Bind AICard Gen2 (No Host VIP required)
    GEN2_BASIC --> GEN2_PRO: Pay 12,000 credits (Fail-fast lock + Idempotency)
    GEN2_PRO --> GEN2_PRO: Renew within cycle (+30 days extended)
    GEN2_PRO --> GEN2_BASIC: Expired (Graceful asset protection, no silent delete)
```

---

## 2. Three Real Legacy Risks Caught During Codebase Discovery
1. **Negative Overdraft Prevention**: Pre-deduction hard balance check (`available < 12,000` throws `CODE_INSUFFICIENT_CREDITS`) before touching the legacy credit ledger.
2. **Legacy Bug Fixed**: Fixed a copy-paste bug in the host Deep Research endpoint where insufficient-credit error hints multiplied `30 credits × audio_duration_seconds` (reporting `18,000` instead of `30` credits for a 10-minute recording).
3. **Backward Compatibility**: Older mobile clients omitting `entryScope` safely default to `GEN1_ENTRY` (`CardEntryScope.fromCodeOrDefault`), preventing zero-day regressions on legacy traffic.

---

## 3. REST API Contract & Graceful Downgrade Rules

### REST Endpoints
| Endpoint | Method | Request | Response / Error Codes |
| :--- | :--- | :--- | :--- |
| `/user/gen2-card/entitlement` | `GET` | `entryScope` (optional) | `resolvedTier`, `gen2Bound`, `proExpireAt`, `askAiDailyRemaining`, `cardLimit`, `summaryRetentionDays` |
| `/user/gen2-card/subscription/activate` | `POST` | `idempotencyKey` (UUID) | Success: `status`, `expireAt`, `lastOrderNo`; Error: `INSUFFICIENT_CREDITS (-7000)`, `DUPLICATE_REQUEST (-6)` |

### Graceful Downgrade Policy (Gen2 Pro → Basic on Expiry)
| User Asset | Active Gen2 Pro | Downgraded to Basic (Zero Silent Data Loss) |
| :--- | :--- | :--- |
| Digital Cards (>1) | Unlimited | Existing cards stay read-only; creating new cards blocked |
| VIP Card Themes | Standard + VIP | Currently active VIP theme remains rendered; cannot re-select after switching away |
| Summary & Daily Review | Permanent | Records older than 30 days archived/locked; unlocked immediately on renewal |
| Mindmap | View + Export | Online viewing preserved; export blocked with Pro upgrade CTA |

---

## 4. Quick Verification (Java 17 + Maven)

```bash
mvn test
```

All **11/11 JUnit 5 boundary tests** pass in ~1s:
- Non-VIP host user with Gen2 bound gets lifetime Basic (free standard transcription, 30-day retention)
- Active host VIP without Gen2 bound blocked at Gen2 entry (`BIND_GEN2_DEVICE`)
- Gen2 Basic Ask AI daily cap (`3/day`) enforced
- `12,000`-credit Pro upgrade deducts once and releases distributed lock in `finally`
- `11,999`-credit balance blocked before overdraft
- Idempotency key replay prevents double charge
- DB persistence failure triggers automatic `12,000`-credit refund + operational alert
- Null `entryScope` defaults to `GEN1_ENTRY` and blocks expired VIPs
- Configurable dual-track PAYG toggle unlocks per-use Deep Research (`30 credits`) with zero code changes
- Concurrent fail-fast lock contention rejects duplicate request without deducting or releasing peer lock
- Database `UniqueConstraintViolationException` triggers automatic refund + operational alert

---

## 5. Resume Bullet Points (Ready to Use)
- **AICard Gen2 × HostApp Pro 统一权益与算力计费改造（FDE 实践）**：针对存量多模块 Spring Boot 3.5 后端审计暴露的 6 处重复鉴权、底层算力允许负余额及深度研究算力估算 Bug，抽象“入口隔离 + 统一权益引擎 + 可配置双轨计费”架构，支持老版本 App 缺省回退向后兼容。
- **高并发资金安全与生产化加固**：基于 Hexagonal Ports 实现 `12,000 算力/月` 订阅状态机，落地「按 `userId` 快速失败分布式锁 + 幂等键重放 + 数据库唯一索引 DDL + 异常自动补偿退算力与告警」四重防线，编写 11 项 JUnit 5 边界自动化单测全部通过，并交付前后端 REST 契约、平滑降级规范与老用户灰度迁移方案。
