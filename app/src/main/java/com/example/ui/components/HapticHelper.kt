package com.example.ui.components

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View

object HapticHelper {

    fun performTap(context: Context, view: View?, enabled: Boolean) {
        if (!enabled) return
        val vibrated = vibrateEffect(
            context = context,
            predefinedId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.EFFECT_TICK
            } else -1,
            fallbackDurationMs = 12L,
            fallbackAmplitude = 95
        )
        if (!vibrated) {
            performViewHaptic(view, HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    fun performShutter(context: Context, view: View?, enabled: Boolean) {
        if (!enabled) return
        val vibrated = vibrateEffect(
            context = context,
            predefinedId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.EFFECT_HEAVY_CLICK
            } else -1,
            fallbackDurationMs = 28L,
            fallbackAmplitude = 210
        )
        performViewHaptic(view, HapticFeedbackConstants.KEYBOARD_TAP)
        if (!vibrated) {
            performViewHaptic(view, HapticFeedbackConstants.LONG_PRESS)
        }
    }

    fun performSuccess(context: Context, view: View?, enabled: Boolean) {
        if (!enabled) return
        val vibrated = vibrateEffect(
            context = context,
            predefinedId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.EFFECT_DOUBLE_CLICK
            } else -1,
            fallbackDurationMs = 22L,
            fallbackAmplitude = 170
        )
        if (!vibrated && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            performViewHaptic(view, HapticFeedbackConstants.CONFIRM)
        }
    }

    fun performClick(context: Context, view: View?, enabled: Boolean) {
        if (!enabled) return
        val vibrated = vibrateEffect(
            context = context,
            predefinedId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.EFFECT_CLICK
            } else -1,
            fallbackDurationMs = 18L,
            fallbackAmplitude = 150
        )
        if (!vibrated) {
            performViewHaptic(view, HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    @Suppress("DEPRECATION")
    private fun performViewHaptic(view: View?, constant: Int) {
        if (view == null) return
        runCatching {
            view.performHapticFeedback(
                constant,
                HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING or
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateEffect(
        context: Context,
        predefinedId: Int,
        fallbackDurationMs: Long,
        fallbackAmplitude: Int
    ): Boolean {
        return runCatching {
            val vibrator = getVibrator(context) ?: return@runCatching false
            if (!vibrator.hasVibrator()) return@runCatching false

            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && predefinedId >= 0 -> {
                    vibrator.vibrate(VibrationEffect.createPredefined(predefinedId))
                    true
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> {
                    vibrator.vibrate(
                        VibrationEffect.createOneShot(fallbackDurationMs, fallbackAmplitude)
                    )
                    true
                }
                else -> {
                    vibrator.vibrate(fallbackDurationMs)
                    true
                }
            }
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun getVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}
