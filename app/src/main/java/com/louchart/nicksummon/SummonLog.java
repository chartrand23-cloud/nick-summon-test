package com.louchart.nicksummon;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Shared state between MainActivity and NickTapService.
 *
 * Both run in the same process, but the accessibility service
 * acts while Muse is in front and this app is backgrounded,
 * so the log, the armed deadline, and the status line live in
 * SharedPreferences where either side can read/write them.
 * Nothing here leaves the phone.
 */
final class SummonLog {

    static final String PREFS = "nick_summon";
    static final String KEY_LOG = "log";
    static final String KEY_ROUTE = "route";
    static final String KEY_STATUS = "piece3_status";
    static final String KEY_ARMED_UNTIL = "piece3_armed_until";
    static final String KEY_ARM_MODE = "piece3_arm_mode";
    static final String KEY_ARM_STARTED_AT = "piece3_arm_started_at";
    static final String KEY_ROUTE5_REFIRE_DONE = "piece3_route5_refire_done";
    static final String ARM_MODE_ROUTE5 = "route5";
    static final String ARM_MODE_ASSISTANT_LOCKED = "assistant_locked";
    static final String KEY_FALLBACK_ON = "piece3_fallback_on";
    static final String KEY_FALLBACK_X = "piece3_fallback_x_pct";
    static final String KEY_FALLBACK_Y = "piece3_fallback_y_pct";
    static final String KEY_AWAITING_RETURN = "awaiting_return";
    static final String KEY_WAKE_STATUS = "ears_status";
    static final String KEY_LAST_HEARD = "ears_last_heard";
    static final String KEY_LISTENING = "ears_listening";
    static final String KEY_WAKELOCK_ON = "ears_wakelock_on";
    static final String KEY_ONDEVICE_ON = "ears_ondevice_on";

    /** Package of the Muse app — the only app the tap service watches. */
    static final String MUSE_PACKAGE = "com.facebook.aura";

    private static final int MAX_LOG_CHARS = 24000;

    private SummonLog() {
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static synchronized void log(Context context, String message) {
        SharedPreferences prefs = prefs(context);
        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String updated = prefs.getString(KEY_LOG, "") + time + "  " + message + "\n";
        if (updated.length() > MAX_LOG_CHARS) {
            updated = updated.substring(updated.length() - MAX_LOG_CHARS);
        }
        prefs.edit().putString(KEY_LOG, updated).apply();
    }

    static String readLog(Context context) {
        return prefs(context).getString(KEY_LOG, "");
    }

    static void setStatus(Context context, String status) {
        prefs(context).edit().putString(KEY_STATUS, status).apply();
    }

    static String getStatus(Context context) {
        return prefs(context).getString(KEY_STATUS, "Piece 3: not armed.");
    }

    static void arm(Context context, long untilEpochMs) {
        arm(context, untilEpochMs, ARM_MODE_ROUTE5);
    }

    static void arm(Context context, long untilEpochMs, String mode) {
        prefs(context).edit()
                .putLong(KEY_ARMED_UNTIL, untilEpochMs)
                .putString(KEY_ARM_MODE, mode)
                .putLong(KEY_ARM_STARTED_AT, System.currentTimeMillis())
                .putBoolean(KEY_ROUTE5_REFIRE_DONE, false)
                .apply();
    }

    static void disarm(Context context) {
        prefs(context).edit()
                .putLong(KEY_ARMED_UNTIL, 0L)
                .remove(KEY_ARM_MODE)
                .remove(KEY_ARM_STARTED_AT)
                .putBoolean(KEY_ROUTE5_REFIRE_DONE, false)
                .apply();
    }

    static String armMode(Context context) {
        return prefs(context).getString(KEY_ARM_MODE, ARM_MODE_ROUTE5);
    }

    static long armStartedAt(Context context) {
        return prefs(context).getLong(KEY_ARM_STARTED_AT, 0L);
    }

    static boolean isRoute5RefireDone(Context context) {
        return prefs(context).getBoolean(KEY_ROUTE5_REFIRE_DONE, false);
    }

    static void setRoute5RefireDone(Context context) {
        prefs(context).edit().putBoolean(KEY_ROUTE5_REFIRE_DONE, true).apply();
    }

    static long armedUntil(Context context) {
        return prefs(context).getLong(KEY_ARMED_UNTIL, 0L);
    }

    static boolean isArmed(Context context) {
        return armedUntil(context) > System.currentTimeMillis();
    }

    static void setWakeStatus(Context context, String status) {
        prefs(context).edit().putString(KEY_WAKE_STATUS, status).apply();
    }

    static String getWakeStatus(Context context) {
        return prefs(context).getString(KEY_WAKE_STATUS, "Ears: OFF.");
    }

    static void setLastHeard(Context context, String phrase) {
        prefs(context).edit().putString(KEY_LAST_HEARD, phrase).apply();
    }

    static String getLastHeard(Context context) {
        return prefs(context).getString(KEY_LAST_HEARD, "(nothing yet)");
    }

    static boolean isListening(Context context) {
        return prefs(context).getBoolean(KEY_LISTENING, false);
    }
}
