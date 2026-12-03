package com.example.domain.trading

import java.util.Locale

enum class AllocationMode {
    PERCENTAGE,
    FIXED_AMOUNT
}

enum class WithdrawalStrategy(val label: String) {
    PROFIT_MILESTONE("Profit Milestone"),
    THRESHOLD_SWEEP("Reserve Threshold Sweep"),
    SCHEDULED_PERIODIC("Periodic Target"),
    MANUAL_ONLY("Manual Only")
}

enum class LedgerTransactionType(val label: String, val countsAsTradingProfit: Boolean) {
    DEPOSIT("Deposit", false),
    WITHDRAWAL("Withdrawal", false),
    REALISED_TRADE("Realised Trade PnL", true),
    SWAP_FEE("Swap / Rollover", true),
    COMMISSION("Commission", true),
    ALLOCATION_TRANSFER("Reserve Allocation", false)
}

enum class WithdrawalStatus(val label: String, val isTerminal: Boolean) {
    DRAFT("Draft", false),
    VALIDATING("Validating", false),
    AWAITING_CONFIRMATION("Awaiting Confirmation", false),
    SUBMITTED("Submitted", false),
    PENDING("Pending Provider", false),
    COMPLETED("Completed", true),
    REJECTED("Rejected", true),
    FAILED("Failed", true),
    CANCELLED("Cancelled", true),
    EXPIRED("Expired", true),
    REQUIRES_ACTION("Requires Action", false);

    val occupiesPendingFunds: Boolean
        get() = this == AWAITING_CONFIRMATION || this == SUBMITTED || this == PENDING || this == REQUIRES_ACTION
}

data class CapitalAllocationConfig(
    val mode: AllocationMode = AllocationMode.PERCENTAGE,
    val tradingAllocationPct: Double = 60.0,
    val protectedReservePct: Double = 20.0,
    val withdrawalReservePct: Double = 10.0,
    val reinvestmentPoolPct: Double = 5.0,
    val emergencyBufferPct: Double = 5.0,
    val tradingFixedAmount: Double = 600.0,
    val protectedFixedAmount: Double = 200.0,
    val withdrawalFixedAmount: Double = 100.0,
    val reinvestmentFixedAmount: Double = 50.0,
    val emergencyFixedAmount: Double = 50.0
) {
    fun totalPct(): Double = tradingAllocationPct + protectedReservePct +
        withdrawalReservePct + reinvestmentPoolPct + emergencyBufferPct
}

data class CapitalProtectionRules(
    val maxDailyLossPct: Double = 5.0,
    val maxDrawdownPct: Double = 15.0,
    val maxConsecutiveLosses: Int = 4,
    val pauseTradingOnBreach: Boolean = true,
    val reduceRiskOnDrawdownPct: Double = 6.0,
    val minimumProtectedFloorUsd: Double = 100.0
)

data class WithdrawalConfig(
    val strategy: WithdrawalStrategy = WithdrawalStrategy.PROFIT_MILESTONE,
    val profitMilestoneUsd: Double = 100.0,
    val profitShareToWithdrawPct: Double = 35.0,
    val minimumReserveFloorUsd: Double = 200.0,
    val protectMilestoneProfits: Boolean = true,
    val preferredMethod: String = "Deriv Cashier / Crypto / Bank"
)

data class LedgerTransaction(
    val id: Long = 0L,
    val externalRef: String = "",
    val type: LedgerTransactionType,
    val amountUsd: Double, // Positive = inflow/profit, Negative = outflow/loss
    val currency: String = "USD",
    val note: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

data class WithdrawalRequest(
    val id: Long = 0L,
    val idempotencyKey: String,
    val amountUsd: Double,
    val currency: String = "USD",
    val destinationLabel: String,
    val method: String,
    val status: WithdrawalStatus,
    val userConfirmed: Boolean = false,
    val providerReference: String? = null,
    val statusNote: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class AccountFinancialState(
    val currency: String = "USD",
    val accountBalance: Double = 0.0,
    val equity: Double = 0.0,
    val usedMargin: Double = 0.0,
    val freeMargin: Double = 0.0,
    val openExposure: Double = 0.0,
    val unrealisedPnl: Double = 0.0,
    val realisedTradingProfit: Double = 0.0, // Pure trading PnL (never includes deposits/withdrawals)
    val totalDeposits: Double = 0.0,
    val totalCompletedWithdrawals: Double = 0.0,
    val pendingWithdrawals: Double = 0.0,
    val netCapitalContributed: Double = 0.0,
    val protectedReserve: Double = 0.0,
    val allocatedWithdrawalReserve: Double = 0.0,
    val reinvestmentPool: Double = 0.0,
    val emergencyBuffer: Double = 0.0,
    val deployableTradingCapital: Double = 0.0,
    val estimatedWithdrawable: Double = 0.0,
    val providerConfirmedWithdrawable: Double? = null,
    val isLiveAuthorised: Boolean = false
)

/**
 * Pure Kotlin capital reconciliation, cash-flow-aware profit computation,
 * capital protection enforcement, and deterministic withdrawal state machine.
 */
object CapitalAndWithdrawalEngine {

    /**
     * Cash-flow-aware account reconciliation:
     * - Deposits NEVER inflate `realisedTradingProfit`.
     * - Withdrawals NEVER appear as trading losses.
     * - Reserve locks & pending withdrawals are ring-fenced from `deployableTradingCapital`.
     */
    fun reconcileAccountState(
        transactions: List<LedgerTransaction>,
        withdrawalRequests: List<WithdrawalRequest>,
        allocationConfig: CapitalAllocationConfig,
        protectionRules: CapitalProtectionRules,
        liveAuthorisedBalance: Double? = null,
        liveOpenExposure: Double = 0.0,
        liveUnrealisedPnl: Double = 0.0,
        liveUsedMargin: Double = 0.0,
        providerConfirmedWithdrawable: Double? = null,
        currency: String = "USD"
    ): AccountFinancialState {
        val totalDeposits = transactions
            .filter { it.type == LedgerTransactionType.DEPOSIT }
            .sumOf { kotlin.math.abs(it.amountUsd) }

        val completedFromRequests = withdrawalRequests
            .filter { it.status == WithdrawalStatus.COMPLETED }
            .sumOf { it.amountUsd }

        val completedFromLedger = transactions
            .filter { it.type == LedgerTransactionType.WITHDRAWAL }
            .sumOf { kotlin.math.abs(it.amountUsd) }

        val totalCompletedWithdrawals = kotlin.math.max(completedFromRequests, completedFromLedger)

        val pendingWithdrawals = withdrawalRequests
            .filter { it.status.occupiesPendingFunds }
            .sumOf { it.amountUsd }

        val realisedTradingProfit = transactions
            .filter { it.type.countsAsTradingProfit }
            .sumOf { it.amountUsd }

        val computedLedgerBalance = (totalDeposits + realisedTradingProfit - completedFromLedger).coerceAtLeast(0.0)
        val balance = liveAuthorisedBalance ?: computedLedgerBalance
        val equity = (balance + liveUnrealisedPnl).coerceAtLeast(0.0)
        val freeMargin = (equity - liveUsedMargin).coerceAtLeast(0.0)
        val netContributed = totalDeposits - totalCompletedWithdrawals

        val (protectedReserve, withdrawalReserve, reinvestPool, emergencyBuf) = computeBuckets(
            equity = equity,
            realisedProfit = realisedTradingProfit,
            config = allocationConfig,
            minProtectedFloor = protectionRules.minimumProtectedFloorUsd
        )

        val reservedTotal = protectedReserve + withdrawalReserve + emergencyBuf + pendingWithdrawals
        val deployable = (freeMargin - reservedTotal).coerceAtLeast(0.0)
        val estWithdrawable = (freeMargin - protectedReserve - pendingWithdrawals).coerceAtLeast(0.0)

        return AccountFinancialState(
            currency = currency,
            accountBalance = balance,
            equity = equity,
            usedMargin = liveUsedMargin,
            freeMargin = freeMargin,
            openExposure = liveOpenExposure,
            unrealisedPnl = liveUnrealisedPnl,
            realisedTradingProfit = realisedTradingProfit,
            totalDeposits = totalDeposits,
            totalCompletedWithdrawals = totalCompletedWithdrawals,
            pendingWithdrawals = pendingWithdrawals,
            netCapitalContributed = netContributed,
            protectedReserve = protectedReserve,
            allocatedWithdrawalReserve = withdrawalReserve,
            reinvestmentPool = reinvestPool,
            emergencyBuffer = emergencyBuf,
            deployableTradingCapital = deployable,
            estimatedWithdrawable = estWithdrawable,
            providerConfirmedWithdrawable = providerConfirmedWithdrawable,
            isLiveAuthorised = liveAuthorisedBalance != null
        )
    }

    private fun computeBuckets(
        equity: Double,
        realisedProfit: Double,
        config: CapitalAllocationConfig,
        minProtectedFloor: Double
    ): List<Double> {
        if (equity <= 0.0) return listOf(0.0, 0.0, 0.0, 0.0)
        return if (config.mode == AllocationMode.PERCENTAGE) {
            val tot = config.totalPct().coerceAtLeast(1.0)
            val prot = (equity * (config.protectedReservePct / tot)).coerceAtLeast(minOf(equity, minProtectedFloor))
            val withd = equity * (config.withdrawalReservePct / tot) + maxOf(0.0, realisedProfit) * 0.10
            val reinv = equity * (config.reinvestmentPoolPct / tot)
            val emerg = equity * (config.emergencyBufferPct / tot)
            listOf(prot, minOf(withd, (equity - prot).coerceAtLeast(0.0)), reinv, emerg)
        } else {
            val prot = minOf(equity, config.protectedFixedAmount.coerceAtLeast(minProtectedFloor))
            val rem1 = (equity - prot).coerceAtLeast(0.0)
            val withd = minOf(rem1, config.withdrawalFixedAmount)
            val rem2 = (rem1 - withd).coerceAtLeast(0.0)
            val emerg = minOf(rem2, config.emergencyFixedAmount)
            val rem3 = (rem2 - emerg).coerceAtLeast(0.0)
            val reinv = minOf(rem3, config.reinvestmentFixedAmount)
            listOf(prot, withd, reinv, emerg)
        }
    }

    fun computeDrawdownRiskMultiplier(
        currentDrawdownPct: Double,
        rules: CapitalProtectionRules
    ): Double {
        if (currentDrawdownPct >= rules.maxDrawdownPct) return 0.25
        if (currentDrawdownPct >= rules.reduceRiskOnDrawdownPct) return 0.55
        return 1.0
    }

    fun evaluateWithdrawalTrigger(
        financialState: AccountFinancialState,
        withdrawalConfig: WithdrawalConfig
    ): Pair<Boolean, String> {
        val profit = financialState.realisedTradingProfit
        val withdrawable = financialState.providerConfirmedWithdrawable ?: financialState.estimatedWithdrawable
        return when (withdrawalConfig.strategy) {
            WithdrawalStrategy.MANUAL_ONLY ->
                false to "Manual payout mode • Est. withdrawable $${String.format(Locale.US, "%.2f", withdrawable)}"

            WithdrawalStrategy.PROFIT_MILESTONE -> {
                if (profit >= withdrawalConfig.profitMilestoneUsd && withdrawable > 5.0) {
                    val suggested = minOf(
                        withdrawable,
                        profit * (withdrawalConfig.profitShareToWithdrawPct / 100.0)
                    )
                    true to "Milestone reached! Suggested payout $${String.format(Locale.US, "%.2f", suggested)} (awaiting user confirmation)"
                } else {
                    val remaining = (withdrawalConfig.profitMilestoneUsd - profit).coerceAtLeast(0.0)
                    false to "$${String.format(Locale.US, "%.2f", remaining)} away from $${withdrawalConfig.profitMilestoneUsd.toInt()} milestone"
                }
            }

            WithdrawalStrategy.THRESHOLD_SWEEP -> {
                val excess = (financialState.freeMargin - withdrawalConfig.minimumReserveFloorUsd).coerceAtLeast(0.0)
                if (excess >= 25.0) {
                    true to "Reserve sweep available: $${String.format(Locale.US, "%.2f", excess)} above floor"
                } else {
                    false to "Below reserve floor ($${withdrawalConfig.minimumReserveFloorUsd.toInt()})"
                }
            }

            WithdrawalStrategy.SCHEDULED_PERIODIC -> {
                if (withdrawable >= 25.0 && profit > 0.0) {
                    true to "Periodic profit lock ready: $${String.format(Locale.US, "%.2f", minOf(withdrawable, profit * 0.30))}"
                } else {
                    false to "Accumulating periodic payout buffer"
                }
            }
        }
    }

    // --- Withdrawal State Machine & Validation ---

    fun createAndValidateDraft(
        amountUsd: Double,
        currency: String,
        destinationLabel: String,
        method: String,
        idempotencyKey: String,
        financialState: AccountFinancialState,
        existingRequests: List<WithdrawalRequest>
    ): Result<WithdrawalRequest> {
        if (idempotencyKey.isBlank()) {
            return Result.failure(IllegalArgumentException("Missing idempotency key"))
        }
        if (existingRequests.any { it.idempotencyKey == idempotencyKey }) {
            return Result.failure(IllegalStateException("Duplicate withdrawal idempotency key rejected ($idempotencyKey)"))
        }
        if (amountUsd <= 0.0 || amountUsd.isNaN() || amountUsd.isInfinite()) {
            return Result.failure(IllegalArgumentException("Withdrawal amount must be greater than zero"))
        }
        if (currency.isBlank() || !currency.equals(financialState.currency, ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Currency mismatch: account uses ${financialState.currency}, requested $currency"))
        }
        if (destinationLabel.isBlank()) {
            return Result.failure(IllegalArgumentException("Destination label / wallet reference is required"))
        }
        val ceiling = financialState.providerConfirmedWithdrawable ?: financialState.estimatedWithdrawable
        if (amountUsd > ceiling + 1e-6) {
            return Result.failure(
                IllegalStateException(
                    "Insufficient withdrawable funds: requested $${String.format(Locale.US, "%.2f", amountUsd)}, " +
                        "available $${String.format(Locale.US, "%.2f", ceiling)}"
                )
            )
        }
        val now = System.currentTimeMillis()
        return Result.success(
            WithdrawalRequest(
                idempotencyKey = idempotencyKey,
                amountUsd = amountUsd,
                currency = currency.uppercase(Locale.US),
                destinationLabel = destinationLabel.trim(),
                method = method.trim().ifEmpty { "Deriv Cashier" },
                status = WithdrawalStatus.AWAITING_CONFIRMATION,
                userConfirmed = false,
                statusNote = "Validated locally. Explicit user confirmation required before submission.",
                createdAtMs = now,
                updatedAtMs = now
            )
        )
    }

    fun transitionWithdrawal(
        request: WithdrawalRequest,
        targetStatus: WithdrawalStatus,
        userConfirmedExplicitly: Boolean = false,
        providerReference: String? = request.providerReference,
        note: String = ""
    ): Result<WithdrawalRequest> {
        if (request.status.isTerminal) {
            return Result.failure(IllegalStateException("Cannot transition terminal withdrawal from ${request.status}"))
        }
        val allowedTargets = when (request.status) {
            WithdrawalStatus.DRAFT -> setOf(WithdrawalStatus.VALIDATING, WithdrawalStatus.CANCELLED)
            WithdrawalStatus.VALIDATING -> setOf(WithdrawalStatus.AWAITING_CONFIRMATION, WithdrawalStatus.REJECTED, WithdrawalStatus.CANCELLED)
            WithdrawalStatus.AWAITING_CONFIRMATION -> setOf(WithdrawalStatus.SUBMITTED, WithdrawalStatus.CANCELLED, WithdrawalStatus.EXPIRED, WithdrawalStatus.REJECTED)
            WithdrawalStatus.SUBMITTED -> setOf(WithdrawalStatus.PENDING, WithdrawalStatus.COMPLETED, WithdrawalStatus.FAILED, WithdrawalStatus.REJECTED, WithdrawalStatus.REQUIRES_ACTION)
            WithdrawalStatus.PENDING -> setOf(WithdrawalStatus.COMPLETED, WithdrawalStatus.FAILED, WithdrawalStatus.REJECTED, WithdrawalStatus.REQUIRES_ACTION, WithdrawalStatus.EXPIRED)
            WithdrawalStatus.REQUIRES_ACTION -> setOf(WithdrawalStatus.PENDING, WithdrawalStatus.COMPLETED, WithdrawalStatus.FAILED, WithdrawalStatus.CANCELLED, WithdrawalStatus.EXPIRED)
            else -> emptySet()
        }
        if (targetStatus !in allowedTargets) {
            return Result.failure(IllegalStateException("Invalid withdrawal state transition: ${request.status} -> $targetStatus"))
        }
        if (targetStatus == WithdrawalStatus.SUBMITTED && !userConfirmedExplicitly && !request.userConfirmed) {
            return Result.failure(SecurityException("Autonomous AI withdrawal blocked: explicit user confirmation is mandatory."))
        }
        return Result.success(
            request.copy(
                status = targetStatus,
                userConfirmed = request.userConfirmed || userConfirmedExplicitly,
                providerReference = providerReference,
                statusNote = note.ifBlank { request.statusNote },
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }
}
