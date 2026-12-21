/*  Copyright (C) 2016-2024 Andreas Shimokawa, Andrzej Surowiec, Arjan
    Schrijver, Carsten Pfeiffer, Daniel Dakhno, Daniele Gobbetti, Ganblejs,
    gfwilliams, Gordon Williams, Johannes Tysiak, José Rebelo, marco.altomonte,
    Petr Vaněk, Taavi Eomäe

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.ui.miuix

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.AsyncTask
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.HeartRateUtils
import nodomain.freeyourgadget.gadgetbridge.activities.SettingsActivity
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsActivity
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSettingsPreferenceConst
import nodomain.freeyourgadget.gadgetbridge.activities.discovery.DiscoveryActivityV2
import nodomain.freeyourgadget.gadgetbridge.database.DBAccess
import nodomain.freeyourgadget.gadgetbridge.database.DBHandler
import nodomain.freeyourgadget.gadgetbridge.devices.DeviceManager
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.model.ActivitySample
import nodomain.freeyourgadget.gadgetbridge.model.DailyTotals
import nodomain.freeyourgadget.gadgetbridge.model.DeviceService
import nodomain.freeyourgadget.gadgetbridge.model.HeartRateSample
import nodomain.freeyourgadget.gadgetbridge.util.GB
import org.slf4j.LoggerFactory
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.NumberFormat
import java.util.GregorianCalendar
import java.util.Locale

/**
 * A Miuix (HyperOS style) re-implementation of the Gadgetbridge control center:
 * a list of the paired devices, with connection state, battery, daily activity
 * and live heart rate.
 *
 * Registered as a second launcher entry in the manifest, so it can coexist with
 * the classic [nodomain.freeyourgadget.gadgetbridge.activities.ControlCenterv2].
 */
class MiuixControlCenterActivity : AbstractMiuixActivity() {
    companion object {
        private val LOG = LoggerFactory.getLogger(MiuixControlCenterActivity::class.java)
        private const val REALTIME_HR_SAMPLE_TTL_MS = 5_000L
    }

    /** Immutable snapshot of a device, as rendered by the Compose UI. */
    private class UiDevice(
        val address: String,
        val name: String,
        val stateText: String,
        val iconRes: Int,
        val batteryLevel: Int,
        val busy: Boolean,
        val connected: Boolean,
        val initialized: Boolean,
        val heartRate: Int?,
        val steps: Long,
        val sleepMinutes: Long,
    )

    private val uiDevices = mutableStateListOf<UiDevice>()
    private val currentHeartRate = HashMap<GBDevice, Int>()
    private val currentHeartRateReceivedAt = HashMap<GBDevice, Long>()
    private val deviceActivityMap = HashMap<String, DailyTotals>()

    private val mReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                GBApplication.ACTION_QUIT -> finish()
                GBApplication.ACTION_LANGUAGE_CHANGE -> recreate()
                DeviceService.ACTION_REALTIME_SAMPLES -> {
                    val device = intent.getParcelableExtra<GBDevice>(GBDevice.EXTRA_DEVICE)
                    handleRealtimeSample(device, intent.getSerializableExtra(DeviceService.EXTRA_REALTIME_SAMPLE))
                }
                GBApplication.ACTION_NEW_DATA -> {
                    val device = intent.getParcelableExtra<GBDevice>(GBDevice.EXTRA_DEVICE)
                    refreshDailyTotals(device)
                }
                else -> refreshUi()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val filterLocal = IntentFilter()
        filterLocal.addAction(GBApplication.ACTION_LANGUAGE_CHANGE)
        filterLocal.addAction(GBApplication.ACTION_QUIT)
        filterLocal.addAction(GBApplication.ACTION_NEW_DATA)
        filterLocal.addAction(DeviceService.ACTION_REALTIME_SAMPLES)
        filterLocal.addAction(GBDevice.ACTION_DEVICE_CHANGED)
        filterLocal.addAction(DeviceManager.ACTION_DEVICES_CHANGED)
        LocalBroadcastManager.getInstance(this).registerReceiver(mReceiver, filterLocal)

        refreshDailyTotals(null)
        GBApplication.deviceService().requestDeviceInfo()
    }

    override fun onDestroy() {
        LocalBroadcastManager.getInstance(this).unregisterReceiver(mReceiver)
        super.onDestroy()
    }

    private fun refreshUi() {
        val now = SystemClock.elapsedRealtime()
        val devices = GBApplication.app().getDeviceManager().getDevices()
        val list = devices.map { dev ->
            val hr = currentHeartRate[dev]?.takeIf {
                val receivedAt = currentHeartRateReceivedAt[dev] ?: 0L
                now - receivedAt <= REALTIME_HR_SAMPLE_TTL_MS
            }
            val totals = deviceActivityMap[dev.address]
            UiDevice(
                address = dev.address,
                name = dev.aliasOrName,
                stateText = if (dev.isBusy) dev.busyTask else dev.getStateString(this),
                iconRes = dev.deviceCoordinator.defaultIconResource,
                batteryLevel = dev.getBatteryLevel(0),
                busy = dev.isBusy,
                connected = dev.isConnected,
                initialized = dev.isInitialized,
                heartRate = hr,
                steps = totals?.steps ?: 0L,
                sleepMinutes = totals?.sleep ?: 0L,
            )
        }
        uiDevices.clear()
        uiDevices.addAll(list)
    }

    private fun refreshDailyTotals(single: GBDevice?) {
        object : DBAccess("get miuix activity data", this, false) {
            override fun doInBackground(db: DBHandler) {
                val devices: List<GBDevice> = single?.let { listOf(it) }
                    ?: GBApplication.app().getDeviceManager().getDevices()
                for (dev in devices) {
                    val coordinator = dev.deviceCoordinator
                    val showActivityCard = GBApplication.getDevicePrefs(dev)
                        .getBoolean(DeviceSettingsPreferenceConst.PREFS_ACTIVITY_IN_DEVICE_CARD, true)
                    if ((coordinator.supportsStepCounter(dev) || coordinator.supportsSleepMeasurement(dev))
                        && showActivityCard
                    ) {
                        deviceActivityMap[dev.address] =
                            DailyTotals.getDailyTotalsForDevice(dev, GregorianCalendar.getInstance(), db)
                    }
                }
            }

            override fun onPostExecute(result: Any?) {
                refreshUi()
            }
        }.executeOnExecutor(AsyncTask.THREAD_POOL_EXECUTOR)
    }

    private fun handleRealtimeSample(device: GBDevice?, extra: Any?) {
        if (device == null) return
        val heartRate = when (extra) {
            is HeartRateSample -> extra.heartRate
            is ActivitySample -> extra.heartRate
            else -> null
        }
        if (heartRate != null && HeartRateUtils.getInstance().isValidHeartRateValue(heartRate)) {
            currentHeartRate[device] = heartRate
            currentHeartRateReceivedAt[device] = SystemClock.elapsedRealtime()
            refreshUi()
        }
    }

    private fun onDeviceClick(device: UiDevice) {
        if (device.initialized || device.connected) {
            GBApplication.app().getDeviceManager().getDevices()
                .firstOrNull { it.address == device.address }
                ?.let { DeviceSettingsActivity.start(this, it) }
        } else {
            GB.toast(baseContext, R.string.controlcenter_snackbar_connecting, Toast.LENGTH_LONG, GB.INFO)
            GBApplication.app().getDeviceManager().getDevices()
                .firstOrNull { it.address == device.address }
                ?.let { GBApplication.deviceService(it).connect() }
        }
    }

    private fun launchDiscovery() {
        startActivity(Intent(this, DiscoveryActivityV2::class.java))
    }

    // ------------------------------------------------------------------ UI

    @Composable
    override fun MiuixContent() {
        Scaffold(
            topBar = {
                SmallTopAppBar(
                    title = stringResource(R.string.title_activity_controlcenter_generic),
                    actions = {
                        IconButton(
                            onClick = { startActivity(Intent(this@MiuixControlCenterActivity, SettingsActivity::class.java)) }
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_settings),
                                contentDescription = stringResource(R.string.title_activity_settings),
                                tint = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    },
                )
            },
            floatingActionButton = {
                FloatingActionButton(onClick = { launchDiscovery() }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = stringResource(R.string.miuix_add_device_label),
                        tint = MiuixTheme.colorScheme.onPrimary,
                    )
                }
            },
        ) { padding ->
            if (uiDevices.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.miuix_no_devices),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = padding.calculateTopPadding() + 12.dp,
                        bottom = padding.calculateBottomPadding() + 88.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(uiDevices, key = { it.address }) { device ->
                        DeviceCard(device)
                    }
                }
            }
        }
    }

    @Composable
    private fun DeviceCard(device: UiDevice) {
        Card(modifier = Modifier.fillMaxWidth()) {
            BasicComponent(
                title = device.name,
                summary = buildSummary(device),
                startAction = {
                    Icon(
                        painter = painterResource(device.iconRes),
                        contentDescription = null,
                        tint = if (device.initialized) {
                            MiuixTheme.colorScheme.primary
                        } else {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary
                        },
                    )
                },
                endActions = {
                    device.heartRate?.let { hr ->
                        Text(
                            text = stringResource(R.string.miuix_hr_fmt, hr),
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    }
                    if (device.batteryLevel >= 0) {
                        Text(
                            text = stringResource(R.string.miuix_battery_fmt, device.batteryLevel),
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    }
                },
                onClick = { onDeviceClick(device) },
            )
        }
    }

    @Composable
    private fun buildSummary(device: UiDevice): String {
        val state = device.stateText
        val parts = mutableListOf(state)
        if (device.steps > 0) {
            parts.add(
                stringResource(
                    R.string.miuix_steps_fmt,
                    NumberFormat.getInstance(Locale.getDefault()).format(device.steps)
                )
            )
        }
        if (device.sleepMinutes > 0) {
            parts.add(
                stringResource(
                    R.string.miuix_sleep_fmt,
                    device.sleepMinutes / 60,
                    device.sleepMinutes % 60
                )
            )
        }
        return parts.joinToString(" · ")
    }
}
