package com.hfbauman.patches.waze

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.stringOption
import io.github.forsigh.waze.WazeConstants.COMPATIBILITY_WAZE
import io.github.forsigh.waze.replaceStub

private const val EXT = "Lcom/hfbauman/waze/extension/trafficeta/TrafficEtaColor;"
private const val TRAVEL_ESTIMATE_BUILDER = "Landroidx/car/app/navigation/model/TravelEstimate\$Builder;"
private const val ACTIVE_ROUTE_MGR = "Lcom/waze/navigate/ActiveNavigationRouteNativeManagerBase;"
private const val TRAFFIC_INFO_MGR = "Lcom/waze/navigate/TrafficInfoNativeManagerBase;"
private const val SESSION_ETA_MGR = "Lcom/waze/navigate/NavigationSessionEtaNativeManagerBase;"
private const val TURN_GUIDANCE_MGR = "Lcom/waze/navigate/NavigationTurnGuidanceNativeManagerBase;"

private val CLEAR_COLOR_CHOICES = linkedMapOf(
    "Green" to "Green",
    "Default" to "Default",
)

private val SENSITIVITY_CHOICES = linkedMapOf(
    "Normal" to "Normal",
    "Sensitive" to "Sensitive",
    "Relaxed" to "Relaxed",
)

/**
 * Colors Android Auto's remaining-time ETA text based on live traffic along the route:
 * Green (or stock Default) for clear traffic, Yellow for moderate, Red for heavy.
 *
 * All hooks attach to unobfuscated AndroidX Car App and Waze JNI entry points.
 */
@Suppress("unused")
val trafficEtaColorPatch = bytecodePatch(
    name = "Traffic-colored ETA on Android Auto",
    description = "Colors the Android Auto remaining time text (Green / Yellow / Red) based on traffic along the route, similar to Google Maps.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_WAZE)
    category("Android Auto")

    extendWith("extensions/waze/traffic-eta-color.mpe")

    val clearTrafficColor by stringOption(
        key = "clearTrafficColor",
        default = "Green",
        values = CLEAR_COLOR_CHOICES,
        title = "Clear traffic color",
        description = "Color for ETA when traffic is clear/light. Green matches Google Maps; Default keeps Waze's stock text color.",
    )

    val sensitivity by stringOption(
        key = "sensitivity",
        default = "Normal",
        values = SENSITIVITY_CHOICES,
        title = "Traffic sensitivity",
        description = "Controls how much traffic delay turns the ETA yellow or red (Normal: ~2m/5-10m, Sensitive: ~1m/3-6m, Relaxed: ~4m/8-15m).",
    )

    val debugLogging by booleanOption(
        key = "debugLogging",
        default = false,
        title = "Debug logging",
        description = "Logs route traffic state and ETA color decisions to logcat under tag WazeTrafficEta.",
    )

    execute {
        val clearColorChoice = clearTrafficColor ?: "Green"
        val greenWhenClear = when (clearColorChoice) {
            "Green" -> true
            "Default" -> false
            else -> throw PatchException("trafficEtaColorPatch: unknown clearTrafficColor '$clearColorChoice'")
        }

        val sensitivityChoice = sensitivity ?: "Normal"
        val sensitivityCode = when (sensitivityChoice) {
            "Relaxed" -> 0
            "Normal" -> 1
            "Sensitive" -> 2
            else -> throw PatchException("trafficEtaColorPatch: unknown sensitivity '$sensitivityChoice'")
        }

        val debugEnabled = debugLogging == true

        val extClass = mutableClassDefBy(EXT)
        extClass.replaceStub(
            "useGreenWhenClear",
            1,
            """
                const/4 v0, ${if (greenWhenClear) "0x1" else "0x0"}
                return v0
            """,
        )
        extClass.replaceStub(
            "sensitivityLevel",
            1,
            """
                const/4 v0, 0x$sensitivityCode
                return v0
            """,
        )
        extClass.replaceStub(
            "debugLoggingEnabled",
            1,
            """
                const/4 v0, ${if (debugEnabled) "0x1" else "0x0"}
                return v0
            """,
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
                "(clear=$clearColorChoice, sensitivity=$sensitivityChoice, debug=$debugEnabled)",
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
