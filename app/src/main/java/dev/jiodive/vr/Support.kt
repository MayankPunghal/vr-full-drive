package dev.jiodive.vr

import android.content.Context
import android.media.MediaDrm
import android.os.Build
import android.view.Display
import androidx.webkit.WebViewCompat
import com.google.cardboard.proto.CardboardDevice
import com.google.cardboard.sdk.qrcode.CardboardParamsUtils
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Manual viewer profile for headsets without a Cardboard QR code (JioDive). */
object Lens {
    fun save(c: Context, p: Prefs) {
        val params = CardboardDevice.DeviceParams.newBuilder()
            .setVendor("Reliance Jio")
            .setModel("JioDive (manual calibration)")
            .setInterLensDistance(p.ipd / 1000f)
            .setScreenToLensDistance(p.screenToLens / 1000f)
            .setTrayToLensDistance(p.trayToLens / 1000f)
            .setVerticalAlignment(CardboardDevice.DeviceParams.VerticalAlignmentType.BOTTOM)
            .setPrimaryButton(CardboardDevice.DeviceParams.ButtonType.INDIRECT_TOUCH)
            .addAllDistortionCoefficients(listOf(p.k1, p.k2))
            .addAllLeftEyeFieldOfViewAngles(listOf(p.fov, p.fov, p.fov, p.fov))
            .build()
        CardboardParamsUtils.writeDeviceParams(params.toByteArray(), c)
    }
}

/** Picks the highest refresh-rate mode at the current resolution. */
object HighRefresh {
    fun bestModeId(display: Display?): Int {
        val d = display ?: return 0
        val cur = d.mode
        return d.supportedModes
            .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            .maxByOrNull { it.refreshRate }?.modeId ?: 0
    }
}

/** Facts for the DRM spike page. */
object Diagnostics {
    private val WIDEVINE = UUID.fromString("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed")

    fun nativeInfo(c: Context): String {
        val o = JSONObject()
        o.put("device", "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        o.put("android", "${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
        o.put("webview", WebViewCompat.getCurrentWebViewPackage(c)?.let { "${it.packageName} ${it.versionName}" } ?: "?")
        runCatching {
            MediaDrm(WIDEVINE).use { drm ->
                o.put("widevineLevel", drm.getPropertyString("securityLevel"))
                o.put("widevineVersion", drm.getPropertyString("version"))
                o.put("hdcp", drm.connectedHdcpLevel.toString() + " (max " + drm.maxHdcpLevel + ")")
            }
        }.onFailure { o.put("widevineLevel", "unavailable: ${it.javaClass.simpleName}") }
        val display = c.display
        if (display != null) {
            val modes = JSONArray()
            display.supportedModes.forEach { modes.put("${it.physicalWidth}x${it.physicalHeight}@${"%.0f".format(it.refreshRate)}") }
            o.put("displayModes", modes)
        }
        val m = c.resources.displayMetrics
        o.put("density", "${m.densityDpi} dpi, ${m.widthPixels}x${m.heightPixels}")
        return o.toString()
    }
}
