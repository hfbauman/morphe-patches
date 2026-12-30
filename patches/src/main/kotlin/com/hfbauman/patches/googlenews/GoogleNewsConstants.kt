package com.hfbauman.patches.googlenews

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

object GoogleNewsConstants {
    const val ORIGINAL_PACKAGE_NAME = "com.google.android.apps.magazines"
    const val DEFAULT_PATCHED_PACKAGE_NAME = "app.morphe.android.apps.magazines"

    // Verified from Google News 5.172.0.1046319940 v3.1 APK Signing Block
    // and MorpheApp/MicroG-RE PackageUtils.KNOWN_GOOGLE_PACKAGES.
    const val SPOOFED_PACKAGE_SIGNATURE = "bd32424203e0fb25f36b57e5aa356f9bdd1da998"

    const val GMS_CORE_VENDOR_GROUP_ID = "app.morphe"
    const val GMS_CORE_PACKAGE_NAME = "$GMS_CORE_VENDOR_GROUP_ID.android.gms"
    const val OLD_MICROG_PACKAGE_NAME = "app.revanced.android.gms"

    const val EXTENSION_CLASS_DESCRIPTOR =
        "Lcom/hfbauman/morphe/extension/googlenews/MicroGSupport;"

    val COMPATIBILITY_GOOGLE_NEWS = Compatibility(
        name = "Google News",
        packageName = ORIGINAL_PACKAGE_NAME,
        apkFileType = ApkFileType.APK,
        appIconColor = 0x4285F4,
        targets = listOf(
            AppTarget(
                version = "5.172.0.1046319940",
                minSdk = 24,
            ),
        ),
    )
}
