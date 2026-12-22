package com.example.hardware

import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaDrm
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import com.example.model.CheckStatus
import com.example.model.DiagnosticItem
import com.example.model.PartCategory
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.util.UUID

data class TamperCheckResult(
    val items: List<DiagnosticItem>,
    val verifiedBootState: String,
    val verifiedBootStatus: CheckStatus,
    val widevineLevel: String,
    val widevineStatus: CheckStatus,
    val keystoreLevel: String,
    val keystoreStatus: CheckStatus,
    val rootIndicatorFound: Boolean,
)

object SystemTamperInspector {

    private val WIDEVINE_UUID = UUID.fromString("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed")
    private const val PROBE_KEY_ALIAS = "partguard_hw_integrity_probe"

    private val ROOT_BINARY_PATHS = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/system/sd/xbin/su",
        "/system/bin/failsafe/su",
        "/data/local/su",
        "/data/local/bin/su",
        "/data/local/xbin/su",
        "/su/bin/su",
        "/vendor/bin/su",
    )

    fun inspect(context: Context): TamperCheckResult {
        val items = mutableListOf<DiagnosticItem>()

        // 1. Verified Boot State
        val bootState = readSystemProperty("ro.boot.verifiedbootstate").lowercase()
        val flashLocked = readSystemProperty("ro.boot.flash.locked")
        val vbmetaState = readSystemProperty("ro.boot.vbmeta.device_state").lowercase()

        val (bootLabel, bootStatus, bootDetail) = when {
            bootState == "green" || flashLocked == "1" || vbmetaState == "locked" -> Triple(
                "Locked (Green)",
                CheckStatus.PASS,
                "Verified Boot confirms factory-signed OS chain."
            )
            bootState == "yellow" -> Triple(
                "Custom Key (Yellow)",
                CheckStatus.CAUTION,
                "Signed with a non-OEM key; firmware may have been modified."
            )
            bootState == "orange" || flashLocked == "0" || vbmetaState == "unlocked" -> Triple(
                "Unlocked (Orange)",
                CheckStatus.ALERT,
                "Bootloader is unlocked. Firmware or board may have been serviced or flashed."
            )
            bootState == "red" -> Triple(
                "Corrupted (Red)",
                CheckStatus.ALERT,
                "Verified Boot reported integrity failure."
            )
            else -> Triple(
                "Not Exposed",
                CheckStatus.INFO,
                "Device hides Verified Boot property from standard apps."
            )
        }

        items.add(
            DiagnosticItem(
                id = "verified_boot",
                category = PartCategory.SECURITY,
                label = "Verified Boot / Lock",
                value = bootLabel,
                status = bootStatus,
                detail = bootDetail,
                buyerTip = "An unlocked bootloader can drop Widevine DRM, break banking apps, and signals prior software flashing or board repair."
            )
        )

        // 2. Build Signing Tags & Type
        val tags = Build.TAGS.orEmpty()
        val buildType = Build.TYPE.orEmpty()
        val tagsClean = tags.contains("release-keys") && buildType == "user"
        items.add(
            DiagnosticItem(
                id = "build_tags",
                category = PartCategory.SECURITY,
                label = "OS Build Signature",
                value = "${tags.ifBlank { "unknown" }} / ${buildType.ifBlank { "unknown" }}",
                status = if (tagsClean) CheckStatus.PASS else CheckStatus.ALERT,
                detail = if (tagsClean) {
                    "Production release-keys user build."
                } else {
                    "Non-production build tags detected (test-keys or debug build)."
                },
                buyerTip = "Genuine retail phones ship with 'release-keys' and 'user' builds. Custom ROMs or engineering boards often show 'test-keys'."
            )
        )

        // 3. Root & Tamper Binary Scan
        val foundSuPaths = ROOT_BINARY_PATHS.filter { path ->
            runCatching { File(path).exists() }.getOrDefault(false)
        }
        val magiskHint = runCatching {
            File("/sbin/.magisk").exists() || File("/data/adb/magisk").exists()
        }.getOrDefault(false)
        val rootFound = foundSuPaths.isNotEmpty() || magiskHint
        items.add(
            DiagnosticItem(
                id = "root_scan",
                category = PartCategory.SECURITY,
                label = "Root / Superuser Check",
                value = if (rootFound) "Detected" else "Clean",
                status = if (rootFound) CheckStatus.ALERT else CheckStatus.PASS,
                detail = when {
                    foundSuPaths.isNotEmpty() -> "Found binary at ${foundSuPaths.first()}"
                    magiskHint -> "Magisk framework artifacts detected."
                    else -> "No standard su binaries or Magisk paths found."
                },
                buyerTip = "Rooted used phones may hide tweaked calibration data, custom kernels, or fail banking/payment integrity checks."
            )
        )

        // 4. Widevine DRM Security Level
        val (widevineLevel, widevineStatus, widevineVendor, widevineDetail) = inspectWidevine()
        items.add(
            DiagnosticItem(
                id = "widevine_drm",
                category = PartCategory.SECURITY,
                label = "Widevine DRM Level",
                value = widevineLevel,
                status = widevineStatus,
                detail = "$widevineDetail ($widevineVendor)",
                buyerTip = "Many flagships drop from L1 to L3 after motherboard swaps, unlocked bootloaders, or fake clone firmware. L1 allows HD streaming."
            )
        )

        // 5. Hardware-Backed Keystore / TEE / StrongBox
        val (keystoreLevel, keystoreStatus, keystoreDetail) = inspectHardwareKeystore(context)
        items.add(
            DiagnosticItem(
                id = "hw_keystore",
                category = PartCategory.SECURITY,
                label = "Hardware Keystore",
                value = keystoreLevel,
                status = keystoreStatus,
                detail = keystoreDetail,
                buyerTip = "TEE or StrongBox confirms keys are isolated inside the secure chip on the original logic board."
            )
        )

        // 6. Warranty / Knox bit (Samsung & others if readable)
        val warrantyBit = readSystemProperty("ro.boot.warranty_bit")
        if (warrantyBit.isNotBlank()) {
            val intact = warrantyBit == "0"
            items.add(
                DiagnosticItem(
                    id = "warranty_bit",
                    category = PartCategory.SECURITY,
                    label = "OEM Warranty Fuse",
                    value = if (intact) "Intact (0x0)" else "Tripped (0x$warrantyBit)",
                    status = if (intact) CheckStatus.PASS else CheckStatus.ALERT,
                    detail = if (intact) "Hardware e-fuse reports unmodified bootloader." else "Hardware fuse permanently tripped; device was modified.",
                    buyerTip = "On Samsung devices, a tripped Knox fuse (0x1) cannot be reset and indicates unauthorized flashing or service."
                )
            )
        }

        // 7. Verified Device Match Hint (Emulator / Debuggable)
        val isDebuggable = readSystemProperty("ro.debuggable") == "1"
        if (isDebuggable) {
            items.add(
                DiagnosticItem(
                    id = "debuggable_flag",
                    category = PartCategory.SECURITY,
                    label = "System Debug Flag",
                    value = "Enabled",
                    status = CheckStatus.CAUTION,
                    detail = "ro.debuggable is set to 1; unusual on retail devices.",
                    buyerTip = "Confirm this is not an engineering sample, demo unit, or custom firmware build."
                )
            )
        }

        return TamperCheckResult(
            items = items,
            verifiedBootState = bootLabel,
            verifiedBootStatus = bootStatus,
            widevineLevel = widevineLevel,
            widevineStatus = widevineStatus,
            keystoreLevel = keystoreLevel,
            keystoreStatus = keystoreStatus,
            rootIndicatorFound = rootFound,
        )
    }

    private data class WidevineResult(
        val level: String,
        val status: CheckStatus,
        val vendor: String,
        val detail: String,
    )

    private fun isEmulatorWithoutWidevineHal(): Boolean {
        val hw = Build.HARDWARE.orEmpty().lowercase()
        val product = Build.PRODUCT.orEmpty().lowercase()
        val device = Build.DEVICE.orEmpty().lowercase()
        val model = Build.MODEL.orEmpty().lowercase()
        return hw == "ranchu" ||
            hw == "goldfish" ||
            product.startsWith("sdk_gphone") ||
            product == "sdk" ||
            product == "emulator" ||
            device.startsWith("emu64") ||
            device.startsWith("emu32") ||
            model.contains("android sdk built for")
    }

    private fun inspectWidevine(): WidevineResult {
        if (isEmulatorWithoutWidevineHal()) {
            return WidevineResult(
                level = "Unavailable",
                status = CheckStatus.INFO,
                vendor = "Emulator",
                detail = "Virtual device image has no Widevine HAL; real phones report L1/L3."
            )
        }

        var drm: MediaDrm? = null
        return try {
            drm = MediaDrm(WIDEVINE_UUID)
            val secLevel = drm.getPropertyString("securityLevel").ifBlank { "Unknown" }
            val vendor = drm.getPropertyString(MediaDrm.PROPERTY_VENDOR).ifBlank { "Google" }
            val version = drm.getPropertyString(MediaDrm.PROPERTY_VERSION).ifBlank { "—" }
            when (secLevel.uppercase()) {
                "L1" -> WidevineResult(
                    level = "L1",
                    status = CheckStatus.PASS,
                    vendor = vendor,
                    detail = "Hardware-protected HD DRM active • v$version"
                )
                "L2" -> WidevineResult(
                    level = "L2",
                    status = CheckStatus.CAUTION,
                    vendor = vendor,
                    detail = "Partial hardware DRM • v$version"
                )
                "L3" -> WidevineResult(
                    level = "L3",
                    status = CheckStatus.ALERT,
                    vendor = vendor,
                    detail = "Software-only DRM; HD restricted • v$version"
                )
                else -> WidevineResult(
                    level = secLevel,
                    status = CheckStatus.INFO,
                    vendor = vendor,
                    detail = "Widevine reported level '$secLevel' • v$version"
                )
            }
        } catch (_: Exception) {
            WidevineResult(
                level = "Unavailable",
                status = CheckStatus.INFO,
                vendor = "None",
                detail = "Widevine CDM unavailable on this device or build."
            )
        } finally {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    drm?.close()
                } else {
                    @Suppress("DEPRECATION")
                    drm?.release()
                }
            }
        }
    }

    private fun inspectHardwareKeystore(context: Context): Triple<String, CheckStatus, String> {
        return try {
            val hasStrongBox = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                context.packageManager.hasSystemFeature("android.hardware.strongbox_keystore")

            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (keyStore.containsAlias(PROBE_KEY_ALIAS)) {
                keyStore.deleteEntry(PROBE_KEY_ALIAS)
            }

            val kpg = KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_EC,
                "AndroidKeyStore"
            )
            val spec = KeyGenParameterSpec.Builder(
                PROBE_KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            ).build()
            kpg.initialize(spec)
            val keyPair = kpg.generateKeyPair()

            val factory = KeyFactory.getInstance(keyPair.private.algorithm, "AndroidKeyStore")
            val keyInfo = factory.getKeySpec(keyPair.private, KeyInfo::class.java)

            // Clean up probe key right away
            keyStore.deleteEntry(PROBE_KEY_ALIAS)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                when (keyInfo.securityLevel) {
                    KeyProperties.SECURITY_LEVEL_STRONGBOX -> Triple(
                        "StrongBox",
                        CheckStatus.PASS,
                        "Dedicated hardware secure element confirmed."
                    )
                    KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> Triple(
                        if (hasStrongBox) "TEE (+SB ready)" else "TEE",
                        CheckStatus.PASS,
                        "Trusted Execution Environment hardware backing intact."
                    )
                    KeyProperties.SECURITY_LEVEL_SOFTWARE -> Triple(
                        "Software Only",
                        CheckStatus.ALERT,
                        "Keys are not hardware-protected; possible tampered firmware or clone."
                    )
                    else -> Triple(
                        "Hardware Ready",
                        CheckStatus.INFO,
                        "Keystore responded with code ${keyInfo.securityLevel}."
                    )
                }
            } else {
                @Suppress("DEPRECATION")
                val inSecureHw = keyInfo.isInsideSecureHardware
                if (inSecureHw) {
                    Triple(
                        if (hasStrongBox) "TEE (+SB)" else "TEE",
                        CheckStatus.PASS,
                        "Key stored inside secure hardware."
                    )
                } else {
                    Triple(
                        "Software Only",
                        CheckStatus.ALERT,
                        "No hardware-backed keystore detected."
                    )
                }
            }
        } catch (_: Exception) {
            Triple(
                "Unavailable",
                CheckStatus.INFO,
                "Could not verify Keystore security level."
            )
        }
    }

    @SuppressLint("PrivateApi")
    private fun readSystemProperty(key: String): String {
        return try {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java, String::class.java)
            (method.invoke(null, key, "") as? String).orEmpty()
        } catch (_: Exception) {
            ""
        }
    }
}
