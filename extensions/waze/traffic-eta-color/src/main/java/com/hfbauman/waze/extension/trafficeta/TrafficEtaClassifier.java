package com.hfbauman.waze.extension.trafficeta;

import java.util.List;

/**
 * Pure, dependency-free traffic severity classifier for Android Auto ETA coloring.
 * Combines full-route traffic events (with live progress decay) and Waze's real-time
 * traffic zone updates, applying sensitivity presets and hysteresis to avoid flicker.
 */
public final class TrafficEtaClassifier {
    public static final int LEVEL_CLEAR = 0;
    public static final int LEVEL_MODERATE = 1;
    public static final int LEVEL_HEAVY = 2;

    public static final int SEVERITY_LIGHT = 0;
    public static final int SEVERITY_MODERATE = 1;
    public static final int SEVERITY_HEAVY = 2;
    public static final int SEVERITY_STANDSTILL = 3;

    public static final int SENSITIVITY_RELAXED = 0;
    public static final int SENSITIVITY_NORMAL = 1;
    public static final int SENSITIVITY_SENSITIVE = 2;

    private static final double HYSTERESIS_FACTOR = 0.80;

    private TrafficEtaClassifier() {
    }

    /** Immutable representation of a traffic-related EventOnRoute entry. */
    public static final class RouteTrafficEvent {
        public final int severity;
        public final int durationSec;
        public final double startRatio;
        public final double endRatio;

        public RouteTrafficEvent(int severity, int durationSec, double startRatio, double endRatio) {
            this.severity = Math.max(SEVERITY_LIGHT, Math.min(SEVERITY_STANDSTILL, severity));
            this.durationSec = Math.max(0, durationSec);
            this.startRatio = startRatio;
            this.endRatio = endRatio;
        }
    }

    /** Immutable classification output for logging and testing. */
    public static final class ClassificationResult {
        public final int level;
        public final int effectiveJamSec;
        public final int routeJamSec;
        public final int zoneJamSec;
        public final int maxSeverity;
        public final double progress;
        public final double jamRatio;

        public ClassificationResult(
                int level,
                int effectiveJamSec,
                int routeJamSec,
                int zoneJamSec,
                int maxSeverity,
                double progress,
                double jamRatio
        ) {
            this.level = level;
            this.effectiveJamSec = effectiveJamSec;
            this.routeJamSec = routeJamSec;
            this.zoneJamSec = zoneJamSec;
            this.maxSeverity = maxSeverity;
            this.progress = progress;
            this.jamRatio = jamRatio;
        }
    }

    /** True for EventOnRoute AlertType enum values representing traffic or closures. */
    public static boolean isTrafficAlertType(int alertTypeValue) {
        // 3 = JAM, 4 = TRAFFIC_INFO, 12 = ROAD_CLOSED, 14 = SYSTEM_ROAD_CLOSED
        return alertTypeValue == 3 || alertTypeValue == 4 || alertTypeValue == 12 || alertTypeValue == 14;
    }

    /** Normalizes an EventOnRoute alert into SEVERITY_LIGHT..SEVERITY_STANDSTILL. */
    public static int normalizeRouteEventSeverity(
            int alertTypeValue,
            String subTypeName,
            int roadInfoSeverity,
            boolean isMajorEvent
    ) {
        if (alertTypeValue == 12 || alertTypeValue == 14) {
            return SEVERITY_STANDSTILL;
        }

        int severity;
        if (subTypeName != null && subTypeName.contains("STAND_STILL")) {
            severity = SEVERITY_STANDSTILL;
        } else if (subTypeName != null && subTypeName.contains("HEAVY")) {
            severity = SEVERITY_HEAVY;
        } else if (subTypeName != null && subTypeName.contains("MODERATE")) {
            severity = SEVERITY_MODERATE;
        } else if (subTypeName != null && subTypeName.contains("LIGHT")) {
            severity = SEVERITY_LIGHT;
        } else if (roadInfoSeverity >= 4) {
            severity = SEVERITY_STANDSTILL;
        } else if (roadInfoSeverity == 3) {
            severity = SEVERITY_HEAVY;
        } else if (roadInfoSeverity == 2) {
            severity = SEVERITY_MODERATE;
        } else {
            severity = SEVERITY_LIGHT;
        }

        if (isMajorEvent && severity < SEVERITY_HEAVY) {
            severity = SEVERITY_HEAVY;
        }
        return severity;
    }

    /** Normalizes TrafficJamSection.Severity enum value into SEVERITY_LIGHT..SEVERITY_STANDSTILL. */
    public static int normalizeZoneSeverity(int levelValue) {
        switch (levelValue) {
            case 1:
                return SEVERITY_MODERATE;
            case 2:
                return SEVERITY_HEAVY;
            case 3:
            case 5: // ClosedRoad
                return SEVERITY_STANDSTILL;
            case 0:
            default:
                return SEVERITY_LIGHT;
        }
    }

    /** Computes fraction of the route completed (0.0..1.0) from total and remaining meters. */
    public static double computeProgress(long routeTotalMeters, int liveRemainingMeters) {
        if (routeTotalMeters <= 0L || liveRemainingMeters < 0) {
            return 0.0;
        }
        if (liveRemainingMeters > routeTotalMeters * 1.15) {
            // Remaining distance exceeds route length (likely stale route before reroute update).
            return 0.0;
        }
        return clamp(1.0 - (liveRemainingMeters / (double) routeTotalMeters), 0.0, 1.0);
    }

    /** Classifies overall remaining traffic severity with sensitivity presets and hysteresis. */
    public static ClassificationResult classify(
            List<RouteTrafficEvent> routeEvents,
            double progress,
            boolean zoneActive,
            int zoneTotalTimeSec,
            int zonePercentInTraffic,
            int zoneMaxSeverity,
            long remainingEtaSec,
            int sensitivity,
            int previousLevel
    ) {
        double clampedProgress = clamp(progress, 0.0, 1.0);

        int routeJamSec = 0;
        int routeMaxSeverity = SEVERITY_LIGHT;
        if (routeEvents != null) {
            for (RouteTrafficEvent event : routeEvents) {
                if (event == null) {
                    continue;
                }
                if (event.durationSec <= 0 && event.severity < SEVERITY_STANDSTILL) {
                    continue;
                }
                double frac = remainingFraction(event.startRatio, event.endRatio, clampedProgress);
                if (frac <= 0.0) {
                    continue;
                }
                double remEventSec = event.durationSec * frac;
                routeJamSec += (int) Math.round(remEventSec);
                if (remEventSec >= 30.0 || event.severity >= SEVERITY_STANDSTILL) {
                    if (event.severity > routeMaxSeverity) {
                        routeMaxSeverity = event.severity;
                    }
                }
            }
        }

        int zoneJamSec = 0;
        int effectiveZoneMaxSev = SEVERITY_LIGHT;
        boolean effectiveZoneActive = false;
        if (zoneActive && zoneTotalTimeSec > 0) {
            int clampedPct = Math.max(0, Math.min(100, zonePercentInTraffic));
            zoneJamSec = (int) Math.round(zoneTotalTimeSec * ((100 - clampedPct) / 100.0));
            if (zoneJamSec < 15 && clampedPct >= 95) {
                zoneJamSec = 0;
            } else {
                effectiveZoneActive = true;
                effectiveZoneMaxSev = Math.max(SEVERITY_LIGHT, Math.min(SEVERITY_STANDSTILL, zoneMaxSeverity));
            }
        }

        int effectiveJamSec = Math.max(routeJamSec, zoneJamSec);
        int maxSeverity = Math.max(routeMaxSeverity, zoneJamSec > 0 ? effectiveZoneMaxSev : SEVERITY_LIGHT);
        double jamRatio = remainingEtaSec > 0L ? (effectiveJamSec / (double) remainingEtaSec) : 0.0;

        int level;
        if (effectiveJamSec == 0 && maxSeverity == SEVERITY_LIGHT) {
            level = LEVEL_CLEAR;
        } else {
            int rawLevel;
            if (isRed(effectiveJamSec, jamRatio, maxSeverity, sensitivity, 1.0)) {
                rawLevel = LEVEL_HEAVY;
            } else if (isYellow(effectiveJamSec, jamRatio, effectiveZoneActive, effectiveZoneMaxSev, zoneJamSec, sensitivity, 1.0)) {
                rawLevel = LEVEL_MODERATE;
            } else {
                rawLevel = LEVEL_CLEAR;
            }

            if (rawLevel >= previousLevel) {
                level = rawLevel;
            } else if (previousLevel == LEVEL_HEAVY) {
                if (isRed(effectiveJamSec, jamRatio, maxSeverity, sensitivity, HYSTERESIS_FACTOR)) {
                    level = LEVEL_HEAVY;
                } else if (isYellow(effectiveJamSec, jamRatio, effectiveZoneActive, effectiveZoneMaxSev, zoneJamSec, sensitivity, HYSTERESIS_FACTOR)) {
                    level = LEVEL_MODERATE;
                } else {
                    level = LEVEL_CLEAR;
                }
            } else if (previousLevel == LEVEL_MODERATE) {
                if (isYellow(effectiveJamSec, jamRatio, effectiveZoneActive, effectiveZoneMaxSev, zoneJamSec, sensitivity, HYSTERESIS_FACTOR)) {
                    level = LEVEL_MODERATE;
                } else {
                    level = LEVEL_CLEAR;
                }
            } else {
                level = rawLevel;
            }
        }

        return new ClassificationResult(
                level,
                effectiveJamSec,
                routeJamSec,
                zoneJamSec,
                maxSeverity,
                clampedProgress,
                jamRatio
        );
    }

    private static double remainingFraction(double startRatio, double endRatio, double progress) {
        if (startRatio >= 0.0 && endRatio >= 0.0 && endRatio > startRatio) {
            if (endRatio <= progress) {
                return 0.0;
            }
            double effStart = Math.max(progress, startRatio);
            return clamp((endRatio - effStart) / (endRatio - startRatio), 0.0, 1.0);
        }
        if (endRatio >= 0.0 && endRatio <= progress) {
            return 0.0;
        }
        return 1.0;
    }

    private static boolean isRed(int jamSec, double ratio, int maxSev, int sensitivity, double scale) {
        int standstillMinSec;
        int heavyMinSec;
        double heavyMinRatio;
        int anyMinSec;
        double anyMinRatio;

        switch (sensitivity) {
            case SENSITIVITY_RELAXED:
                standstillMinSec = 240;
                heavyMinSec = 480;
                heavyMinRatio = 0.35;
                anyMinSec = 900;
                anyMinRatio = 0.45;
                break;
            case SENSITIVITY_SENSITIVE:
                standstillMinSec = 60;
                heavyMinSec = 180;
                heavyMinRatio = 0.15;
                anyMinSec = 360;
                anyMinRatio = 0.25;
                break;
            case SENSITIVITY_NORMAL:
            default:
                standstillMinSec = 120;
                heavyMinSec = 300;
                heavyMinRatio = 0.25;
                anyMinSec = 600;
                anyMinRatio = 0.35;
                break;
        }

        if (maxSev >= SEVERITY_STANDSTILL && jamSec >= standstillMinSec * scale) {
            return true;
        }
        if (maxSev >= SEVERITY_HEAVY && (jamSec >= heavyMinSec * scale || ratio >= heavyMinRatio * scale)) {
            return true;
        }
        return jamSec >= anyMinSec * scale || ratio >= anyMinRatio * scale;
    }

    private static boolean isYellow(
            int jamSec,
            double ratio,
            boolean zoneActive,
            int zoneMaxSev,
            int zoneJamSec,
            int sensitivity,
            double scale
    ) {
        int minSec;
        double minRatio;
        int zoneMinSec;

        switch (sensitivity) {
            case SENSITIVITY_RELAXED:
                minSec = 240;
                minRatio = 0.15;
                zoneMinSec = 120;
                break;
            case SENSITIVITY_SENSITIVE:
                minSec = 60;
                minRatio = 0.05;
                zoneMinSec = 30;
                break;
            case SENSITIVITY_NORMAL:
            default:
                minSec = 120;
                minRatio = 0.10;
                zoneMinSec = 60;
                break;
        }

        if (jamSec >= minSec * scale || ratio >= minRatio * scale) {
            return true;
        }
        return zoneActive && zoneMaxSev >= SEVERITY_MODERATE && zoneJamSec >= zoneMinSec * scale;
    }

    private static double clamp(double value, double min, double max) {
        if (Double.isNaN(value)) {
            return min;
        }
        if (value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return value;
    }
}
