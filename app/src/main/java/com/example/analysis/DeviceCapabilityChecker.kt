package com.example.analysis

import android.app.ActivityManager
import android.content.Context

data class DeviceCapabilityProfile(
    val totalRamMb: Long,
    val cpuCores: Int,
    val isLowRamFlag: Boolean,
    val isLowResourceDevice: Boolean,
    val reason: String
)

object DeviceCapabilityChecker {

    private const val MIN_RECOMMENDED_RAM_MB = 3072L
    private const val MIN_RECOMMENDED_CORES = 4

    fun assess(context: Context): DeviceCapabilityProfile {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val hasMemInfo = runCatching {
            am?.getMemoryInfo(memInfo)
            true
        }.getOrDefault(false)

        val totalRamMb = if (hasMemInfo && memInfo.totalMem > 0L) {
            memInfo.totalMem / (1024L * 1024L)
        } else {
            4096L
        }
        val isLowRamFlag = runCatching { am?.isLowRamDevice ?: false }.getOrDefault(false)
        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        val isLowResource = isLowRamFlag ||
            totalRamMb < MIN_RECOMMENDED_RAM_MB ||
            cpuCores < MIN_RECOMMENDED_CORES

        val reason = when {
            isLowRamFlag -> "Low-RAM Android configuration detected"
            totalRamMb < MIN_RECOMMENDED_RAM_MB -> "${totalRamMb}MB RAM (under 3GB recommended for live detection)"
            cpuCores < MIN_RECOMMENDED_CORES -> "$cpuCores CPU cores (4+ recommended for live detection)"
            else -> "${totalRamMb}MB RAM · $cpuCores CPU cores"
        }

        return DeviceCapabilityProfile(
            totalRamMb = totalRamMb,
            cpuCores = cpuCores,
            isLowRamFlag = isLowRamFlag,
            isLowResourceDevice = isLowResource,
            reason = reason
        )
    }
}
