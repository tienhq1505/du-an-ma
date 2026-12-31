package com.sinhluc.app.system

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.sinhluc.app.model.OemAutostartGuide
import com.sinhluc.app.model.OemProfile

/**
 * Tự động phát hiện hãng máy, dòng máy, phiên bản Android và giao diện OEM
 * để hiển thị hướng dẫn bật Autostart / chạy nền sát nhất với điện thoại đang cài.
 */
object OemDeviceHelper {

    private fun readSystemProperty(key: String): String {
        return try {
            val clazz = Class.forName("android.os.SystemProperties")
            val getMethod = clazz.getMethod("get", String::class.java, String::class.java)
            (getMethod.invoke(null, key, "") as? String)?.trim().orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    fun detectOemProfile(): OemProfile {
        val combined = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        val hyperOsVer = readSystemProperty("ro.mi.os.version.name")
        val miuiVer = readSystemProperty("ro.miui.ui.version.name")

        return when {
            combined.contains("xiaomi") || combined.contains("redmi") || combined.contains("poco") ||
                hyperOsVer.isNotEmpty() || miuiVer.isNotEmpty() -> {
                if (hyperOsVer.isNotEmpty()) OemProfile.XIAOMI_HYPEROS else OemProfile.XIAOMI_MIUI
            }
            combined.contains("samsung") -> OemProfile.SAMSUNG_ONEUI
            combined.contains("oppo") || combined.contains("realme") || combined.contains("oneplus") -> {
                OemProfile.OPPO_COLOROS
            }
            combined.contains("vivo") || combined.contains("iqoo") -> OemProfile.VIVO_FUNTOUCH
            combined.contains("huawei") || combined.contains("honor") -> OemProfile.HUAWEI_HONOR
            combined.contains("asus") -> OemProfile.ASUS_ZENUI
            else -> OemProfile.STOCK_ANDROID
        }
    }

    fun buildDeviceSummary(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.orEmpty()
        val modelDisplay = if (model.startsWith(manufacturer, ignoreCase = true)) {
            model
        } else {
            "$manufacturer $model".trim()
        }
        val hyperOsVer = readSystemProperty("ro.mi.os.version.name")
        val miuiVer = readSystemProperty("ro.miui.ui.version.name")
        val skinSuffix = when {
            hyperOsVer.isNotEmpty() -> " • HyperOS $hyperOsVer"
            miuiVer.isNotEmpty() -> " • MIUI $miuiVer"
            else -> ""
        }
        return "$modelDisplay • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})$skinSuffix"
    }

    fun getAllGuides(): List<OemAutostartGuide> = listOf(
        OemAutostartGuide(
            profile = OemProfile.XIAOMI_HYPEROS,
            title = "Xiaomi / Redmi / POCO chạy HyperOS",
            steps = listOf(
                "Nhấn giữ biểu tượng Sinh Lực → Thông tin ứng dụng (hoặc nhấn nút bên dưới).",
                "Bật mục 'Tự khởi chạy trong nền' (Background autostart).",
                "Vào mục 'Tiết kiệm pin' ( hoặc 'Pin') → chọn 'Không hạn chế' (No restrictions).",
                "Tùy chọn thêm: mở Đa nhiệm → nhấn giữ thẻ Sinh Lực → bấm biểu tượng ổ khóa."
            ),
            note = "HyperOS chặn tự chạy lại sau khởi động máy nếu chưa bật 'Tự khởi chạy trong nền'."
        ),
        OemAutostartGuide(
            profile = OemProfile.XIAOMI_MIUI,
            title = "Xiaomi / Redmi / POCO chạy MIUI",
            steps = listOf(
                "Mở Thông tin ứng dụng của Sinh Lực (nút bên dưới).",
                "Bật công tắc 'Tự khởi chạy' (Autostart) và nhấn OK.",
                "Chọn 'Tiết kiệm pin' (Battery saver) → chọn 'Không hạn chế' (No restrictions).",
                "Trong mục 'Quyền khác', giữ quyền hiển thị thông báo trên màn hình khóa."
            ),
            note = "Trên MIUI, bật Autostart giúp RescheduleReceiver nhận BOOT_COMPLETED ổn định ngay sau khi khởi động lại."
        ),
        OemAutostartGuide(
            profile = OemProfile.SAMSUNG_ONEUI,
            title = "Samsung chạy One UI",
            steps = listOf(
                "Mở Thông tin ứng dụng của Sinh Lực → chọn mục 'Pin' (Battery).",
                "Chọn 'Không hạn chế' (Unrestricted) thay vì 'Đã tối ưu'.",
                "Vào Cài đặt → Pin (Chăm sóc thiết bị) → Giới hạn sử dụng dưới nền → kiểm tra Sinh Lực KHÔNG nằm trong 'Ứng dụng ngủ' hoặc 'Ứng dụng ngủ sâu', và thêm vào 'Ứng dụng không bao giờ tự động ngủ'."
            ),
            note = "Nếu để One UI đưa app vào 'Ứng dụng ngủ sâu' (Deep sleeping apps), mọi báo thức sẽ bị hệ thống xóa."
        ),
        OemAutostartGuide(
            profile = OemProfile.OPPO_COLOROS,
            title = "OPPO / Realme / OnePlus (ColorOS / Realme UI / OxygenOS)",
            steps = listOf(
                "Mở Thông tin ứng dụng của Sinh Lực → chọn 'Mức sử dụng pin' (Battery usage).",
                "Bật cả 'Cho phép hoạt động dưới nền' (Allow background activity) và 'Cho phép tự khởi chạy' (Allow auto launch).",
                "Trong màn Đa nhiệm, bấm menu 3 chấm trên thẻ Sinh Lực → chọn 'Khóa' (Lock)."
            ),
            note = "Cần bật 'Cho phép tự khởi chạy' để app đặt lại báo thức sau khi khởi động lại máy."
        ),
        OemAutostartGuide(
            profile = OemProfile.VIVO_FUNTOUCH,
            title = "Vivo / iQOO (Funtouch OS / OriginOS)",
            steps = listOf(
                "Mở Thông tin ứng dụng của Sinh Lực → 'Pin' → chọn 'Mức sử dụng pin cao dưới nền' / 'Không hạn chế'.",
                "Vào Cài đặt → Ứng dụng → Tự khởi động (Autostart) → bật công tắc cho Sinh Lực."
            ),
            note = "Vivo mặc định tắt Tự khởi động cho ứng dụng cài ngoài Google Play."
        ),
        OemAutostartGuide(
            profile = OemProfile.HUAWEI_HONOR,
            title = "Huawei / Honor (EMUI / MagicOS)",
            steps = listOf(
                "Vào Cài đặt → Pin → Khởi chạy ứng dụng (App launch).",
                "Tìm Sinh Lực → tắt 'Quản lý tự động', sau đó bật đủ 3 mục: Tự động khởi chạy, Khởi chạy phụ, Chạy dưới nền."
            ),
            note = "Cả 3 công tắc Quản lý thủ công cần được bật để không lỡ báo thức khi khóa máy lâu."
        ),
        OemAutostartGuide(
            profile = OemProfile.ASUS_ZENUI,
            title = "Asus / ROG Phone",
            steps = listOf(
                "Mở Mobile Manager → Auto-start Manager → bật cho phép Sinh Lực.",
                "Mở Thông tin ứng dụng → Pin → chọn 'Không hạn chế'."
            ),
            note = "Auto-start Manager của Asus có thể chặn nhận BOOT_COMPLETED nếu chưa cho phép."
        ),
        OemAutostartGuide(
            profile = OemProfile.STOCK_ANDROID,
            title = "Google Pixel / Android thuần (Motorola, Nokia, Nothing...)",
            steps = listOf(
                "Mở Thông tin ứng dụng của Sinh Lực → chọn 'Mức sử dụng pin của ứng dụng' (App battery usage).",
                "Bật 'Cho phép sử dụng dưới nền' và chọn chế độ 'Không hạn chế' (Unrestricted)."
            ),
            note = "Android thuần không có màn chặn Autostart riêng; chỉ cần tắt tối ưu pin ở trên là đủ."
        )
    )

    fun openAutostartOrAppDetails(context: Context) {
        val pkg = context.packageName
        val candidateIntents = listOf(
            // Xiaomi HyperOS / MIUI Autostart management
            Intent().apply {
                component = ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            },
            // Xiaomi App Permissions Editor
            Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                putExtra("extra_pkgname", pkg)
            },
            // OPPO / ColorOS Startup Manager
            Intent().apply {
                component = ComponentName(
                    "com.coloros.safecenter",
                    "com.coloros.safecenter.permission.startup.StartupAppListActivity"
                )
            },
            Intent().apply {
                component = ComponentName(
                    "com.oplus.safecenter",
                    "com.oplus.safecenter.startupapp.StartupAppListActivity"
                )
            },
            // Vivo Autostart
            Intent().apply {
                component = ComponentName(
                    "com.vivo.permissionmanager",
                    "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
                )
            },
            // Huawei / Honor Startup Manager
            Intent().apply {
                component = ComponentName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
                )
            },
            Intent().apply {
                component = ComponentName(
                    "com.hihonor.systemmanager",
                    "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
                )
            },
            // Asus Auto-start Manager
            Intent().apply {
                component = ComponentName(
                    "com.asus.mobilemanager",
                    "com.asus.mobilemanager.autostart.AutoStartActivity"
                )
            },
            // Luôn rơi về trang Thông tin ứng dụng chuẩn của Android nếu máy không có màn riêng
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", pkg, null)
            }
        )

        for (intent in candidateIntents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                return
            } catch (_: Throwable) {
                // Thử intent tiếp theo
            }
        }
    }
}
