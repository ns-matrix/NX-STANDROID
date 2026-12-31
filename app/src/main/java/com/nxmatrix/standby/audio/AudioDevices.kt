package com.nxmatrix.standby.audio

import android.media.AudioDeviceInfo
import android.media.AudioManager
import com.nxmatrix.standby.logic.AudioRoute

object AudioDevices {
    fun bluetooth(audio: AudioManager): AudioDeviceInfo? {
        val types = listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        )
        val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return types.firstNotNullOfOrNull { type -> outputs.firstOrNull { it.type == type } }
    }

    fun speaker(audio: AudioManager): AudioDeviceInfo? =
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }

    /** Device to force, or null to leave Android's normal routing. */
    fun preferred(audio: AudioManager, route: AudioRoute): AudioDeviceInfo? = when (route) {
        AudioRoute.PHONE -> speaker(audio)
        AudioRoute.BLUETOOTH -> bluetooth(audio)
        AudioRoute.AUTO -> null
    }
}
