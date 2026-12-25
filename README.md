# `aicard-entitlement-engine`

> **FDE（Forward Deployed Engineer）工程实践案例**：将已独立上线的 AI 智能硬件产品（**AICard 二代卡**）嵌入存量多模块 Spring Boot 宿主平台（**HostApp Pro**），完成双代硬件会员权益体系融合，并将高端版商业化计费介质从法币订阅切换为宿主生态内的**算力包月支付（20,000 算力/月）**。
>
> *注：本仓库为脱敏后的独立参考实现，项目名、包路径及算力定价（20,000 算力/月）均已做匿名化处理，核心架构、并发防线与 11 项 JUnit 5 边界单测完整保留并可一键离线运行。*

---

## 一、业务背景与系统架构

在将 **AICard 二代卡** 嵌入已服务大量存量 **AICard 一代卡** 用户的 **HostApp Pro**（Java 17 / Spring Boot 3.5 多模块单体，2,600+ 源文件）时，前期源码审计暴露了三大核心工程卡点：
1. **鉴权口径散落且相互冲突**：存量 AI 会议服务在 6 处业务入口复制粘贴了 `IgnoreState` 会员查询（历史买过但已过期的 VIP 仍可使用一代卡），与二代卡新规则（*非宿主 VIP 用户只要绑定二代卡，即终身免费享基础版*）直接冲突。
2. **计费逻辑写死在功能入口**：音频转写（`0.05 算力/秒`）和深度研究（`30 算力/次`）将算力扣减硬编码在功能方法内部，无法兼容二代卡基础版（标准精度转写免费）与高端版（`20,000 算力/月` 全功能豁免按次扣费）。
3. **高并发双花与负余额资损隐患**：存量算力账本为兼容实时通话场景，底层注释掉了余额不足拦截（允许扣成负数）；若订阅服务直接调用底层扣费，0 算力用户将直接白嫖开通高端版并产生 `-20,000` 负余额。

### 统一解耦架构图

```mermaid
flowchart LR
    C["HostApp Pro 客户端<br/>(GEN1_ENTRY / GEN2_EMBEDDED_ENTRY)"] --> E["CardEntitlementService<br/>统一权益裁决引擎"]
    E -->|"ALLOW_FREE / ALLOW_SUB"| F["AI 与名片核心能力<br/>转写 / 总结 / 问AI / 深度研究 / 名片"]
    E -->|"REQUIRE_CREDIT_DEDUCT"| B["CreditAccountGateway<br/>算力扣减 / 失败自动退回"]
    E -->|"DENY + ctaAction"| UI["前端统一拦截弹窗<br/>绑卡 / 升级高端版 / 充值算力"]
    U["20,000 算力/月升级高端版"] --> S["Gen2CardSubscriptionService<br/>分布式锁 + 幂等键 + 唯一索引 + 告警"]
    S --> B
```

### 二代卡高端版订阅生命周期状态机

```mermaid
stateDiagram-v2
    [*] --> GEN2_UNBOUND
    GEN2_UNBOUND --> GEN2_BASIC: 绑定 AICard 二代卡（不要求宿主 VIP）
    GEN2_BASIC --> GEN2_PRO: 支付 20,000 算力开通（快速失败锁 + 幂等防重）
    GEN2_PRO --> GEN2_PRO: 有效期内续费（到期日顺延 +30 天）
    GEN2_PRO --> GEN2_BASIC: 到期未续费（平滑降级，绝不静默删数据）
```

---

## 二、源码审计抓出的 3 个真实工程隐患与修复

1. **防负余额资损**：在调用底层算力账本前前置余额硬校验（`available < 20,000` 直接抛出 `CODE_INSUFFICIENT_CREDITS`），彻底阻断 0 算力透支开通高端版。
2. **修复存量估算 Bug**：修复宿主深度研究接口中因复制粘贴转写逻辑导致的算力提示错误（原代码将按次 `30 算力` 误乘以录音秒数 `duration`，10 分钟音频会错报需要 `18,000` 算力）。
3. **零破坏向后兼容**：老版本 App 未透传 `entryScope` 字段（`null` 或未知值）时，通过 `CardEntryScope.fromCodeOrDefault` 自动回退至 `GEN1_ENTRY`，确保线上存量流量零回归。

---

## 三、前后端联调 REST API 契约与到期平滑降级规则

### 3.1 核心 REST 接口契约
| 接口路径 | 方法 | 关键入参 | 核心返回 / 错误码 |
| :--- | :--- | :--- | :--- |
| `/user/gen2-card/entitlement` | `GET` | `entryScope`（可选，缺省回退 `GEN1_ENTRY`） | `resolvedTier`、`gen2Bound`、`proExpireAt`、`askAiDailyRemaining`、`cardLimit`、`summaryRetentionDays` |
| `/user/gen2-card/subscription/activate` | `POST` | `idempotencyKey`（必填 UUID） | 成功：`status`、`expireAt`、`lastOrderNo`；失败：`INSUFFICIENT_CREDITS (-7000)`、`DUPLICATE_REQUEST (-6)` |

### 3.2 高端版到期平滑降级策略（资产保护，绝不静默删用户数据）
| 用户资产 | 高端版有效期内 | 到期未续费降级回基础版后 |
| :--- | :--- | :--- |
| **数字名片（>1 张）** | 无限量新建与编辑 | 历史已建名片保留只读展示，禁止新建第 2+ 张名片 |
| **VIP 名片主题** | 普通 + VIP 主题自由切换 | 当前正在使用的 VIP 主题保持渲染；切走后不可再选回 VIP 主题 |
| **会议总结 & 每日回顾** | 永久保存 | 超过 30 天的历史记录标记为归档锁定态，重新续费高端版后立即解锁恢复可见 |
| **思维导图** | 支持在线查看 + 导出 | 保留在线查看，点击导出时阻断并引导升级高端版 |

---

## 四、快速验证（Java 17 + Maven）

```bash
mvn test
```

全部 **11 项 JUnit 5 自动化边界测试** 均在 ~0.5 秒内跑绿，覆盖以下高危场景：
1. 非宿主 VIP 用户绑定二代卡即获终身基础版（标准精度转写免费、总结保存 30 天）
2. 宿主有效 VIP 未绑定二代卡进入二代卡入口被拦截（引导 `BIND_GEN2_DEVICE`）
3. 二代卡基础版「问 AI」每日 3 条免费上限拦截（第 3 条放行、第 4 条引导升级）
4. `20,000 算力/月` 激活高端版单次扣费并在 `finally` 释放分布式锁
5. `19,999` 算力不足时在扣费前硬拦截，绝不触发底层负余额透支
6. 相同 `idempotencyKey` 幂等重放直接返回原订阅单据，严禁重复扣费
7. 数据库落库异常时触发自动补偿退回 `20,000` 算力并发送值班告警
8. 老版本 App 缺省 `entryScope=null` 自动回退 `GEN1_ENTRY` 并拦截已过期 VIP
9. 配置化双轨开关（`payAsYouGoAddonEnabled=true`）零代码开启基础版按需 `30 算力/次` 深度研究
10. 两台设备同毫秒并发抢锁失败时快速失败拦截，绝不扣费且绝不误删对方持有的锁
11. 极端并发触发数据库唯一索引冲突（`UniqueConstraintViolationException`）时自动退回 `20,000` 算力并触发告警

---

## 五、目录结构

```text
aicard-entitlement-engine/
├── pom.xml
├── sql/
│   └── 20261127_gen2_card_subscription.sql         # 订阅表 DDL（含 uk_user_id / uk_last_idempotency_key 唯一索引与回滚脚本）
├── src/main/java/com/aicard/entitlement/
│   ├── enums/                                      # 操作类型、入口上下文（向后兼容）、11 项稳定功能字典
│   ├── model/                                      # 权益裁决书、订阅实体、宿主 VIP 模型
│   ├── exception/                                  # 业务异常与唯一约束冲突异常
│   ├── port/EntitlementPorts.java                  # Hexagonal Ports（解耦 DB / 算力账本 / 分布式锁 / 告警）
│   └── service/
│       ├── Gen2CardSubscriptionService.java        # 20,000 算力/月订阅生命周期与四重并发/资金防线
│       └── CardEntitlementService.java             # 统一权益裁决引擎与可配置双轨计费开关
└── src/test/java/com/aicard/entitlement/
    └── CardEntitlementAndSubscriptionTest.java     # 11 项高危边界 JUnit 5 自动化测试
```
