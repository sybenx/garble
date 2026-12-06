package org.stypox.dicio.gar.car

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import org.stypox.dicio.R
import org.stypox.dicio.gar.settings.GarSettings
import org.stypox.dicio.settings.ui.SettingsItem

/** A paired device, for the picker. */
private data class Paired(val address: String, val name: String, val car: Boolean)

/**
 * GAR. "Your car" in Assistant and voice: the paired Bluetooth devices the user marks as their
 * car (gar/DESIGN.md, "Driving and Bluetooth hands-free"). Asks for Nearby devices access first
 * when it is missing. Cars are listed first.
 */
@Composable
fun GarCarSetting(
    settings: GarSettings,
    save: (List<Pair<String, String>>) -> Unit,
) {
    val context = LocalContext.current
    var picking by remember { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) picking = true }

    val marked = settings.carDevicesList
    SettingsItem(
        modifier = Modifier.clickable {
            if (hasPermission(context)) {
                picking = true
            } else {
                askPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
            }
        },
        title = stringResource(R.string.gar_car_device),
        icon = Icons.Default.DirectionsCar,
        description = if (marked.isEmpty()) {
            stringResource(R.string.gar_car_device_none)
        } else {
            marked.joinToString(", ") { it.name.ifBlank { it.address } }
        },
    )

    if (picking) {
        val paired = remember { paired(context) }
        var chosen by remember { mutableStateOf(marked.map { it.address }.toSet()) }
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text(stringResource(R.string.gar_car_pick_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (paired.isEmpty()) {
                        Text(stringResource(R.string.gar_car_pick_empty))
                    }
                    paired.forEach { device ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    chosen = if (device.address in chosen) {
                                        chosen - device.address
                                    } else {
                                        chosen + device.address
                                    }
                                }
                                .padding(vertical = 4.dp),
                        ) {
                            Checkbox(checked = device.address in chosen, onCheckedChange = null)
                            Text(device.name, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val names = paired.associate { it.address to it.name } +
                        marked.associate { it.address to it.name }
                    save(chosen.map { it to (names[it] ?: it) })
                    picking = false
                }) { Text(stringResource(R.string.gar_car_pick_save)) }
            },
            dismissButton = {
                TextButton(onClick = { picking = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

private fun hasPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
        PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission") // asked for before the picker opens
private fun paired(context: Context): List<Paired> = try {
    context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
        .map {
            Paired(
                address = it.address,
                name = it.name ?: it.address,
                car = GarCarRules.kindOfClass(it.bluetoothClass?.deviceClass) == HandsFreeKind.CAR,
            )
        }
        .sortedWith(compareByDescending<Paired> { it.car }.thenBy { it.name.lowercase() })
} catch (e: RuntimeException) {
    listOf()
}
