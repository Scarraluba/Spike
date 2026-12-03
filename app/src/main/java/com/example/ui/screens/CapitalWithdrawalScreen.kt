package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.FullCapitalConfigBundle
import com.example.domain.trading.AllocationMode
import com.example.domain.trading.LedgerTransaction
import com.example.domain.trading.LedgerTransactionType
import com.example.domain.trading.WithdrawalRequest
import com.example.domain.trading.WithdrawalStatus
import com.example.domain.trading.WithdrawalStrategy
import com.example.ui.TerminalUiState
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalTerminalPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class CapitalSubTab(val label: String) {
    ALLOCATIONS("Deposit & Funds"),
    WITHDRAWALS("Withdraw"),
    RISK_RULES("Safety Limits"),
    LEDGER("Statement")
}

@Composable
fun CapitalWithdrawalScreen(
    uiState: TerminalUiState,
    hasNotificationPermission: Boolean,
    onRequestNotifications: () -> Unit,
    onSetInitialDeposit: (Double) -> Unit,
    onUpdateCapitalBundle: (FullCapitalConfigBundle, String) -> Unit,
    onRecordLedgerTransaction: (LedgerTransactionType, Double, String, String) -> Unit,
    onPrepareWithdrawalDraft: (amountUsd: Double, currency: String, destination: String, method: String) -> Unit,
    onConfirmSubmitWithdrawal: (WithdrawalRequest) -> Unit,
    onCancelWithdrawal: (WithdrawalRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    var subTab by rememberSaveable { mutableStateOf(CapitalSubTab.ALLOCATIONS) }
    var showAddTxDialog by remember { mutableStateOf(false) }

    if (showAddTxDialog) {
        AddLedgerTransactionDialog(
            currency = uiState.financialState.currency,
            onDismiss = { showAddTxDialog = false },
            onConfirm = { type, amt, cur, note ->
                onRecordLedgerTransaction(type, amt, cur, note)
                showAddTxDialog = false
            }
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CapitalSubTab.entries.forEach { tab ->
                FilterChip(
                    selected = subTab == tab,
                    onClick = { subTab = tab },
                    label = { Text(tab.label) },
                    modifier = Modifier.testTag("capital_subtab_${tab.name.lowercase()}")
                )
            }
        }

        when (subTab) {
            CapitalSubTab.ALLOCATIONS -> AllocationsContent(
                uiState = uiState,
                onSetInitialDeposit = onSetInitialDeposit,
                onSaveBundle = onUpdateCapitalBundle
            )

            CapitalSubTab.WITHDRAWALS -> WithdrawalsContent(
                uiState = uiState,
                hasNotificationPermission = hasNotificationPermission,
                onRequestNotifications = onRequestNotifications,
                onSaveBundle = onUpdateCapitalBundle,
                onPrepareDraft = onPrepareWithdrawalDraft,
                onConfirmSubmit = onConfirmSubmitWithdrawal,
                onCancel = onCancelWithdrawal
            )

            CapitalSubTab.RISK_RULES -> RiskRulesTabContent(
                bundle = uiState.capitalBundle,
                onSaveBundle = onUpdateCapitalBundle
            )

            CapitalSubTab.LEDGER -> LedgerContent(
                transactions = uiState.ledgerTransactions,
                currency = uiState.financialState.currency,
                realisedProfit = uiState.financialState.realisedTradingProfit,
                totalDeposits = uiState.financialState.totalDeposits,
                totalWithdrawals = uiState.financialState.totalCompletedWithdrawals,
                onOpenAddDialog = { showAddTxDialog = true }
            )
        }
    }
}

@Composable
private fun AllocationsContent(
    uiState: TerminalUiState,
    onSetInitialDeposit: (Double) -> Unit,
    onSaveBundle: (FullCapitalConfigBundle, String) -> Unit
) {
    val palette = LocalTerminalPalette.current
    val fin = uiState.financialState
    val bundle = uiState.capitalBundle
    val alloc = bundle.allocation

    val currentInitialDep = uiState.ledgerTransactions
        .firstOrNull { it.externalRef == "initial_deposit" }?.amountUsd
        ?: uiState.mt5Config.initialDeposit
    var initialDepositText by remember(currentInitialDep) {
        mutableStateOf(String.format(Locale.US, "%.2f", currentInitialDep))
    }

    var mode by remember(alloc) { mutableStateOf(alloc.mode) }
    var tradingPct by remember(alloc) { mutableFloatStateOf(alloc.tradingAllocationPct.toFloat()) }
    var protectedPct by remember(alloc) { mutableFloatStateOf(alloc.protectedReservePct.toFloat()) }
    var withdrawPct by remember(alloc) { mutableFloatStateOf(alloc.withdrawalReservePct.toFloat()) }
    var reinvestPct by remember(alloc) { mutableFloatStateOf(alloc.reinvestmentPoolPct.toFloat()) }
    var emergencyPct by remember(alloc) { mutableFloatStateOf(alloc.emergencyBufferPct.toFloat()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Initial Account Deposit Card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Savings, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Initial Account Deposit (${fin.currency})", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "Starting account balance for trading and AI bot position sizing. Tracked separately from trading profits.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(250.0, 500.0, 1000.0, 2500.0, 5000.0, 10000.0).forEach { preset ->
                            FilterChip(
                                selected = kotlin.math.abs(currentInitialDep - preset) < 1.0,
                                onClick = {
                                    initialDepositText = String.format(Locale.US, "%.2f", preset)
                                    onSetInitialDeposit(preset)
                                },
                                label = { Text("$${preset.toInt()}") }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = initialDepositText,
                            onValueChange = { initialDepositText = it },
                            label = { Text("Initial Deposit (${fin.currency})") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("input_initial_deposit")
                        )
                        Button(
                            onClick = {
                                val amt = initialDepositText.toDoubleOrNull() ?: currentInitialDep
                                onSetInitialDeposit(amt)
                            },
                            modifier = Modifier.testTag("save_initial_deposit_button")
                        ) {
                            Text("Set")
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.AccountBalanceWallet, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Reconciled Capital & Reserve Buckets", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = if (fin.isLiveAuthorised) "Broker Account Synced" else "Account Summary • Deposits separated from P&L",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CapitalStatTile("Balance", "$${fmtMoney(fin.accountBalance)}", Modifier.weight(1f))
                        CapitalStatTile("Equity", "$${fmtMoney(fin.equity)}", Modifier.weight(1f))
                        CapitalStatTile("Deployable", "$${fmtMoney(fin.deployableTradingCapital)}", Modifier.weight(1f), palette.boomBull)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CapitalStatTile("Protected", "$${fmtMoney(fin.protectedReserve)}", Modifier.weight(1f))
                        CapitalStatTile("Withdraw Rsv", "$${fmtMoney(fin.allocatedWithdrawalReserve)}", Modifier.weight(1f))
                        CapitalStatTile("Pending Out", "$${fmtMoney(fin.pendingWithdrawals)}", Modifier.weight(1f), palette.alertAmber)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CapitalStatTile("Reinvest Pool", "$${fmtMoney(fin.reinvestmentPool)}", Modifier.weight(1f))
                        CapitalStatTile("Emergency", "$${fmtMoney(fin.emergencyBuffer)}", Modifier.weight(1f))
                        CapitalStatTile(
                            "Trading Profit",
                            String.format(Locale.US, "%+.2f$", fin.realisedTradingProfit),
                            Modifier.weight(1f),
                            if (fin.realisedTradingProfit >= 0) palette.boomBull else palette.crashBear
                        )
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Capital Bucket Allocation", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = mode == AllocationMode.PERCENTAGE,
                            onClick = { mode = AllocationMode.PERCENTAGE },
                            label = { Text("Percentage (%)") }
                        )
                        FilterChip(
                            selected = mode == AllocationMode.FIXED_AMOUNT,
                            onClick = { mode = AllocationMode.FIXED_AMOUNT },
                            label = { Text("Fixed Reserve ($)") }
                        )
                    }

                    PctSliderRow("Active Trading", tradingPct) { tradingPct = it }
                    PctSliderRow("Protected Reserve", protectedPct) { protectedPct = it }
                    PctSliderRow("Withdrawal Lock", withdrawPct) { withdrawPct = it }
                    PctSliderRow("Reinvestment", reinvestPct) { reinvestPct = it }
                    PctSliderRow("Emergency Buffer", emergencyPct) { emergencyPct = it }

                    Button(
                        onClick = {
                            val updated = bundle.copy(
                                allocation = alloc.copy(
                                    mode = mode,
                                    tradingAllocationPct = tradingPct.toDouble(),
                                    protectedReservePct = protectedPct.toDouble(),
                                    withdrawalReservePct = withdrawPct.toDouble(),
                                    reinvestmentPoolPct = reinvestPct.toDouble(),
                                    emergencyBufferPct = emergencyPct.toDouble()
                                )
                            )
                            onSaveBundle(updated, "Update capital bucket allocations")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_capital_alloc_button")
                    ) {
                        Text("Save Capital Rules (Undoable)")
                    }
                }
            }
        }
    }
}

@Composable
private fun WithdrawalsContent(
    uiState: TerminalUiState,
    hasNotificationPermission: Boolean,
    onRequestNotifications: () -> Unit,
    onSaveBundle: (FullCapitalConfigBundle, String) -> Unit,
    onPrepareDraft: (amountUsd: Double, currency: String, destination: String, method: String) -> Unit,
    onConfirmSubmit: (WithdrawalRequest) -> Unit,
    onCancel: (WithdrawalRequest) -> Unit
) {
    val palette = LocalTerminalPalette.current
    val fin = uiState.financialState
    val bundle = uiState.capitalBundle
    val wCfg = bundle.withdrawal

    var strategy by remember(wCfg) { mutableStateOf(wCfg.strategy) }
    var milestoneUsd by remember(wCfg) { mutableFloatStateOf(wCfg.profitMilestoneUsd.toFloat()) }
    var sharePct by remember(wCfg) { mutableFloatStateOf(wCfg.profitShareToWithdrawPct.toFloat()) }

    var draftAmountText by rememberSaveable { mutableStateOf("50.00") }
    var draftDestText by rememberSaveable { mutableStateOf("Primary Verified Wallet / Bank") }
    var draftMethodText by rememberSaveable { mutableStateOf(wCfg.preferredMethod) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Android Withdrawal Notification Banner
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (hasNotificationPermission) {
                    palette.boomContainer
                } else {
                    palette.alertAmber.copy(alpha = 0.14f)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (hasNotificationPermission) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff,
                            contentDescription = null,
                            tint = if (hasNotificationPermission) palette.boomBull else palette.alertAmber
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (hasNotificationPermission) {
                                "Android notifications active for withdrawal drafts, confirmations, milestones & status updates."
                            } else {
                                "Enable Android notifications to receive instant alerts whenever a withdrawal is requested or updated."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (!hasNotificationPermission) {
                        OutlinedButton(onClick = onRequestNotifications) {
                            Text("Enable")
                        }
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Lock, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "AI agents can calculate & notify you on profit milestones, but cannot autonomously submit withdrawals. Explicit user confirmation is required on every payout.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Withdrawable Funds & Strategy", style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CapitalStatTile("App-Estimated", "$${fmtMoney(fin.estimatedWithdrawable)}", Modifier.weight(1f), palette.boomBull)
                        CapitalStatTile(
                            "Provider-Confirmed",
                            fin.providerConfirmedWithdrawable?.let { "$${fmtMoney(it)}" } ?: "Not Linked",
                            Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        WithdrawalStrategy.entries.forEach { st ->
                            FilterChip(
                                selected = strategy == st,
                                onClick = { strategy = st },
                                label = { Text(st.label) }
                            )
                        }
                    }

                    Text("Profit Milestone: $${milestoneUsd.toInt()}", style = MaterialTheme.typography.labelLarge)
                    Slider(value = milestoneUsd, onValueChange = { milestoneUsd = it }, valueRange = 25f..1000f)

                    Text("Profit Share to Lock: ${sharePct.toInt()}%", style = MaterialTheme.typography.labelLarge)
                    Slider(value = sharePct, onValueChange = { sharePct = it }, valueRange = 10f..80f)

                    OutlinedButton(
                        onClick = {
                            onSaveBundle(
                                bundle.copy(
                                    withdrawal = wCfg.copy(
                                        strategy = strategy,
                                        profitMilestoneUsd = milestoneUsd.toDouble(),
                                        profitShareToWithdrawPct = sharePct.toDouble()
                                    )
                                ),
                                "Update withdrawal policy"
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save Withdrawal Strategy (Undoable)")
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Payments, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Request Withdrawal", style = MaterialTheme.typography.titleMedium)
                    }

                    OutlinedTextField(
                        value = draftAmountText,
                        onValueChange = { draftAmountText = it },
                        label = { Text("Amount (${fin.currency})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draftMethodText,
                        onValueChange = { draftMethodText = it },
                        label = { Text("Payout Method") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draftDestText,
                        onValueChange = { draftDestText = it },
                        label = { Text("Destination Account / Wallet") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            val amt = draftAmountText.toDoubleOrNull() ?: 0.0
                            onPrepareDraft(amt, fin.currency, draftDestText, draftMethodText)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("prepare_withdrawal_draft_button")
                    ) {
                        Text("Submit Withdrawal Request")
                    }
                }
            }
        }

        item {
            Text("Withdrawal Queue & History (${uiState.withdrawalRequests.size})", style = MaterialTheme.typography.titleMedium)
        }

        items(uiState.withdrawalRequests, key = { it.id }) { req ->
            WithdrawalRequestCard(
                request = req,
                onConfirmSubmit = { onConfirmSubmit(req) },
                onCancel = { onCancel(req) }
            )
        }
    }
}

@Composable
private fun RiskRulesTabContent(
    bundle: FullCapitalConfigBundle,
    onSaveBundle: (FullCapitalConfigBundle, String) -> Unit
) {
    val rules = bundle.protection
    var maxDailyLoss by remember(rules) { mutableFloatStateOf(rules.maxDailyLossPct.toFloat()) }
    var maxDd by remember(rules) { mutableFloatStateOf(rules.maxDrawdownPct.toFloat()) }
    var reduceAtDd by remember(rules) { mutableFloatStateOf(rules.reduceRiskOnDrawdownPct.toFloat()) }
    var floorUsd by remember(rules) { mutableFloatStateOf(rules.minimumProtectedFloorUsd.toFloat()) }
    var maxLosses by remember(rules) { mutableIntStateOf(rules.maxConsecutiveLosses) }
    var pauseOnBreach by remember(rules) { mutableStateOf(rules.pauseTradingOnBreach) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Shield, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Account Safety Limits", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "Automatically pause AI bots and send an alert whenever daily loss or drawdown reaches your protection limits.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Auto-Pause Bots on Limit Breach", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = pauseOnBreach, onCheckedChange = { pauseOnBreach = it })
                    }

                    Text("Max Daily Loss Cap: ${String.format(Locale.US, "%.1f%%", maxDailyLoss)}", style = MaterialTheme.typography.labelLarge)
                    Slider(value = maxDailyLoss, onValueChange = { maxDailyLoss = it }, valueRange = 1f..20f)

                    Text("Max Drawdown VETO: ${String.format(Locale.US, "%.1f%%", maxDd)}", style = MaterialTheme.typography.labelLarge)
                    Slider(value = maxDd, onValueChange = { maxDd = it }, valueRange = 5f..40f)

                    Text("Scale-Down Risk at DD: ${String.format(Locale.US, "%.1f%%", reduceAtDd)}", style = MaterialTheme.typography.labelLarge)
                    Slider(value = reduceAtDd, onValueChange = { reduceAtDd = it }, valueRange = 2f..20f)

                    Text("Minimum Protected Floor: $${floorUsd.toInt()}", style = MaterialTheme.typography.labelLarge)
                    Slider(value = floorUsd, onValueChange = { floorUsd = it }, valueRange = 0f..1000f)

                    Text("Max Consecutive Losses", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2, 3, 4, 5, 7).forEach { count ->
                            FilterChip(
                                selected = maxLosses == count,
                                onClick = { maxLosses = count },
                                label = { Text("$count") }
                            )
                        }
                    }

                    Button(
                        onClick = {
                            val updated = bundle.copy(
                                protection = rules.copy(
                                    maxDailyLossPct = maxDailyLoss.toDouble(),
                                    maxDrawdownPct = maxDd.toDouble(),
                                    maxConsecutiveLosses = maxLosses,
                                    pauseTradingOnBreach = pauseOnBreach,
                                    reduceRiskOnDrawdownPct = reduceAtDd.toDouble(),
                                    minimumProtectedFloorUsd = floorUsd.toDouble()
                                )
                            )
                            onSaveBundle(updated, "Update risk protection rules")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_risk_rules_button")
                    ) {
                        Text("Save Risk Rules (Undoable)")
                    }
                }
            }
        }
    }
}

@Composable
private fun WithdrawalRequestCard(
    request: WithdrawalRequest,
    onConfirmSubmit: () -> Unit,
    onCancel: () -> Unit
) {
    val palette = LocalTerminalPalette.current
    val statusColor = when (request.status) {
        WithdrawalStatus.COMPLETED -> palette.boomBull
        WithdrawalStatus.AWAITING_CONFIRMATION, WithdrawalStatus.PENDING, WithdrawalStatus.SUBMITTED -> palette.alertAmber
        WithdrawalStatus.FAILED, WithdrawalStatus.REJECTED, WithdrawalStatus.CANCELLED -> palette.crashBear
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "#${request.id} • ${request.currency} ${fmtMoney(request.amountUsd)}",
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily)
                )
                Surface(shape = RoundedCornerShape(6.dp), color = statusColor.copy(alpha = 0.16f)) {
                    Text(
                        text = request.status.label.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = "${request.method} → ${request.destinationLabel}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = request.statusNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!request.status.isTerminal) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (request.status == WithdrawalStatus.AWAITING_CONFIRMATION) {
                        Button(
                            onClick = onConfirmSubmit,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("confirm_withdrawal_${request.id}")
                        ) {
                            Icon(Icons.Outlined.CheckCircle, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Confirm & Submit")
                        }
                    }
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Cancel, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cancel")
                    }
                }
            }
        }
    }
}

@Composable
private fun LedgerContent(
    transactions: List<LedgerTransaction>,
    currency: String,
    realisedProfit: Double,
    totalDeposits: Double,
    totalWithdrawals: Double,
    onOpenAddDialog: () -> Unit
) {
    val palette = LocalTerminalPalette.current
    val fmt = remember { SimpleDateFormat("MMM dd HH:mm", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Account Statement ($currency)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Full record of deposits, payouts, and realised trade profits.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(onClick = onOpenAddDialog, modifier = Modifier.testTag("add_ledger_tx_button")) {
                    Icon(Icons.Outlined.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Entry")
                }
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CapitalStatTile("Deposits", "$${fmtMoney(totalDeposits)}", Modifier.weight(1f))
                CapitalStatTile("Withdrawals", "$${fmtMoney(totalWithdrawals)}", Modifier.weight(1f))
                CapitalStatTile(
                    "Pure Profit",
                    String.format(Locale.US, "%+.2f$", realisedProfit),
                    Modifier.weight(1f),
                    if (realisedProfit >= 0) palette.boomBull else palette.crashBear
                )
            }
        }

        items(transactions, key = { it.id }) { tx ->
            val amtColor = when {
                tx.type == LedgerTransactionType.DEPOSIT -> MaterialTheme.colorScheme.primary
                tx.type == LedgerTransactionType.WITHDRAWAL -> palette.alertAmber
                tx.amountUsd >= 0 -> palette.boomBull
                else -> palette.crashBear
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(tx.type.label, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "${fmt.format(Date(tx.createdAtMs))} • ${tx.note.ifBlank { tx.externalRef }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "%+.2f %s", tx.amountUsd, tx.currency),
                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
                        fontWeight = FontWeight.Bold,
                        color = amtColor
                    )
                }
            }
        }
    }
}

@Composable
private fun AddLedgerTransactionDialog(
    currency: String,
    onDismiss: () -> Unit,
    onConfirm: (LedgerTransactionType, Double, String, String) -> Unit
) {
    var selectedType by remember { mutableStateOf(LedgerTransactionType.DEPOSIT) }
    var amountText by remember { mutableStateOf("250.00") }
    var noteText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record Cash-Flow / Trade Entry") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        LedgerTransactionType.DEPOSIT,
                        LedgerTransactionType.WITHDRAWAL,
                        LedgerTransactionType.REALISED_TRADE,
                        LedgerTransactionType.SWAP_FEE
                    ).forEach { t ->
                        FilterChip(
                            selected = selectedType == t,
                            onClick = { selectedType = t },
                            label = { Text(t.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount ($currency, negative for loss)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Note / Reference") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.toDoubleOrNull() ?: 0.0
                    if (amt != 0.0) onConfirm(selectedType, amt, currency, noteText)
                }
            ) {
                Text("Save (Undoable)")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun PctSliderRow(
    label: String,
    value: Float,
    onChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(116.dp))
        Slider(value = value, onValueChange = onChange, valueRange = 0f..85f, modifier = Modifier.weight(1f))
        Text("${value.toInt()}%", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(36.dp))
    }
}

@Composable
private fun CapitalStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily), fontWeight = FontWeight.Bold, color = valueColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun fmtMoney(v: Double): String = String.format(Locale.US, "%.2f", v)
