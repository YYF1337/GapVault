package org.gapvault.cold.ui

import org.gapvault.shared.ui.*

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import android.content.Context
import org.gapvault.cold.ColdViewModel
import org.gapvault.cold.R
import org.gapvault.cold.vault.SignatureRecord
import org.gapvault.core.btc.PsbtWarning
import org.gapvault.core.dapp.DappRisk
import org.gapvault.core.network.NetworkCatalog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 冷端签名记录；可按网络筛选，数据来自本机签名过程。 */
@Composable
internal fun RecordsScreen(vm: ColdViewModel, networkKey: String = "") {
    var selectedKey by remember(networkKey) { mutableStateOf(networkKey) }
    val availableKeys = remember(vm.records) {
        vm.records.map { it.networkKey }.distinct()
    }
    val records = remember(vm.records, selectedKey) {
        if (selectedKey.isBlank()) vm.records
        else vm.records.filter { it.networkKey == selectedKey }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeader(
            stringResource(R.string.signsc_records_title),
            subtitle = stringResource(R.string.signsc_records_subtitle)
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GvChip(
                text = stringResource(R.string.signsc_records_all_networks),
                selected = selectedKey.isBlank(),
                onClick = { selectedKey = "" }
            )
            availableKeys.forEach { key ->
                GvChip(
                    text = NetworkCatalog.byKey(key)?.displayName ?: key,
                    selected = selectedKey == key,
                    onClick = { selectedKey = key }
                )
            }
        }
        if (records.isEmpty()) {
            EmptyHint(stringResource(R.string.signsc_records_empty))
        }
        records.forEach { record ->
            RecordCard(record)
        }
    }
}

@Composable
private fun RecordCard(record: SignatureRecord) {
    val networkName = NetworkCatalog.byKey(record.networkKey)?.displayName ?: record.network
    GvCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(record.walletLabel, style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.signsc_record_cold_sign, networkName),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(record.timestamp)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
        val evmTxHash = record.chain == "EVM" && record.txid.startsWith("0x") &&
            record.txid.length == 66
        QrDataField(
            label = when {
                evmTxHash -> stringResource(R.string.signsc_tx_hash)
                record.chain == "EVM" -> stringResource(R.string.signsc_signing_address)
                else -> stringResource(R.string.signsc_tx_id)
            },
            value = record.txid,
            maxLines = 2
        )
        if (record.address.isNotBlank() && record.address != record.txid) {
            Spacer(Modifier.height(6.dp))
            GvKeyValue(stringResource(R.string.signsc_signing_address), record.address)
        }
        if (record.txType.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            GvKeyValue(stringResource(R.string.signsc_record_type), record.txType)
        }
        if (record.targets.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            GvKeyValue(stringResource(R.string.signsc_record_targets), record.targets.joinToString(", "))
        }
        Spacer(Modifier.height(6.dp))
        GvKeyValue(
            stringResource(R.string.signsc_record_status),
            if (record.status == "signed") {
                stringResource(R.string.signsc_record_status_signed)
            } else {
                record.status
            }
        )
        if (record.chain == "BTC") {
            Spacer(Modifier.height(8.dp))
            GvDivider()
            Spacer(Modifier.height(8.dp))
            GvKeyValue(stringResource(R.string.signsc_input), record.inputSat?.let(::formatBtc) ?: stringResource(R.string.signsc_unknown))
            Spacer(Modifier.height(6.dp))
            GvKeyValue(stringResource(R.string.signsc_output), formatBtc(record.outputSat))
            Spacer(Modifier.height(6.dp))
            GvKeyValue(stringResource(R.string.signsc_fee), record.feeSat?.let(::formatBtc) ?: stringResource(R.string.signsc_unknown))
        }
        record.warningNames.forEach { name ->
            Spacer(Modifier.height(8.dp))
            GvBanner(warningLabel(LocalContext.current, name), error = true)
        }
    }
}

private fun warningLabel(context: Context, name: String): String =
    runCatching { warningText(PsbtWarning.valueOf(name), context) }
        .recoverCatching { DappRisk.valueOf(name).label }
        .getOrDefault(name)
