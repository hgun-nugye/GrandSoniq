package ntu.ntth.grandsoniq.core.audio

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter2
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thông tin thiết bị phát âm thanh đầu ra hiện tại (loa điện thoại, tai nghe dây hoặc Bluetooth).
 */
data class AudioOutputDeviceInfo(
    val label: String = DEFAULT_PHONE_LABEL,
    val isExternal: Boolean = false,
    val isBluetooth: Boolean = false
) {
    companion object {
        const val DEFAULT_PHONE_LABEL = "Điện thoại này"
    }
}

/**
 * Mô tả thuần Kotlin cho một thiết bị audio đầu ra để test logic ưu tiên độc lập với Android framework.
 */
data class OutputDeviceCandidate(
    val category: OutputCategory,
    val productName: String = ""
)

enum class OutputCategory {
    BLUETOOTH,
    WIRED_OR_USB,
    PHONE_BUILTIN,
    OTHER
}

sealed interface AudioOutputPickerLaunchResult {
    data object OpenedSystemMediaSwitcher : AudioOutputPickerLaunchResult
    data object OpenedVolumePanel : AudioOutputPickerLaunchResult
    data object OpenedBluetoothSettings : AudioOutputPickerLaunchResult
    data class Failed(val message: String) : AudioOutputPickerLaunchResult
}

/**
 * Quản lý theo dõi thiết bị đầu ra audio hiện tại (Bluetooth / tai nghe / loa máy)
 * và mở bộ chọn thiết bị âm thanh gốc của hệ điều hành Android.
 */
@Singleton
class AudioOutputManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val appLocaleManager: AppLocaleManager
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)

    private val _currentDevice = MutableStateFlow(AudioOutputDeviceInfo())
    val currentDevice: StateFlow<AudioOutputDeviceInfo> = _currentDevice.asStateFlow()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshCurrentDevice()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshCurrentDevice()
        }
    }

    init {
        refreshCurrentDevice()
        runCatching {
            audioManager?.registerAudioDeviceCallback(
                deviceCallback,
                Handler(Looper.getMainLooper())
            )
        }
    }

    fun refreshCurrentDevice() {
        val manager = audioManager ?: return
        val outputs = runCatching {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        }.getOrNull().orEmpty()

        val candidates = outputs.map { info ->
            OutputDeviceCandidate(
                category = classifyDeviceType(info.type),
                productName = info.productName?.toString().orEmpty()
            )
        }
        _currentDevice.value = selectPreferredOutput(
            candidates = candidates,
            phoneLabel = appLocaleManager.getString(R.string.audio_output_phone),
            bluetoothFallbackLabel = appLocaleManager.getString(R.string.audio_output_bluetooth),
            wiredFallbackLabel = appLocaleManager.getString(R.string.audio_output_wired)
        )
    }

    fun openSystemOutputPicker(launchContext: Context = context): AudioOutputPickerLaunchResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val shown = runCatching {
                MediaRouter2.getInstance(launchContext).showSystemOutputSwitcher()
            }.getOrDefault(false)
            if (shown) {
                return AudioOutputPickerLaunchResult.OpenedSystemMediaSwitcher
            }
        }

        // SystemUI Media Output Dialog trên Android 11-13
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val switcherIntent = Intent(ACTION_LAUNCH_MEDIA_OUTPUT_DIALOG).apply {
                setPackage("com.android.systemui")
                putExtra("package_name", launchContext.packageName)
                if (launchContext !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            if (tryStartActivity(launchContext, switcherIntent)) {
                return AudioOutputPickerLaunchResult.OpenedSystemMediaSwitcher
            }
        }

        // Fallback chuẩn hệ điều hành Android: Panel âm lượng & chọn đầu ra / Cài đặt Bluetooth
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val volumePanelIntent = Intent(Settings.Panel.ACTION_VOLUME).apply {
                if (launchContext !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            if (tryStartActivity(launchContext, volumePanelIntent)) {
                return AudioOutputPickerLaunchResult.OpenedVolumePanel
            }
        }

        val btSettingsIntent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            if (launchContext !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return if (tryStartActivity(launchContext, btSettingsIntent)) {
            AudioOutputPickerLaunchResult.OpenedBluetoothSettings
        } else {
            AudioOutputPickerLaunchResult.Failed(
                appLocaleManager.getString(R.string.audio_output_picker_failed)
            )
        }
    }

    private fun tryStartActivity(ctx: Context, intent: Intent): Boolean {
        val resolved = runCatching {
            intent.resolveActivity(ctx.packageManager)
        }.getOrNull() ?: return false
        if (resolved.packageName.isNullOrBlank()) return false
        return runCatching {
            ctx.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    companion object {
        private const val ACTION_LAUNCH_MEDIA_OUTPUT_DIALOG =
            "com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG"

        fun classifyDeviceType(type: Int): OutputCategory {
            if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            ) {
                return OutputCategory.BLUETOOTH
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                type == AudioDeviceInfo.TYPE_HEARING_AID
            ) {
                return OutputCategory.BLUETOOTH
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                type == AudioDeviceInfo.TYPE_BLE_HEADSET
            ) {
                return OutputCategory.BLUETOOTH
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                (type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                    type == AudioDeviceInfo.TYPE_BLE_BROADCAST)
            ) {
                return OutputCategory.BLUETOOTH
            }

            if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                type == AudioDeviceInfo.TYPE_AUX_LINE ||
                type == AudioDeviceInfo.TYPE_LINE_ANALOG
            ) {
                return OutputCategory.WIRED_OR_USB
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                type == AudioDeviceInfo.TYPE_USB_HEADSET
            ) {
                return OutputCategory.WIRED_OR_USB
            }

            if (type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
                type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            ) {
                return OutputCategory.PHONE_BUILTIN
            }

            return OutputCategory.OTHER
        }

        fun selectPreferredOutput(
            candidates: List<OutputDeviceCandidate>,
            phoneLabel: String = AudioOutputDeviceInfo.DEFAULT_PHONE_LABEL,
            bluetoothFallbackLabel: String = "Thiết bị Bluetooth",
            wiredFallbackLabel: String = "Tai nghe có dây"
        ): AudioOutputDeviceInfo {
            val bluetooth = candidates.firstOrNull { it.category == OutputCategory.BLUETOOTH }
            if (bluetooth != null) {
                val label = bluetooth.productName.trim()
                    .takeIf { it.isNotBlank() && !it.equals(Build.MODEL, ignoreCase = true) }
                    ?: bluetoothFallbackLabel
                return AudioOutputDeviceInfo(
                    label = label,
                    isExternal = true,
                    isBluetooth = true
                )
            }

            val wired = candidates.firstOrNull { it.category == OutputCategory.WIRED_OR_USB }
            if (wired != null) {
                val cleanName = wired.productName.trim()
                val label = if (
                    cleanName.isNotBlank() &&
                    !cleanName.equals(Build.MODEL, ignoreCase = true) &&
                    !cleanName.contains("usb-audio", ignoreCase = true)
                ) {
                    cleanName
                } else {
                    wiredFallbackLabel
                }
                return AudioOutputDeviceInfo(
                    label = label,
                    isExternal = true,
                    isBluetooth = false
                )
            }

            return AudioOutputDeviceInfo(
                label = phoneLabel,
                isExternal = false,
                isBluetooth = false
            )
        }
    }
}
