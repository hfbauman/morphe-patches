package com.hfbauman.patches.waze

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import io.github.forsigh.waze.ApplicationOnCreateFingerprint
import io.github.forsigh.waze.WazeConstants.COMPATIBILITY_WAZE
import io.github.forsigh.waze.forsighSettingsPatch
import io.github.forsigh.waze.markPresent
import io.github.forsigh.waze.screenTheme
import org.w3c.dom.Element

private const val EXT = "Lcom/hfbauman/waze/extension/trafficeta/TrafficEtaColor;"
private const val SETTINGS_ACTIVITY = "com.hfbauman.waze.extension.trafficeta.TrafficEtaSettingsActivity"
private const val FEATURE_META = "com.hfbauman.feature.traffic_eta_color"
private const val TRAVEL_ESTIMATE_BUILDER = "Landroidx/car/app/navigation/model/TravelEstimate\$Builder;"
private const val ACTIVE_ROUTE_MGR = "Lcom/waze/navigate/ActiveNavigationRouteNativeManagerBase;"
private const val TRAFFIC_INFO_MGR = "Lcom/waze/navigate/TrafficInfoNativeManagerBase;"
private const val SESSION_ETA_MGR = "Lcom/waze/navigate/NavigationSessionEtaNativeManagerBase;"
private const val TURN_GUIDANCE_MGR = "Lcom/waze/navigate/NavigationTurnGuidanceNativeManagerBase;"

/** Declares the in-app settings activity and feature meta-data flag for the Forsigh Settings row. */
private val trafficEtaManifestPatch = resourcePatch(
    name = null,
    description = "Declares the Android Auto traffic ETA settings activity.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)

    execute {
        val theme = screenTheme()
        document("AndroidManifest.xml").use { document ->
            val application = document.getElementsByTagName("application").item(0) as Element
            application.appendChild(document.createElement("activity").apply {
                setAttribute("android:name", SETTINGS_ACTIVITY)
                setAttribute("android:exported", "false")
                setAttribute("android:label", "Android Auto traffic ETA")
                setAttribute("android:theme", theme)
            })
            application.appendChild(document.createElement("meta-data").apply {
                setAttribute("android:name", FEATURE_META)
                setAttribute("android:value", "true")
            })
        }
        println("trafficEtaColorPatch: settings activity and feature flag declared")
    }
}

/**
 * Colors Android Auto's remaining-time ETA text based on live traffic along the route:
 * Green (or stock Default) for clear traffic, Yellow for moderate, Red for heavy.
 *
 * Options are configured live in Waze under Settings > Forsigh Patches > Android Auto traffic ETA.
 * All hooks attach to unobfuscated AndroidX Car App and Waze JNI entry points.
 */
@Suppress("unused")
val trafficEtaColorPatch = bytecodePatch(
    name = "Traffic-colored ETA on Android Auto",
    description = "Colors the Android Auto remaining time text (Green / Yellow / Red) based on traffic along the route, similar to Google Maps. Configure in Settings > Forsigh Patches.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    category("Android Auto")

    extendWith("extensions/waze/traffic-eta-color.mpe")

    dependsOn(forsighSettingsPatch, trafficEtaManifestPatch)

    execute {
        markPresent("traffic-eta-color")

        ApplicationOnCreateFingerprint.method.addInstructions(
            0,
            "invoke-static {p0}, $EXT->init(Landroid/content/Context;)V",
        )

        hookMethod(
            TRAVEL_ESTIMATE_BUILDER,
            "build",
            emptyList(),
            "Landroidx/car/app/navigation/model/TravelEstimate;",
            "invoke-static {p0}, $EXT->applyColor($TRAVEL_ESTIMATE_BUILDER)V",
        )

        hookMethod(
            ACTIVE_ROUTE_MGR,
            "onNavigationRouteChangedJNI",
            listOf("[B"),
            "V",
            "invoke-static {p1}, $EXT->onNavigationRouteChanged([B)V",
        )
        hookMethod(
            ACTIVE_ROUTE_MGR,
            "onRoutingDestinationClearJNI",
            emptyList(),
            "V",
            "invoke-static {}, $EXT->onRouteCleared()V",
        )
        hookMethod(
            ACTIVE_ROUTE_MGR,
            "onRoutingIdClearedJNI",
            emptyList(),
            "V",
            "invoke-static {}, $EXT->onRouteCleared()V",
        )

        hookMethod(
            TRAFFIC_INFO_MGR,
            "onTrafficInfoUpdateJNI",
            listOf("[B"),
            "V",
            "invoke-static {p1}, $EXT->onTrafficZoneUpdate([B)V",
        )
        hookMethod(
            TRAFFIC_INFO_MGR,
            "onTrafficInfoClearJNI",
            emptyList(),
            "V",
            "invoke-static {}, $EXT->onTrafficZoneClear()V",
        )

        hookMethod(
            SESSION_ETA_MGR,
            "onEtaDistanceChangedJNI",
            listOf("[B"),
            "V",
            "invoke-static {p1}, $EXT->onDistanceUpdate([B)V",
        )
        hookMethod(
            SESSION_ETA_MGR,
            "onNavigationStateChangedJNI",
            listOf("Z", "I"),
            "V",
            "invoke-static {p1}, $EXT->onNavigationStateChanged(Z)V",
        )

        hookMethod(
            TURN_GUIDANCE_MGR,
            "onCurrentEtaSecondsChangedJNI",
            listOf("I"),
            "V",
            "invoke-static {p1}, $EXT->onRemainingEtaSeconds(I)V",
        )

        println(
            "trafficEtaColorPatch: hooked Android Auto ETA color " +
                "(configurable in Settings > Forsigh Patches > Android Auto traffic ETA)",
        )
    }
}

private fun BytecodePatchContext.hookMethod(
    classDesc: String,
    name: String,
    params: List<String>,
    returnType: String,
    instruction: String,
) {
    val method = mutableClassDefBy(classDesc).methods.singleOrNull { m ->
        m.name == name &&
            m.parameterTypes.map { it.toString() } == params &&
            m.returnType == returnType &&
            m.implementation != null
    } ?: throw PatchException(
        "trafficEtaColorPatch: $classDesc->$name(${params.joinToString("")})$returnType not found",
    )
    method.addInstructions(0, instruction)
}
