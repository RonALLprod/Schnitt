package app.absentmotion.platform

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

/**
 * Phone makers whose ROMs stop background work sooner than stock Android
 * (MIUI/HyperOS, EMUI/MagicOS, ColorOS/realme UI/OxygenOS, OriginOS/Funtouch,
 * Flyme and Transsion's HiOS/XOS). Detected so the app can shrink its
 * background caches and offer the maker's own autostart setting.
 */
internal object ChinesePhones {
    private val makers = setOf(
        "xiaomi", "redmi", "poco", "huawei", "honor", "oppo", "realme", "oneplus", "vivo", "iqoo",
        "meizu", "lenovo", "zte", "nubia", "tecno", "infinix", "itel",
    )

    /** The maker's family for a build, or null on a phone without an aggressive ROM. */
    fun brand(manufacturer: String?, brand: String?): String? {
        val maker = manufacturer.orEmpty().trim().lowercase()
        val model = brand.orEmpty().trim().lowercase()
        val known = makers.firstOrNull { it == maker || it == model || maker.startsWith(it) || model.startsWith(it) } ?: return null
        return when (known) {
            "xiaomi", "redmi", "poco" -> "Xiaomi"
            "huawei", "honor" -> "Huawei"
            "oppo", "realme", "oneplus" -> "Oppo"
            "vivo", "iqoo" -> "Vivo"
            "meizu" -> "Meizu"
            "lenovo", "zte", "nubia" -> "Lenovo"
            else -> "Transsion"
        }
    }

    fun current(): String? = brand(Build.MANUFACTURER, Build.BRAND)

    /**
     * Opens the maker's autostart list, or Android's battery-optimization list
     * when that page is not on this ROM.
     */
    fun openBackgroundSettings(context: Context): Boolean {
        val candidates = when (current()) {
            "Xiaomi" -> listOf(
                ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                ComponentName("com.miui.securitycenter", "com.miui.powercenter.PowerSettings"),
            )
            "Huawei" -> listOf(
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
            )
            "Oppo" -> listOf(
                ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                ComponentName("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity"),
                ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
            )
            "Vivo" -> listOf(
                ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
            )
            "Meizu" -> listOf(ComponentName("com.meizu.safe", "com.meizu.safe.permission.SmartBGActivity"))
            "Lenovo" -> listOf(ComponentName("com.lenovo.security", "com.lenovo.security.purebackground.PureBackgroundActivity"))
            "Transsion" -> listOf(ComponentName("com.transsion.phonemaster", "com.transsion.phonemaster.ui.power.PowerSavingActivity"))
            else -> emptyList()
        }
        for (component in candidates) {
            val intent = Intent().setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) return true
        }
        return runCatching {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }
}
