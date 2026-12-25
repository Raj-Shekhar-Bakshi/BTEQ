package com.example.bteq.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Monitors real-time audio output devices and the currently routed output
 * using [AudioManager] and [AudioDeviceCallback] (no Bluetooth scanning permission required).
 */
class AudioOutputDeviceMonitor(
    context: Context,
    private val listener: Listener
) {

    data class OutputDevice(
        val id: Int,
        val productName: String,
        val type: Int,
        val typeLabel: String,
        val isRouted: Boolean
    )

    data class Snapshot(
        val routedDevice: OutputDevice?,
        val availableDevices: List<OutputDevice>
    )

    fun interface Listener {
        fun onAudioOutputsChanged(snapshot: Snapshot)
    }

    private val audioManager: AudioManager? =
        context.applicationContext.getSystemService(AudioManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var registered = false

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            dispatchCurrentOutputs()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            dispatchCurrentOutputs()
        }
    }

    /** Call from Activity.onStart() to begin listening for route changes. */
    fun start() {
        val am = audioManager ?: return
        if (!registered) {
            am.registerAudioDeviceCallback(deviceCallback, mainHandler)
            registered = true
        }
        dispatchCurrentOutputs()
    }

    /** Call from Activity.onStop() to avoid leaking the callback. */
    fun stop() {
        val am = audioManager ?: return
        if (registered) {
            try {
                am.unregisterAudioDeviceCallback(deviceCallback)
            } catch (_: Exception) {
            }
            registered = false
        }
    }

    /** Computes the latest available outputs and active route on demand. */
    fun querySnapshot(): Snapshot {
        val am = audioManager ?: return Snapshot(null, emptyList())
        val rawOutputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)

        val supported = mutableListOf<AudioDeviceInfo>()
        for (info in rawOutputs) {
            if (info.isSink && typeLabelFor(info.type) != null) {
                supported.add(info)
            }
        }

        val routedInfo = selectRoutedDevice(am, supported)
        val routedId = routedInfo?.id

        val devices = supported.map { info ->
            val label = typeLabelFor(info.type) ?: "Unknown Output"
            val rawName = info.productName?.toString()?.trim()
            val safeName = if (!rawName.isNullOrEmpty()) rawName else label
            OutputDevice(
                id = info.id,
                productName = safeName,
                type = info.type,
                typeLabel = label,
                isRouted = (info.id == routedId)
            )
        }.sortedWith(
            compareByDescending<OutputDevice> { it.isRouted }
                .thenByDescending { routePriority(it.type) }
                .thenBy { it.productName.lowercase() }
        )

        val routedDevice = devices.firstOrNull { it.isRouted }
        return Snapshot(routedDevice = routedDevice, availableDevices = devices)
    }

    private fun dispatchCurrentOutputs() {
        val snapshot = querySnapshot()
        mainHandler.post { listener.onAudioOutputsChanged(snapshot) }
    }

    private fun selectRoutedDevice(
        am: AudioManager,
        candidates: List<AudioDeviceInfo>
    ): AudioDeviceInfo? {
        if (candidates.isEmpty()) return null

        // On Android 12+ (API 31+), respect an explicit communication device if it matches a supported output.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val commDevice = am.communicationDevice
                if (commDevice != null) {
                    val match = candidates.firstOrNull { it.id == commDevice.id }
                    if (match != null && match.type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                        return match
                    }
                }
            } catch (_: Exception) {
            }
        }

        // Standard Android media output routing priority across supported sinks.
        return candidates.maxByOrNull { routePriority(it.type) }
    }

    companion object {
        @JvmStatic
        fun typeLabelFor(type: Int): String? {
            if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return "Bluetooth A2DP"
            if (type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES) return "Wired Headphones"
            if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET) return "Wired Headset"
            if (type == AudioDeviceInfo.TYPE_USB_HEADSET) return "USB Headset"
            if (type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) return "Built-in Speaker"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (type == AudioDeviceInfo.TYPE_BLE_HEADSET) return "BLE Headset"
                if (type == AudioDeviceInfo.TYPE_BLE_SPEAKER) return "BLE Speaker"
            }
            return null
        }

        private fun routePriority(type: Int): Int {
            if (type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES) return 60
            if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET) return 55
            if (type == AudioDeviceInfo.TYPE_USB_HEADSET) return 50
            if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return 40
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (type == AudioDeviceInfo.TYPE_BLE_HEADSET) return 35
                if (type == AudioDeviceInfo.TYPE_BLE_SPEAKER) return 30
            }
            if (type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) return 10
            return 0
        }
    }
}
