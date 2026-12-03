package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.PriceLevel
import com.example.data.model.PriceLevelType
import java.util.Locale

@Composable
fun LevelEditorDialog(
    symbol: String,
    defaultPrice: Double?,
    editingLevel: PriceLevel? = null,
    onDismiss: () -> Unit,
    onConfirm: (price: Double, label: String, type: PriceLevelType, note: String) -> Unit
) {
    var selectedType by remember(editingLevel) {
        mutableStateOf(editingLevel?.type ?: PriceLevelType.ALERT)
    }
    var priceText by remember(editingLevel, defaultPrice) {
        val seed = editingLevel?.price ?: defaultPrice ?: 0.0
        mutableStateOf(if (seed > 0.0) String.format(Locale.US, "%.4f", seed) else "")
    }
    var labelText by remember(editingLevel) {
        mutableStateOf(
            editingLevel?.label ?: when (selectedType) {
                PriceLevelType.SUPPORT -> "Support Zone"
                PriceLevelType.RESISTANCE -> "Resistance Zone"
                PriceLevelType.ALERT -> "Spike Target"
            }
        )
    }
    var noteText by remember(editingLevel) {
        mutableStateOf(editingLevel?.note ?: "")
    }
    var priceError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (editingLevel == null) "New Level • $symbol" else "Edit Level • $symbol",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Level Type",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    PriceLevelType.entries.forEach { type ->
                        FilterChip(
                            selected = selectedType == type,
                            onClick = {
                                val wasDefault = labelText in listOf(
                                    "Support Zone",
                                    "Resistance Zone",
                                    "Spike Target"
                                )
                                selectedType = type
                                if (wasDefault) {
                                    labelText = when (type) {
                                        PriceLevelType.SUPPORT -> "Support Zone"
                                        PriceLevelType.RESISTANCE -> "Resistance Zone"
                                        PriceLevelType.ALERT -> "Spike Target"
                                    }
                                }
                            },
                            label = {
                                Text(
                                    text = when (type) {
                                        PriceLevelType.SUPPORT -> "Support"
                                        PriceLevelType.RESISTANCE -> "Resist"
                                        PriceLevelType.ALERT -> "Alert"
                                    },
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            modifier = Modifier.testTag("level_type_${type.name.lowercase()}")
                        )
                    }
                }

                OutlinedTextField(
                    value = priceText,
                    onValueChange = {
                        priceText = it
                        priceError = null
                    },
                    label = { Text("Price") },
                    isError = priceError != null,
                    supportingText = priceError?.let { err -> { Text(err) } },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("level_price_input")
                )

                OutlinedTextField(
                    value = labelText,
                    onValueChange = { labelText = it },
                    label = { Text("Label") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("level_label_input")
                )

                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Trade Note (optional)") },
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("level_note_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = priceText.trim().toDoubleOrNull()
                    if (parsed == null || parsed <= 0.0) {
                        priceError = "Enter a valid positive price"
                        return@Button
                    }
                    onConfirm(
                        parsed,
                        labelText.trim().ifEmpty { selectedType.displayLabel },
                        selectedType,
                        noteText.trim()
                    )
                },
                modifier = Modifier
                    .padding(end = 4.dp)
                    .testTag("save_level_button")
            ) {
                Text(if (editingLevel == null) "Save" else "Update")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
