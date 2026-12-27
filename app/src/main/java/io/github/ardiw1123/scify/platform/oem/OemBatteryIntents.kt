package io.github.ardiw1123.scify.platform.oem

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.util.Locale

data class OemBatteryTarget(
    val vendorName: String,
    val guidanceKey: String,
    val intent: Intent,
)

class OemBatteryIntents(
    private val context: Context,
) {
    fun resolveBestTarget(): OemBatteryTarget {
        val candidates = buildCandidateTargets()
        val packageManager = context.packageManager
        return candidates.firstOrNull { candidate ->
            packageManager.resolveActivity(candidate.intent, PackageManager.MATCH_DEFAULT_ONLY) != null
        } ?: fallbackAppDetailsTarget()
    }

    fun openBatterySettings(): Boolean {
        val candidates = buildCandidateTargets()
        val packageManager = context.packageManager
        for (target in candidates) {
            val resolved = packageManager.resolveActivity(target.intent, PackageManager.MATCH_DEFAULT_ONLY)
            if (resolved == null) continue
            try {
                context.startActivity(target.intent)
                return true
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
        }
        return runCatching {
            context.startActivity(fallbackAppDetailsTarget().intent)
            true
        }.getOrDefault(false)
    }

    private fun buildCandidateTargets(): List<OemBatteryTarget> {
        val pkgUri = Uri.parse("package:${context.packageName}")
        val manufacturer = runCatching { Build.MANUFACTURER }.getOrNull()
            ?.trim()
            ?.lowercase(Locale.US)
            .orEmpty()
        val isXiaomiFamily = manufacturer == "xiaomi" || manufacturer == "redmi" || manufacturer == "poco"
        val targets = mutableListOf<OemBatteryTarget>()
        // 1. Xiaomi / Redmi / Poco
        if (isXiaomiFamily) {
            targets += OemBatteryTarget(
                vendorName = "Xiaomi",
                guidanceKey = "oem_xiaomi_autostart",
                intent = Intent("miui.intent.action.OP_AUTO_START")
                    .setPackage("com.miui.securitycenter")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        targets += listOf(
            OemBatteryTarget(
                vendorName = "Xiaomi",
                guidanceKey = "oem_xiaomi_battery",
                intent = Intent().setComponent(
                    ComponentName(
                        "com.miui.securitycenter",
                        "com.miui.securitycenter.PowerHideModeActivity",
                    ),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            OemBatteryTarget(
                vendorName = "Xiaomi",
                guidanceKey = "oem_xiaomi_battery",
                intent = Intent().setComponent(
                    ComponentName(
                        "com.miui.powerkeeper",
                        "com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
                    ),
                )
                    .putExtra("package_name", context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            // 2. Samsung
            OemBatteryTarget(
                vendorName = "Samsung",
                guidanceKey = "oem_samsung_battery",
                intent = Intent().setComponent(
                    ComponentName(
                        "com.samsung.android.lool",
                        "com.samsung.android.sm.battery.ui.BatteryActivity",
                    ),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            OemBatteryTarget(
                vendorName = "Samsung",
                guidanceKey = "oem_samsung_battery",
                intent = Intent().setComponent(
                    ComponentName(
                        "com.samsung.android.sm_cn",
                        "com.samsung.android.sm.battery.ui.BatteryActivity",
                    ),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            // 3. Oppo / Realme / OnePlus
            OemBatteryTarget(
                vendorName = "Oppo",
                guidanceKey = "oem_oppo_battery",
                intent = Intent().setComponent(
                    ComponentName(
                        "com.oplus.battery",
                        "com.oplus.powermanager.fuelgaue.PowerControlActivity",
                    ),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            OemBatteryTarget(
                vendorName = "Oppo",
                guidanceKey = "oem_oppo_autostart",
                intent = Intent().setComponent(
                    ComponentName(
                        "com.coloros.safecenter",
                        "com.coloros.safecenter.permission.startup.StartupAppListActivity",
                    ),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            OemBatteryTarget(
                vendorName = "Oppo",
                guidanceKey = "oem_oppo_autostart",
                intent = Intent().setComponent(
                    ComponentName(
                        "com.coloros.safecenter",
                        "com.coloros.safecenter.startupapp.StartupAppListActivity",
                    ),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            // 4. Vivo / iQOO
            OemBatteryTarget(
                vendorName = "Vivo",
                guidanceKey = "oem_vivo_autostart",
                intent = Intent().setComponent(
                    ComponentName(
                        "com.iqoo.secure",
                        "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
                    ),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            OemBatteryTarget(
                vendorName = "Vivo",
                guidanceKey = "oem_vivo_autostart",
                intent = Intent().setComponent(
                    ComponentName(
                        "com.vivo.permissionmanager",
                        "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
                    ),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            // 5. Huawei / Honor
            OemBatteryTarget(
                vendorName = "Huawei",
                guidanceKey = "oem_huawei_startup",
                intent = Intent().setComponent(
                    ComponentName(
                        "com.huawei.systemmanager",
                        "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity",
                    ),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            OemBatteryTarget(
                vendorName = "Huawei",
                guidanceKey = "oem_huawei_startup",
                intent = Intent().setComponent(
                    ComponentName(
                        "com.huawei.systemmanager",
                        "com.huawei.systemmanager.optimize.process.ProtectActivity",
                    ),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            // 6. Standard Android fallback chain
            OemBatteryTarget(
                vendorName = "Android",
                guidanceKey = "android_ignore_battery_optimizations",
                intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(pkgUri)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            OemBatteryTarget(
                vendorName = "Android",
                guidanceKey = "android_battery_optimization_list",
                intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            fallbackAppDetailsTarget(),
        )
        return targets
    }

    private fun fallbackAppDetailsTarget(): OemBatteryTarget = OemBatteryTarget(
        vendorName = "Android",
        guidanceKey = "android_app_details",
        intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
