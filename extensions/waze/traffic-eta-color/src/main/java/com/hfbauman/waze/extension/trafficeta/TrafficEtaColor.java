package com.hfbauman.waze.extension.trafficeta;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.car.app.model.CarColor;
import androidx.car.app.navigation.model.TravelEstimate;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Runtime hooks for coloring Waze's Android Auto ETA (TravelEstimate remaining time)
 * based on live route and traffic-zone congestion.
 *
 * All hook entry points catch Throwable so an unexpected Waze change never crashes the app.
 */
public final class TrafficEtaColor {
    private static final String TAG = "WazeTrafficEta";
    private static final Object LOCK = new Object();

    public static final String PREFS_NAME = "waze_traffic_eta_prefs";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_CLEAR_GREEN = "clear_green";
    public static final String KEY_SENSITIVITY = "sensitivity";
    public static final String KEY_DEBUG_LOGGING = "debug_logging";

    private static volatile SharedPreferences cachedPrefs;

    private static boolean navigating;
    private static long routeTotalTimeSec;
    private static long routeTotalLengthMeters;
    private static List<TrafficEtaClassifier.RouteTrafficEvent> routeEvents = Collections.emptyList();

    private static boolean zoneActive;
    private static int zoneTotalTimeSec;
    private static int zonePercentInTraffic;
    private static int zoneMaxSeverity = TrafficEtaClassifier.SEVERITY_LIGHT;

    private static int liveRemainingMeters = -1;
    private static long liveRemainingEtaSec = -1L;

    private static int lastLevel = TrafficEtaClassifier.LEVEL_CLEAR;
    private static CarColor lastLoggedColor;

    // Cached reflection handles
    private static volatile boolean builderFieldsInit;
    private static volatile Field remainingTimeSecondsField;
    private static volatile Field remainingTimeColorField;

    private static volatile boolean routeReflectInit;
    private static volatile Method routeParseFrom;
    private static volatile Method routeGetTotalTimeSeconds;
    private static volatile Method routeGetTotalLengthMeters;
    private static volatile Method routeGetEventsList;

    private static volatile boolean eventReflectInit;
    private static volatile Method eventGetAlertTypeValue;
    private static volatile Method eventGetAlertSubType;
    private static volatile Method eventHasRoadInfoSeverity;
    private static volatile Method eventGetRoadInfoSeverity;
    private static volatile Method eventHasDuration;
    private static volatile Method eventGetDuration;
    private static volatile Method eventHasRatioStart;
    private static volatile Method eventGetRatioStart;
    private static volatile Method eventHasRatioEnd;
    private static volatile Method eventGetRatioEnd;
    private static volatile Method eventHasIsMajorEvent;
    private static volatile Method eventGetIsMajorEvent;

    private static volatile boolean zoneReflectInit;
    private static volatile Method zoneParseFrom;
    private static volatile Method zoneGetTotalTimeSec;
    private static volatile Method zoneGetPercentInTraffic;
    private static volatile Method zoneGetJamsList;
    private static volatile Method jamSectionGetLevelValue;

    private static volatile boolean distanceReflectInit;
    private static volatile Method distanceParseFrom;
    private static volatile Method distanceGetRawMeters;

    private TrafficEtaColor() {
    }

    /** Hooked at the start of WazeMobileApplication.onCreate(). */
    public static void init(Context context) {
        try {
            if (context != null) {
                Context app = context.getApplicationContext();
                if (app == null) {
                    app = context;
                }
                cachedPrefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Returns the backing SharedPreferences for the settings screen. */
    public static SharedPreferences prefs(Context context) {
        Context app = context.getApplicationContext();
        if (app == null) {
            app = context;
        }
        SharedPreferences p = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        cachedPrefs = p;
        return p;
    }

    private static SharedPreferences store() {
        SharedPreferences current = cachedPrefs;
        if (current != null) {
            return current;
        }
        try {
            Class<?> globals = Class.forName("android.app.AppGlobals");
            Method get = globals.getMethod("getInitialApplication");
            Object app = get.invoke(null);
            if (app instanceof Context) {
                SharedPreferences p = ((Context) app).getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                cachedPrefs = p;
                return p;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Called by TrafficEtaSettingsActivity after updating any preference. */
    public static void onSettingsChanged() {
        synchronized (LOCK) {
            lastLevel = TrafficEtaClassifier.LEVEL_CLEAR;
            lastLoggedColor = null;
        }
    }

    /** Live toggle: whether Android Auto ETA coloring is enabled. */
    public static boolean isEnabled() {
        try {
            SharedPreferences p = store();
            return p == null || p.getBoolean(KEY_ENABLED, true);
        } catch (Throwable ignored) {
            return true;
        }
    }

    /** Live setting: whether clear/light traffic uses CarColor.GREEN (true) or stock DEFAULT (false). */
    public static boolean useGreenWhenClear() {
        try {
            SharedPreferences p = store();
            return p == null || p.getBoolean(KEY_CLEAR_GREEN, true);
        } catch (Throwable ignored) {
            return true;
        }
    }

    /** Live setting: threshold sensitivity preset (0=Relaxed, 1=Normal, 2=Sensitive). */
    public static int sensitivityLevel() {
        try {
            SharedPreferences p = store();
            int val = p == null ? TrafficEtaClassifier.SENSITIVITY_NORMAL
                    : p.getInt(KEY_SENSITIVITY, TrafficEtaClassifier.SENSITIVITY_NORMAL);
            if (val < TrafficEtaClassifier.SENSITIVITY_RELAXED) {
                return TrafficEtaClassifier.SENSITIVITY_RELAXED;
            }
            if (val > TrafficEtaClassifier.SENSITIVITY_SENSITIVE) {
                return TrafficEtaClassifier.SENSITIVITY_SENSITIVE;
            }
            return val;
        } catch (Throwable ignored) {
            return TrafficEtaClassifier.SENSITIVITY_NORMAL;
        }
    }

    /** Live setting: whether debug logging to logcat (tag WazeTrafficEta) is enabled. */
    public static boolean debugLoggingEnabled() {
        try {
            SharedPreferences p = store();
            return p != null && p.getBoolean(KEY_DEBUG_LOGGING, false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Hooked at entry of ActiveNavigationRouteNativeManagerBase.onNavigationRouteChangedJNI(byte[]). */
    public static void onNavigationRouteChanged(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return;
        }
        try {
            if (!initRouteReflection()) {
                return;
            }
            Object route = routeParseFrom.invoke(null, (Object) bytes);
            if (route == null) {
                return;
            }
            long totalTimeSec = asLong(routeGetTotalTimeSeconds.invoke(route), 0L);
            long totalLengthM = asLong(routeGetTotalLengthMeters.invoke(route), 0L);
            Object eventsObj = routeGetEventsList.invoke(route);
            List<TrafficEtaClassifier.RouteTrafficEvent> parsed = parseRouteEvents(eventsObj);

            synchronized (LOCK) {
                routeTotalTimeSec = totalTimeSec;
                routeTotalLengthMeters = totalLengthM;
                routeEvents = parsed;
                liveRemainingMeters = -1;
                lastLevel = TrafficEtaClassifier.LEVEL_CLEAR;
            }

            if (debugLoggingEnabled()) {
                int totalDur = 0;
                int maxSev = 0;
                for (TrafficEtaClassifier.RouteTrafficEvent ev : parsed) {
                    totalDur += ev.durationSec;
                    if (ev.severity > maxSev) {
                        maxSev = ev.severity;
                    }
                }
                Log.d(TAG, "route update: total=" + totalTimeSec + "s dist=" + totalLengthM
                        + "m trafficEvents=" + parsed.size() + " sumJam=" + totalDur + "s maxSev=" + maxSev);
            }
        } catch (Throwable t) {
            logError("onNavigationRouteChanged failed", t);
        }
    }

    /** Hooked at entry of ActiveNavigationRouteNativeManagerBase.onRoutingDestinationClearJNI() and onRoutingIdClearedJNI(). */
    public static void onRouteCleared() {
        try {
            synchronized (LOCK) {
                clearAllStateLocked();
            }
            if (debugLoggingEnabled()) {
                Log.d(TAG, "route cleared");
            }
        } catch (Throwable t) {
            logError("onRouteCleared failed", t);
        }
    }

    /** Hooked at entry of TrafficInfoNativeManagerBase.onTrafficInfoUpdateJNI(byte[]). */
    public static void onTrafficZoneUpdate(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return;
        }
        try {
            if (!initZoneReflection()) {
                return;
            }
            Object update = zoneParseFrom.invoke(null, (Object) bytes);
            if (update == null) {
                return;
            }
            int totalSec = asInt(zoneGetTotalTimeSec.invoke(update), 0);
            int pct = asInt(zoneGetPercentInTraffic.invoke(update), 0);
            int maxSev = TrafficEtaClassifier.SEVERITY_LIGHT;
            Object jamsObj = zoneGetJamsList.invoke(update);
            if (jamsObj instanceof List) {
                List<?> jams = (List<?>) jamsObj;
                for (Object jam : jams) {
                    if (jam == null) {
                        continue;
                    }
                    if (jamSectionGetLevelValue == null) {
                        jamSectionGetLevelValue = jam.getClass().getMethod("getLevelValue");
                    }
                    int levelVal = asInt(jamSectionGetLevelValue.invoke(jam), 0);
                    int sev = TrafficEtaClassifier.normalizeZoneSeverity(levelVal);
                    if (sev > maxSev) {
                        maxSev = sev;
                    }
                }
            }

            synchronized (LOCK) {
                zoneActive = true;
                zoneTotalTimeSec = totalSec;
                zonePercentInTraffic = pct;
                zoneMaxSeverity = maxSev;
            }

            if (debugLoggingEnabled()) {
                Log.d(TAG, "zone update: total=" + totalSec + "s pct=" + pct + "% maxSev=" + maxSev);
            }
        } catch (Throwable t) {
            logError("onTrafficZoneUpdate failed", t);
        }
    }

    /** Hooked at entry of TrafficInfoNativeManagerBase.onTrafficInfoClearJNI(). */
    public static void onTrafficZoneClear() {
        try {
            synchronized (LOCK) {
                zoneActive = false;
                zoneTotalTimeSec = 0;
                zonePercentInTraffic = 0;
                zoneMaxSeverity = TrafficEtaClassifier.SEVERITY_LIGHT;
                if (routeEvents.isEmpty()) {
                    lastLevel = TrafficEtaClassifier.LEVEL_CLEAR;
                }
            }
            if (debugLoggingEnabled()) {
                Log.d(TAG, "zone cleared");
            }
        } catch (Throwable t) {
            logError("onTrafficZoneClear failed", t);
        }
    }

    /** Hooked at entry of NavigationSessionEtaNativeManagerBase.onEtaDistanceChangedJNI(byte[]). */
    public static void onDistanceUpdate(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return;
        }
        try {
            if (!initDistanceReflection()) {
                return;
            }
            Object update = distanceParseFrom.invoke(null, (Object) bytes);
            if (update == null) {
                return;
            }
            int rawMeters = asInt(distanceGetRawMeters.invoke(update), -1);
            synchronized (LOCK) {
                liveRemainingMeters = rawMeters;
            }
        } catch (Throwable t) {
            logError("onDistanceUpdate failed", t);
        }
    }

    /** Hooked at entry of NavigationTurnGuidanceNativeManagerBase.onCurrentEtaSecondsChangedJNI(int). */
    public static void onRemainingEtaSeconds(int seconds) {
        try {
            if (seconds < 0) {
                return;
            }
            synchronized (LOCK) {
                liveRemainingEtaSec = seconds;
            }
        } catch (Throwable t) {
            logError("onRemainingEtaSeconds failed", t);
        }
    }

    /** Hooked at entry of NavigationSessionEtaNativeManagerBase.onNavigationStateChangedJNI(boolean, int). */
    public static void onNavigationStateChanged(boolean isNavigating) {
        try {
            synchronized (LOCK) {
                navigating = isNavigating;
                if (!isNavigating) {
                    clearAllStateLocked();
                }
            }
            if (debugLoggingEnabled()) {
                Log.d(TAG, "navigating=" + isNavigating);
            }
        } catch (Throwable t) {
            logError("onNavigationStateChanged failed", t);
        }
    }

    /** Hooked at entry of TravelEstimate.Builder.build(). */
    public static void applyColor(TravelEstimate.Builder builder) {
        if (builder == null) {
            return;
        }
        if (!isEnabled()) {
            return;
        }
        try {
            if (!initBuilderFields()) {
                return;
            }
            long builderRemainingSec = remainingTimeSecondsField.getLong(builder);
            if (builderRemainingSec < 0L) {
                return;
            }
            Object existingColor = remainingTimeColorField.get(builder);
            if (existingColor != null && !CarColor.DEFAULT.equals(existingColor)) {
                return;
            }

            TrafficEtaClassifier.ClassificationResult result;
            long etaSec;
            boolean shouldLog = debugLoggingEnabled();
            boolean logTransition = false;
            CarColor target;
            synchronized (LOCK) {
                etaSec = liveRemainingEtaSec > 0L
                        ? liveRemainingEtaSec
                        : (builderRemainingSec > 0L ? builderRemainingSec : routeTotalTimeSec);
                double progress = TrafficEtaClassifier.computeProgress(routeTotalLengthMeters, liveRemainingMeters);
                result = TrafficEtaClassifier.classify(
                        routeEvents,
                        progress,
                        zoneActive,
                        zoneTotalTimeSec,
                        zonePercentInTraffic,
                        zoneMaxSeverity,
                        etaSec,
                        sensitivityLevel(),
                        lastLevel
                );
                lastLevel = result.level;
                target = colorForLevel(result.level);
                if (shouldLog && !target.equals(lastLoggedColor)) {
                    lastLoggedColor = target;
                    logTransition = true;
                }
            }

            if (!CarColor.DEFAULT.equals(target)) {
                builder.setRemainingTimeColor(target);
            }

            if (logTransition) {
                int ratioPct = (int) Math.round(result.jamRatio * 100.0);
                int progPct = (int) Math.round(result.progress * 100.0);
                Log.d(TAG, "color=" + colorName(target)
                        + " level=" + result.level
                        + " effJam=" + result.effectiveJamSec + "s"
                        + " (route=" + result.routeJamSec + "s, zone=" + result.zoneJamSec + "s)"
                        + " maxSev=" + result.maxSeverity
                        + " eta=" + etaSec + "s"
                        + " ratio=" + ratioPct + "%"
                        + " prog=" + progPct + "%"
                        + " nav=" + navigating);
            }
        } catch (Throwable t) {
            logError("applyColor failed", t);
        }
    }

    private static void clearAllStateLocked() {
        routeTotalTimeSec = 0L;
        routeTotalLengthMeters = 0L;
        routeEvents = Collections.emptyList();
        zoneActive = false;
        zoneTotalTimeSec = 0;
        zonePercentInTraffic = 0;
        zoneMaxSeverity = TrafficEtaClassifier.SEVERITY_LIGHT;
        liveRemainingMeters = -1;
        liveRemainingEtaSec = -1L;
        lastLevel = TrafficEtaClassifier.LEVEL_CLEAR;
        lastLoggedColor = null;
    }

    private static CarColor colorForLevel(int level) {
        if (level == TrafficEtaClassifier.LEVEL_HEAVY) {
            return CarColor.RED;
        }
        if (level == TrafficEtaClassifier.LEVEL_MODERATE) {
            return CarColor.YELLOW;
        }
        return useGreenWhenClear() ? CarColor.GREEN : CarColor.DEFAULT;
    }

    private static String colorName(CarColor color) {
        if (CarColor.RED.equals(color)) {
            return "RED";
        }
        if (CarColor.YELLOW.equals(color)) {
            return "YELLOW";
        }
        if (CarColor.GREEN.equals(color)) {
            return "GREEN";
        }
        return "DEFAULT";
    }

    private static List<TrafficEtaClassifier.RouteTrafficEvent> parseRouteEvents(Object eventsObj) {
        if (!(eventsObj instanceof List)) {
            return Collections.emptyList();
        }
        List<?> rawEvents = (List<?>) eventsObj;
        if (rawEvents.isEmpty()) {
            return Collections.emptyList();
        }
        List<TrafficEtaClassifier.RouteTrafficEvent> out = new ArrayList<>();
        for (Object ev : rawEvents) {
            if (ev == null) {
                continue;
            }
            if (!initEventReflection(ev.getClass())) {
                return Collections.emptyList();
            }
            int alertTypeVal;
            try {
                alertTypeVal = asInt(eventGetAlertTypeValue.invoke(ev), -1);
            } catch (Throwable t) {
                continue;
            }
            if (!TrafficEtaClassifier.isTrafficAlertType(alertTypeVal)) {
                continue;
            }
            try {
                String subTypeName = null;
                if (eventGetAlertSubType != null) {
                    Object sub = eventGetAlertSubType.invoke(ev);
                    subTypeName = sub == null ? null : String.valueOf(sub);
                }
                int roadInfoSev = 0;
                if (eventHasRoadInfoSeverity != null && eventGetRoadInfoSeverity != null
                        && Boolean.TRUE.equals(eventHasRoadInfoSeverity.invoke(ev))) {
                    roadInfoSev = asInt(eventGetRoadInfoSeverity.invoke(ev), 0);
                }
                boolean isMajor = false;
                if (eventHasIsMajorEvent != null && eventGetIsMajorEvent != null
                        && Boolean.TRUE.equals(eventHasIsMajorEvent.invoke(ev))) {
                    isMajor = Boolean.TRUE.equals(eventGetIsMajorEvent.invoke(ev));
                }
                int duration = 0;
                if (eventHasDuration != null && eventGetDuration != null
                        && Boolean.TRUE.equals(eventHasDuration.invoke(ev))) {
                    duration = asInt(eventGetDuration.invoke(ev), 0);
                }
                double startRatio = -1.0;
                if (eventHasRatioStart != null && eventGetRatioStart != null
                        && Boolean.TRUE.equals(eventHasRatioStart.invoke(ev))) {
                    startRatio = asDouble(eventGetRatioStart.invoke(ev), -1.0);
                }
                double endRatio = -1.0;
                if (eventHasRatioEnd != null && eventGetRatioEnd != null
                        && Boolean.TRUE.equals(eventHasRatioEnd.invoke(ev))) {
                    endRatio = asDouble(eventGetRatioEnd.invoke(ev), -1.0);
                }

                int sev = TrafficEtaClassifier.normalizeRouteEventSeverity(
                        alertTypeVal, subTypeName, roadInfoSev, isMajor);
                out.add(new TrafficEtaClassifier.RouteTrafficEvent(sev, duration, startRatio, endRatio));
            } catch (Throwable ignored) {
                // Skip malformed event entry rather than failing the whole route.
            }
        }
        return out.isEmpty() ? Collections.emptyList() : out;
    }

    private static boolean initBuilderFields() {
        if (builderFieldsInit) {
            return remainingTimeSecondsField != null && remainingTimeColorField != null;
        }
        synchronized (LOCK) {
            if (builderFieldsInit) {
                return remainingTimeSecondsField != null && remainingTimeColorField != null;
            }
            try {
                Field secField = TravelEstimate.Builder.class.getDeclaredField("mRemainingTimeSeconds");
                secField.setAccessible(true);
                Field colField = TravelEstimate.Builder.class.getDeclaredField("mRemainingTimeColor");
                colField.setAccessible(true);
                remainingTimeSecondsField = secField;
                remainingTimeColorField = colField;
            } catch (Throwable t) {
                logError("failed to reflect TravelEstimate.Builder fields", t);
            }
            builderFieldsInit = true;
            return remainingTimeSecondsField != null && remainingTimeColorField != null;
        }
    }

    private static boolean initRouteReflection() {
        if (routeReflectInit) {
            return routeParseFrom != null;
        }
        synchronized (LOCK) {
            if (routeReflectInit) {
                return routeParseFrom != null;
            }
            try {
                Class<?> cls = Class.forName("com.waze.jni.protos.navigate.NavigationRoute");
                routeParseFrom = cls.getMethod("parseFrom", byte[].class);
                routeGetTotalTimeSeconds = cls.getMethod("getTotalTimeSeconds");
                routeGetTotalLengthMeters = cls.getMethod("getTotalLengthMeters");
                routeGetEventsList = cls.getMethod("getEventsList");
            } catch (Throwable t) {
                logError("failed to reflect NavigationRoute", t);
            }
            routeReflectInit = true;
            return routeParseFrom != null;
        }
    }

    private static boolean initEventReflection(Class<?> cls) {
        if (eventReflectInit) {
            return eventGetAlertTypeValue != null;
        }
        synchronized (LOCK) {
            if (eventReflectInit) {
                return eventGetAlertTypeValue != null;
            }
            try {
                eventGetAlertTypeValue = cls.getMethod("getAlertTypeValue");
                eventGetAlertSubType = findMethodOrNull(cls, "getAlertSubType");
                eventHasRoadInfoSeverity = findMethodOrNull(cls, "hasRoadInfoSeverity");
                eventGetRoadInfoSeverity = findMethodOrNull(cls, "getRoadInfoSeverity");
                eventHasDuration = findMethodOrNull(cls, "hasDuration");
                eventGetDuration = findMethodOrNull(cls, "getDuration");
                eventHasRatioStart = findMethodOrNull(cls, "hasRatioOnRoadStart");
                eventGetRatioStart = findMethodOrNull(cls, "getRatioOnRoadStart");
                eventHasRatioEnd = findMethodOrNull(cls, "hasRatioOnRoadEnd");
                eventGetRatioEnd = findMethodOrNull(cls, "getRatioOnRoadEnd");
                eventHasIsMajorEvent = findMethodOrNull(cls, "hasIsMajorEvent");
                eventGetIsMajorEvent = findMethodOrNull(cls, "getIsMajorEvent");
            } catch (Throwable t) {
                logError("failed to reflect EventOnRoute", t);
            }
            eventReflectInit = true;
            return eventGetAlertTypeValue != null;
        }
    }

    private static boolean initZoneReflection() {
        if (zoneReflectInit) {
            return zoneParseFrom != null;
        }
        synchronized (LOCK) {
            if (zoneReflectInit) {
                return zoneParseFrom != null;
            }
            try {
                Class<?> cls = Class.forName("com.waze.jni.protos.navigate.TrafficZoneUpdate");
                zoneParseFrom = cls.getMethod("parseFrom", byte[].class);
                zoneGetTotalTimeSec = cls.getMethod("getTotalTimeSec");
                zoneGetPercentInTraffic = cls.getMethod("getPercentInTraffic");
                zoneGetJamsList = cls.getMethod("getJamsList");
            } catch (Throwable t) {
                logError("failed to reflect TrafficZoneUpdate", t);
            }
            zoneReflectInit = true;
            return zoneParseFrom != null;
        }
    }

    private static boolean initDistanceReflection() {
        if (distanceReflectInit) {
            return distanceParseFrom != null;
        }
        synchronized (LOCK) {
            if (distanceReflectInit) {
                return distanceParseFrom != null;
            }
            try {
                Class<?> cls = Class.forName("com.waze.jni.protos.navigate.DistanceUpdate");
                distanceParseFrom = cls.getMethod("parseFrom", byte[].class);
                distanceGetRawMeters = cls.getMethod("getRawMeters");
            } catch (Throwable t) {
                logError("failed to reflect DistanceUpdate", t);
            }
            distanceReflectInit = true;
            return distanceParseFrom != null;
        }
    }

    private static Method findMethodOrNull(Class<?> cls, String name) {
        try {
            return cls.getMethod(name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int asInt(Object value, int fallback) {
        return value instanceof Number ? ((Number) value).intValue() : fallback;
    }

    private static long asLong(Object value, long fallback) {
        return value instanceof Number ? ((Number) value).longValue() : fallback;
    }

    private static double asDouble(Object value, double fallback) {
        return value instanceof Number ? ((Number) value).doubleValue() : fallback;
    }

    private static void logError(String message, Throwable t) {
        if (debugLoggingEnabled()) {
            Log.w(TAG, message, t);
        }
    }
}
