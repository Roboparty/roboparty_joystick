// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 [cenliey]

package com.gamepad.controller.data.haptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import com.gamepad.controller.domain.model.HapticsEngine
import com.gamepad.controller.domain.model.HapticsEvent
import com.gamepad.controller.domain.model.HapticsTriggerOutcome
import com.gamepad.controller.domain.model.HapticsVibrator
import com.gamepad.controller.domain.model.TerminalType
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Android Vibrator 适配：无马达/权限/调用失败都不抛出，由策略静默降级。 */
internal class AndroidHapticsVibrator(context: Context) : HapticsVibrator {

    private val vibrator: Vibrator? = runCatching {
        val appContext = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE)
                as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    override fun hasVibrator(): Boolean =
        runCatching { vibrator?.hasVibrator() == true }.getOrDefault(false)

    override fun vibrate(timingsMs: LongArray): Boolean {
        val target = vibrator ?: return false
        if (timingsMs.isEmpty()) return false
        return try {
            // Web vibrate 数组从“振动”开始；Android waveform 第一项是延迟，补 0ms。
            val waveform = LongArray(timingsMs.size + 1).also {
                it[0] = 0L
                timingsMs.copyInto(it, destinationOffset = 1)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                target.vibrate(VibrationEffect.createWaveform(waveform, -1))
            } else {
                @Suppress("DEPRECATION")
                target.vibrate(waveform, -1)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "vibrate failed: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    private companion object {
        const val TAG = "Haptics"
    }
}

@Singleton
class HapticsController @Inject constructor(
    @ApplicationContext context: Context
) {
    private val engine = HapticsEngine(AndroidHapticsVibrator(context))

    fun trigger(
        event: HapticsEvent,
        enabled: Boolean,
        terminal: TerminalType
    ): HapticsTriggerOutcome {
        val outcome = engine.trigger(event, enabled, terminal)
        Log.i(
            TAG,
            "event=${event.wire} terminal=${terminal.name.lowercase()} enabled=${if (enabled) 1 else 0} " +
                "accepted=${if (outcome.accepted) 1 else 0} " +
                "result=${when {
                    outcome.suppressedReason != null -> "suppressed_${outcome.suppressedReason.name.lowercase()}"
                    outcome.vibrateSucceeded == true -> "vibrated"
                    else -> "vibrate_failed_degraded"
                }} pattern=${event.timingsMs.joinToString(",")}"
        )
        return outcome
    }

    companion object {
        const val TAG = "Haptics"
    }
}
