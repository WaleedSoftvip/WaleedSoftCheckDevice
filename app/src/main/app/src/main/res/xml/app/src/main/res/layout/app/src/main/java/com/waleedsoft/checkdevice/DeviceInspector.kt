package com.waleedsoft.checkdevice

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class DeviceInspector(private val context: Context) {

    fun generateFullReport(): JSONObject {
        val report = JSONObject()
        val warnings = JSONArray()

        report.put("app", "Waleed Soft Check Device")
        report.put("serviceCenter", "WaleedSoft Service Center")
        report.put("timestamp", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))

        // 1. Device & OS
        val device = JSONObject().apply {
            put("brand", Build.BRAND)
            put("manufacturer", Build.MANUFACTURER)
            put("model", Build.MODEL)
            put("device", Build.DEVICE)
            put("board", Build.BOARD)
            put("hardware", Build.HARDWARE)
            put("socModel", if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else Build.HARDWARE)
            put("androidVersion", Build.VERSION.RELEASE)
            put("sdkInt", Build.VERSION.SDK_INT)
            put("securityPatch", if (Build.VERSION.SDK_INT >= 23) Build.VERSION.SECURITY_PATCH else "N/A")
            put("abis", Build.SUPPORTED_ABIS.joinToString(", "))
            put("bootloader", Build.BOOTLOADER)
        }
        report.put("device", device)

        // 2. Real RAM Check (/proc/meminfo vs ActivityManager)
        val amRamBytes = getActivityManagerRamBytes()
        val kernelRamBytes = getProcMemTotalBytes()
        val ramObj = JSONObject().apply {
            put("activityManagerMB", amRamBytes / (1024 * 1024))
            put("kernelProcMeminfoMB", kernelRamBytes / (1024 * 1024))
            put("approxTotalGB", "%.2f".format(Locale.US, kernelRamBytes / (1024.0 * 1024.0 * 1024.0)))
        }
        if (kernelRamBytes > 0 && amRamBytes > 0) {
            val diffRatio = abs(kernelRamBytes - amRamBytes).toDouble() / kernelRamBytes
            if (diffRatio > 0.15) {
                warnings.put("RAM mismatch between ActivityManager and /proc/meminfo (possible spoofing).")
            }
        }
        report.put("ram", ramObj)

        // 3. Real Storage Check (/data partition)
        val stat = StatFs(Environment.getDataDirectory().path)
        val totalStorageBytes = stat.totalBytes
        val availStorageBytes = stat.availableBytes
        val storageObj = JSONObject().apply {
            put("totalGB", "%.2f".format(Locale.US, totalStorageBytes / (1024.0 * 1024.0 * 1024.0)))
            put("availableGB", "%.2f".format(Locale.US, availStorageBytes / (1024.0 * 1024.0 * 1024.0)))
        }
        report.put("storage", storageObj)

        // 4. CPU Info
        val cpuObj = JSONObject().apply {
            put("cores", Runtime.getRuntime().availableProcessors())
            put("cpuInfoSummary", readCpuInfoSummary())
        }
        report.put("cpu", cpuObj)

        // 5. Battery Info
        val batteryStatus = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (batteryStatus != null) {
            val level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val temp = batteryStatus.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) / 10.0
            val voltage = batteryStatus.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
            val health = batteryStatus.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)
            val healthText = when (health) {
                BatteryManager.BATTERY_HEALTH_GOOD -> "GOOD"
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> "OVERHEAT"
                BatteryManager.BATTERY_HEALTH_DEAD -> "DEAD"
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "OVER_VOLTAGE"
                else -> "UNKNOWN"
            }
            if (health != BatteryManager.BATTERY_HEALTH_GOOD) {
                warnings.put("Battery health abnormal: $healthText")
            }
            if (temp >= 45.0) {
                warnings.put("High battery temperature: ${temp}C")
            }
            report.put("battery", JSONObject().apply {
                put("percent", if (scale > 0) (level * 100 / scale) else -1)
                put("temperatureC", temp)
                put("voltageMV", voltage)
                put("health", healthText)
            })
        }

        // 6. Basic Root Check
        val isRooted = checkBasicRoot()
        report.put("isRooted", isRooted)
        if (isRooted) warnings.put("Root indicators detected (su / test-keys).")

        report.put("warnings", warnings)
        return report
    }

    fun formatReadableText(report: JSONObject): String {
        val d = report.getJSONObject("device")
        val r = report.getJSONObject("ram")
        val s = report.getJSONObject("storage")
        val c = report.getJSONObject("cpu")
        val b = report.optJSONObject("battery")
        val w = report.getJSONArray("warnings")

        return buildString {
            appendLine("=== DEVICE INFO ===")
            appendLine("Brand / Model : ${d.optString("brand")} ${d.optString("model")}")
            appendLine("Board / HW    : ${d.optString("board")} / ${d.optString("hardware")}")
            appendLine("SoC Model     : ${d.optString("socModel")}")
            appendLine("Android       : ${d.optString("androidVersion")} (API ${d.optInt("sdkInt")})")
            appendLine("Security Patch: ${d.optString("securityPatch")}")
            appendLine("Bootloader    : ${d.optString("bootloader")}")
            appendLine("ABIs          : ${d.optString("abis")}")
            appendLine()
            appendLine("=== RAM (ANTI-SPOOF) ===")
            appendLine("Kernel Total  : ${r.optString("approxTotalGB")} GB (${r.optLong("kernelProcMeminfoMB")} MB)")
            appendLine("System API    : ${r.optLong("activityManagerMB")} MB")
            appendLine()
            appendLine("=== REAL STORAGE (/data) ===")
            appendLine("Total         : ${s.optString("totalGB")} GB")
            appendLine("Available     : ${s.optString("availableGB")} GB")
            appendLine()
            appendLine("=== CPU ===")
            appendLine("Cores         : ${c.optInt("cores")}")
            appendLine("Summary       : ${c.optString("cpuInfoSummary")}")
            appendLine()
            if (b != null) {
                appendLine("=== BATTERY ===")
                appendLine("Level         : ${b.optInt("percent")}%")
                appendLine("Health        : ${b.optString("health")}")
                appendLine("Voltage       : ${b.optInt("voltageMV")} mV")
                appendLine("Temperature   : ${b.optDouble("temperatureC")} C")
                appendLine()
            }
            appendLine("=== SECURITY ===")
            appendLine("Rooted        : ${report.optBoolean("isRooted")}")
            appendLine()
            appendLine("=== WARNINGS (${w.length()}) ===")
            if (w.length() == 0) {
                appendLine("No issues detected.")
            } else {
                for (i in 0 until w.length()) {
                    appendLine("- ${w.getString(i)}")
                }
            }
        }
    }

    fun exportReportFile(report: JSONObject): File {
        val fileName = "WaleedSoft_Report_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.json"
        val file = File(context.cacheDir, fileName)
        file.writeText(report.toString(2))
        return file
    }

    private fun getActivityManagerRamBytes(): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.totalMem
    }

    private fun getProcMemTotalBytes(): Long {
        return try {
            val line = File("/proc/meminfo").useLines { lines ->
                lines.firstOrNull { it.startsWith("MemTotal:") }
            } ?: return 0L
            val kb = line.replace(Regex("[^0-9]"), "").toLongOrNull() ?: return 0L
            kb * 1024L
        } catch (_: Exception) {
            0L
        }
    }

    private fun readCpuInfoSummary(): String {
        return try {
            File("/proc/cpuinfo").useLines { lines ->
                lines.filter {
                    it.startsWith("Hardware") || it.startsWith("Processor") || it.startsWith("model name")
                }.distinct().take(5).joinToString(" | ")
            }
        } catch (_: Exception) {
            "Unavailable"
        }
    }

    private fun checkBasicRoot(): Boolean {
        val paths = listOf(
            "/system/bin/su", "/system/xbin/su", "/sbin/su",
            "/system/app/Superuser.apk", "/data/local/xbin/su"
        )
        return paths.any { File(it).exists() } || (Build.TAGS?.contains("test-keys") == true)
    }
}
