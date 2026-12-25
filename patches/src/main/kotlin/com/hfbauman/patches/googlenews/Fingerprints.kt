/*
 * Original code credited to Hoo-dles (https://codeberg.org/hoodles/morphe-patches)
 * and MorpheApp (https://github.com/MorpheApp/morphe-patches), GPLv3.
 *
 * Fingerprints updated for Google News 5.172.0.1046319940.
 */

package com.hfbauman.patches.googlenews

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation
import app.morphe.patcher.methodCall
import app.morphe.patcher.newInstance
import app.morphe.patcher.opcode
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

// --- Custom Tabs ---

internal object IsExperimentEnabledFingerprint : Fingerprint(
    returnType = "Z",
    parameters = listOf(),
    strings = listOf("ArticleCustomTabs__use_supported_custom_tabs"),
)

internal object UseOpenInBrowserFallbackFingerprint : Fingerprint(
    returnType = "Z",
    parameters = listOf(),
    strings = listOf("ArticleCustomTabs__use_open_in_browser_fallback"),
)

internal object IsSupportedBrowserFingerprint : Fingerprint(
    parameters = listOf(),
    returnType = "Ljava/lang/String;",
    filters = listOf(
        newInstance("Ljava/util/HashSet;"),
        methodCall(
            name = "contains",
            parameters = listOf("Ljava/lang/Object;"),
            returnType = "Z",
        ),
        opcode(Opcode.MOVE_RESULT, InstructionLocation.MatchAfterImmediately()),
    ),
)

internal object CustomTabsBindServiceFingerprint : Fingerprint(
    filters = listOf(
        string("android.support.customtabs.action.CustomTabsService"),
        string("Service Intents must be explicit"),
    ),
)

// --- MicroG / Play Services ---

internal object GooglePlayServicesUtilClassFingerprint : Fingerprint(
    strings = listOf("Google Play services is missing."),
)

internal object IsGooglePlayServicesAvailableObfuscatedFingerprint : Fingerprint(
    classFingerprint = GooglePlayServicesUtilClassFingerprint,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "I",
    parameters = listOf("Landroid/content/Context;", "I"),
)

internal object GooglePlayUtilityFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "I",
    parameters = listOf("L", "I"),
    strings = listOf(
        "This should never happen.",
        "MetadataValueReader",
        "com.google.android.gms",
    ),
)

internal object IsGooglePlayServicesAvailableFingerprint : Fingerprint(
    name = "isGooglePlayServicesAvailable",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "I",
    parameters = listOf("Landroid/content/Context;", "I"),
)

internal object IsGooglePlayServicesAvailableProguardFingerprint : Fingerprint(
    returnType = "I",
    parameters = listOf("Landroid/content/Context;", "I"),
    strings = listOf(
        " requires Google Play services, but they are missing.",
    ),
)

internal object IsGooglePlayServicesAvailableLightFingerprint : Fingerprint(
    definingClass = "Lcom/google/android/gms/common/GoogleApiAvailabilityLight;",
    accessFlags = listOf(AccessFlags.PUBLIC),
    returnType = "I",
    parameters = listOf("Landroid/content/Context;", "I"),
)

internal object ServiceCheckFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "V",
    parameters = listOf("L", "I"),
    strings = listOf("Google Play Services not available"),
)

internal object StartActivityOnCreateFingerprint : Fingerprint(
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
    strings = listOf("StartActivity onCreate"),
)

internal object SetIsSystemProviderRequiredFingerprint : Fingerprint(
    filters = listOf(
        methodCall(
            name = "setIsSystemProviderRequired",
            definingClass = "Landroid/credentials/CredentialOption\$Builder;",
            opcode = Opcode.INVOKE_VIRTUAL,
        ),
    ),
)
