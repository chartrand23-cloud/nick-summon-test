package com.louchart.nicksummon;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;

/**
 * The proven piece-3 chain, shared by the OPEN VOICE button
 * (MainActivity), the wake-word ears (WakeWordService), and
 * the "Talk to Nick" widget (TalkWidgetReceiver): arm
 * NickTapService, fire Route 5 (ACTION_ASSIST aimed at the
 * default assistant package) so Muse opens, and let the tap
 * service press the voice button. The widget arms for longer
 * (30s) so the chain survives an unlock demand first.
 *
 * Proven on Louis's Galaxy S25 FE, 2026-12-25: one trigger,
 * Muse opened, voice call started, no further touch. The
 * lock-screen widget also proved the chain completes after
 * unlock (Muse held behind keyguard; exact "Start voice
 * call" node tapped via ACTION_CLICK).
 *
 * v1.4 experiment (locked widget tap only): fire ACTION_ASSIST
 * UN-AIMED so Android routes it to the default assistant
 * instead of opening Muse's app activity. An assistant
 * session/sheet may show over the lock screen where an app
 * window cannot; whether Muse's session talks while locked
 * is the open question. If voice does not open over the lock
 * screen and Louis unlocks inside the arm window,
 * NickTapService calls refireRoute5() once.
 *
 * Intent research (2026-12-25): ACTION_ASSIST documented
 * extras are EXTRA_ASSIST_PACKAGE, EXTRA_ASSIST_CONTEXT and
 * optionally EXTRA_REFERRER. VoiceInteractionSession
 * SHOW_WITH_ASSIST / SHOW_SOURCE_* are onShow() flags set by
 * the system/assistant service via showSession(); no
 * documented intent extra lets a third-party app request
 * them. Only documented extras are set, and logged.
 */
final class VoiceOpener {

    static final long ARM_WINDOW_MS = 10_000L;

    private VoiceOpener() {
    }

    /**
     * Runs the chain. Returns true if Muse was asked to open.
     * Every step and failure is written to the shared log.
     */
    static boolean openVoice(Context context, String source) {
        return openVoice(context, source, ARM_WINDOW_MS);
    }

    static boolean openVoice(Context context, String source, long armWindowMs) {
        if (!checkTapService(context, source)) return false;
        String pkg = defaultAssistantPackage(context);
        if (pkg == null) { logNoAssistant(context, source); return false; }
        SummonLog.arm(context, System.currentTimeMillis() + armWindowMs,
                SummonLog.ARM_MODE_ROUTE5);
        SummonLog.setStatus(context, "Piece 3: ARMED — opening Muse…");
        SummonLog.prefs(context).edit()
                .putBoolean(SummonLog.KEY_AWAITING_RETURN, true).apply();
        SummonLog.log(context, "--- Open voice (" + source + ") ---");
        SummonLog.log(context, "Armed for " + (armWindowMs / 1000L)
                + "s. Firing Route 5 (ACTION_ASSIST -> " + pkg + ").");
        return fireRoute5(context, pkg, true);
    }

    /**
     * v1.4 locked-widget experiment: arm, then fire
     * ACTION_ASSIST with NO package so Android hands it to the
     * default assistant (Muse) as an assistant invocation,
     * which may produce a session/sheet over the lock screen
     * instead of an app window held behind the keyguard.
     */
    static boolean openVoiceAssistantLocked(Context context, String source,
                                            long armWindowMs) {
        if (!checkTapService(context, source)) return false;
        String pkg = defaultAssistantPackage(context);
        if (pkg == null) { logNoAssistant(context, source); return false; }
        SummonLog.arm(context, System.currentTimeMillis() + armWindowMs,
                SummonLog.ARM_MODE_ASSISTANT_LOCKED);
        SummonLog.setStatus(context,
                "Piece 3: ARMED — knocking on the assistant over the lock screen…");
        SummonLog.prefs(context).edit()
                .putBoolean(SummonLog.KEY_AWAITING_RETURN, true).apply();
        SummonLog.log(context, "--- Open voice (" + source
                + ", assistant-session experiment) ---");
        SummonLog.log(context, "Armed for " + (armWindowMs / 1000L)
                + "s. Default assistant package is " + pkg
                + " (for the record / later Route 5 refire).");
        Intent intent = new Intent(Intent.ACTION_ASSIST);
        // Deliberately NO setPackage(): un-aimed, so Android
        // routes to the default assistant session rather than
        // Muse's app activity.
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.putExtra(Intent.EXTRA_ASSIST_PACKAGE, context.getPackageName());
        Bundle assistContext = new Bundle();
        assistContext.putString("source", source);
        assistContext.putBoolean("keyguard_locked", true);
        assistContext.putBoolean("wants_voice_call", true);
        intent.putExtra(Intent.EXTRA_ASSIST_CONTEXT, assistContext);
        SummonLog.log(context, "Firing ACTION_ASSIST un-aimed (no package), "
                + "FLAG_ACTIVITY_NEW_TASK, EXTRA_ASSIST_PACKAGE="
                + context.getPackageName()
                + ", EXTRA_ASSIST_CONTEXT={source=" + source
                + ", keyguard_locked=true, wants_voice_call=true}. "
                + "SHOW_WITH_ASSIST is a session onShow flag, not an "
                + "intent extra a third-party app can set.");
        try {
            context.startActivity(intent);
            SummonLog.log(context, "Assistant knock handed to Android. "
                    + "Watching for a Muse session/sheet over the "
                    + "lock screen; only an exact \"Start voice call\" "
                    + "node may be tapped while locked, never a "
                    + "fallback gesture.");
            return true;
        } catch (ActivityNotFoundException e) {
            SummonLog.disarm(context);
            SummonLog.setStatus(context, "Piece 3: assistant did not open.");
            SummonLog.log(context, "FAILED ActivityNotFoundException: "
                    + e.getMessage() + " Disarmed.");
            return false;
        } catch (SecurityException e) {
            SummonLog.disarm(context);
            SummonLog.setStatus(context, "Piece 3: assistant did not open.");
            SummonLog.log(context, "FAILED SecurityException: "
                    + e.getMessage() + " Disarmed.");
            return false;
        }
    }

    /**
     * One-shot proven-chain refire after an unlock that
     * followed a locked assistant knock. Does NOT re-arm or
     * extend the window; NickTapService enforces at-most-once
     * via SummonLog.KEY_ROUTE5_REFIRE_DONE.
     */
    static boolean refireRoute5(Context context, String source) {
        String pkg = defaultAssistantPackage(context);
        if (pkg == null) { logNoAssistant(context, source); return false; }
        SummonLog.log(context, "Unlock seen inside the arm window and "
                + "voice not started yet: firing proven Route 5 once ("
                + source + ", ACTION_ASSIST -> " + pkg + ").");
        return fireRoute5(context, pkg, false);
    }

    private static boolean fireRoute5(Context context, String pkg,
                                      boolean disarmOnFailure) {
        Intent intent = new Intent(Intent.ACTION_ASSIST).setPackage(pkg);
        // Needed when fired from a service/receiver (no activity
        // context); harmless when fired from MainActivity.
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            SummonLog.log(context,
                    "Muse opening. Service is watching for the voice button…");
            return true;
        } catch (ActivityNotFoundException e) {
            if (disarmOnFailure) SummonLog.disarm(context);
            SummonLog.setStatus(context, "Piece 3: Muse did not open.");
            SummonLog.log(context, "FAILED ActivityNotFoundException: "
                    + e.getMessage()
                    + (disarmOnFailure ? " Disarmed." : " Still armed."));
            return false;
        } catch (SecurityException e) {
            if (disarmOnFailure) SummonLog.disarm(context);
            SummonLog.setStatus(context, "Piece 3: Muse did not open.");
            SummonLog.log(context, "FAILED SecurityException: "
                    + e.getMessage()
                    + (disarmOnFailure ? " Disarmed." : " Still armed."));
            return false;
        }
    }

    private static boolean checkTapService(Context context, String source) {
        if (isTapServiceEnabled(context)) return true;
        SummonLog.setStatus(context,
                "Piece 3: service is OFF — turn it on in Accessibility Settings first.");
        SummonLog.log(context, "Open voice (" + source + "): tap service is OFF. "
                + "Turn it on: Settings > Accessibility > Installed apps "
                + "> Nick Summon Test.");
        return false;
    }

    private static void logNoAssistant(Context context, String source) {
        SummonLog.log(context, "Open voice (" + source + "): could not work out "
                + "the default assistant package. Is Muse set as the "
                + "default assistant?");
    }

    /** Is NickTapService switched on in Accessibility Settings? */
    static boolean isTapServiceEnabled(Context context) {
        String enabled = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(enabled)) return false;
        ComponentName mine = new ComponentName(context, NickTapService.class);
        for (String part : enabled.split(":")) {
            ComponentName cn = ComponentName.unflattenFromString(part);
            if (mine.equals(cn)) return true;
        }
        return false;
    }

    /**
     * Package of the currently selected assistant, or null.
     * Primary: voice_interaction_service. Fallback (Gemini hub
     * review bug 3): the older "assistant" secure setting.
     */
    static String defaultAssistantPackage(Context context) {
        String pkg = packageFromSetting(context, "voice_interaction_service");
        if (pkg != null) return pkg;
        return packageFromSetting(context, "assistant");
    }

    private static String packageFromSetting(Context context, String key) {
        String value = Settings.Secure.getString(context.getContentResolver(), key);
        if (!TextUtils.isEmpty(value)) {
            ComponentName cn = ComponentName.unflattenFromString(value);
            if (cn != null) return cn.getPackageName();
        }
        return null;
    }
}
