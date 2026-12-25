/*
 * Original code credited to Hoo-dles (https://codeberg.org/hoodles/morphe-patches)
 * and MorpheApp (https://github.com/MorpheApp/morphe-patches), GPLv3.
 *
 * Adapted for Morphe MicroG 8.0 (app.morphe.android.gms) with zero external dependencies.
 */

package com.hfbauman.morphe.extension.googlenews;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentProviderClient;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import java.util.concurrent.atomic.AtomicBoolean;

@SuppressWarnings("unused")
public final class MicroGSupport {
    private static final String TAG = "GoogleNewsMicroG";

    private static final String GMS_CORE_PACKAGE_NAME = "app.morphe.android.gms";
    private static final String OLD_MICROG_PACKAGE_NAME = "app.revanced.android.gms";
    private static final Uri GMS_CORE_PROVIDER =
            Uri.parse("content://app.morphe.android.gsf.gservices/prefix");

    private static final String MICROG_DOWNLOAD_URL = "https://morphe.software/microg";
    private static final String DONT_KILL_MY_APP_URL = "https://dontkillmyapp.com/?app=MicroG";

    // From MorpheApp/MicroG-RE v8.0.0 build.gradle (ourGmsVersionCode = 255070352).
    private static final long MIN_REQUIRED_VERSION_CODE = 255070352L;

    private static final long DIALOG_DELAY_MS = 150L;

    private static final AtomicBoolean CHECK_IN_PROGRESS = new AtomicBoolean(false);

    private MicroGSupport() {
    }

    /**
     * Injection point called from StartActivity.onCreate(Bundle).
     */
    public static void checkGmsCore(Activity activity) {
        if (activity == null) return;
        if (!CHECK_IN_PROGRESS.compareAndSet(false, true)) return;

        try {
            PackageManager manager = activity.getPackageManager();

            // 1. Verify Morphe MicroG 8.0 (app.morphe.android.gms) is installed.
            PackageInfo info;
            try {
                info = manager.getPackageInfo(GMS_CORE_PACKAGE_NAME, PackageManager.GET_ACTIVITIES);
            } catch (PackageManager.NameNotFoundException notFound) {
                if (isPackageInstalled(manager, OLD_MICROG_PACKAGE_NAME)) {
                    Log.i(TAG, "Only legacy MicroG (app.revanced.android.gms) is installed");
                    showOldMicroGDialog(activity);
                } else {
                    Log.i(TAG, "Morphe MicroG 8.0 was not found");
                    Toast.makeText(
                            activity.getApplicationContext(),
                            "Morphe MicroG 8.0 is not installed. Opening download page...",
                            Toast.LENGTH_LONG
                    ).show();
                    openUrlAndFinish(activity, MICROG_DOWNLOAD_URL);
                }
                return;
            }

            // 2. Verify minimum MicroG versionCode.
            long versionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? info.getLongVersionCode()
                    : info.versionCode;
            if (versionCode < MIN_REQUIRED_VERSION_CODE) {
                Log.i(TAG, "Installed MicroG versionCode " + versionCode
                        + " is older than required " + MIN_REQUIRED_VERSION_CODE);
                Toast.makeText(
                        activity.getApplicationContext(),
                        "Morphe MicroG 8.0 or newer is required. Please update MicroG.",
                        Toast.LENGTH_LONG
                ).show();
                Intent launchIntent = manager.getLaunchIntentForPackage(GMS_CORE_PACKAGE_NAME);
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NEW_TASK);
                    activity.startActivity(launchIntent);
                } else {
                    openUrlAndFinish(activity, MICROG_DOWNLOAD_URL);
                }
                return;
            }

            // 3. Check battery optimizations (skip on Android Automotive).
            if (isAndroidAutomotive(manager)) {
                Log.d(TAG, "Device is Android Automotive; skipping battery optimization check");
            } else if (batteryOptimizationsEnabled(activity)) {
                Log.i(TAG, "Morphe MicroG is not exempt from battery optimizations");
                showDialog(
                        activity,
                        "Action needed",
                        "MicroG battery optimizations must be disabled to prevent issues.\n\n"
                                + "Disabling battery optimizations for MicroG will not negatively affect battery usage.\n\n"
                                + "Tap Continue and allow optimization changes.",
                        "Continue",
                        true,
                        () -> openBatteryOptimizationSettings(activity)
                );
                return;
            }

            // 4. Verify GmsCore provider is reachable in the background.
            try (ContentProviderClient client =
                         activity.getContentResolver().acquireContentProviderClient(GMS_CORE_PROVIDER)) {
                if (client == null) {
                    Log.i(TAG, "Morphe MicroG is not running in the background");
                    showDialog(
                            activity,
                            "Action needed",
                            "MicroG does not have permission to run in the background.\n\n"
                                    + "Follow the \"Don't kill my app\" guide for your phone, and apply "
                                    + "the instructions to your MicroG installation.\n\n"
                                    + "This is required for the app to work.",
                            "Open website",
                            true,
                            () -> openUrlAndFinish(activity, DONT_KILL_MY_APP_URL)
                    );
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "checkGmsCore failure", t);
        } finally {
            CHECK_IN_PROGRESS.set(false);
        }
    }

    private static boolean isPackageInstalled(PackageManager manager, String packageName) {
        try {
            manager.getPackageInfo(packageName, 0);
            return true;
        } catch (PackageManager.NameNotFoundException ignored) {
            return false;
        }
    }

    private static boolean isAndroidAutomotive(PackageManager manager) {
        return manager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE);
    }

    private static boolean batteryOptimizationsEnabled(Activity activity) {
        PowerManager powerManager = (PowerManager) activity.getSystemService(Activity.POWER_SERVICE);
        if (powerManager == null) return false;
        return !powerManager.isIgnoringBatteryOptimizations(GMS_CORE_PACKAGE_NAME);
    }

    @SuppressLint("BatteryLife")
    private static void openBatteryOptimizationSettings(Activity activity) {
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.fromParts("package", GMS_CORE_PACKAGE_NAME, null));
            activity.startActivityForResult(intent, 0);
        } catch (Exception ex) {
            Log.w(TAG, "Direct battery optimization intent failed; opening settings list", ex);
            try {
                activity.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception inner) {
                Log.e(TAG, "Failed to open battery optimization settings", inner);
            }
        }
    }

    private static void showOldMicroGDialog(Activity activity) {
        showDialog(
                activity,
                "New MicroG required",
                "This app now needs Morphe MicroG 8.0 (app.morphe.android.gms), "
                        + "and no longer works with the old MicroG (app.revanced.android.gms) you have installed.\n\n"
                        + "The old MicroG cannot update to the new one. Tap Open website to download and install the new MicroG.\n\n"
                        + "Do not uninstall the old MicroG first, so your accounts can be copied to the new MicroG.",
                "Open website",
                false,
                () -> openUrlAndFinish(activity, MICROG_DOWNLOAD_URL)
        );
    }

    private static void showDialog(
            Activity activity,
            String title,
            String message,
            String positiveButton,
            boolean cancelable,
            Runnable onPositive
    ) {
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            try {
                AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                        .setTitle(title)
                        .setMessage(message)
                        .setCancelable(cancelable)
                        .setPositiveButton(positiveButton, (dialog, which) -> onPositive.run());
                builder.show();
            } catch (Exception ex) {
                Log.e(TAG, "Failed to display dialog: " + title, ex);
            }
        }, DIALOG_DELAY_MS);
    }

    private static void openUrlAndFinish(Activity activity, String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.getApplicationContext().startActivity(intent);
        } catch (Exception ex) {
            Log.e(TAG, "Failed to open URL: " + url, ex);
        } finally {
            activity.finish();
        }
    }
}
