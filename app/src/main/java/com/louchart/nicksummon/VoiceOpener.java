package com.louchart.nicksummon;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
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
 * Muse opened, voice call started, no further touch.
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
        if (!isTapServiceEnabled(context)) {
            SummonLog.setStatus(context,
                    "Piece 3: service is OFF — turn it on in Accessibility Settings first.");
            SummonLog.log(context, "Open voice (" + source + "): tap service is OFF. "
                    + "Turn it on: Settings > Accessibility > Installed apps "
                    + "> Nick Summon Test.");
            return false;
        }
        String pkg = defaultAssistantPackage(context);
        if (pkg == null) {
            SummonLog.log(context, "Open voice (" + source + "): could not work out "
                    + "the default assistant package. Is Muse set as the "
                    + "default assistant?");
            return false;
        }
        SummonLog.arm(context, System.currentTimeMillis() + armWindowMs);
        SummonLog.setStatus(context, "Piece 3: ARMED — opening Muse…");
        SummonLog.prefs(context).edit()
                .putBoolean(SummonLog.KEY_AWAITING_RETURN, true).apply();
        SummonLog.log(context, "--- Open voice (" + source + ") ---");
        SummonLog.log(context, "Armed for " + (armWindowMs / 1000L)
                + "s. Firing Route 5 (ACTION_ASSIST -> " + pkg + ").");
        Intent intent = new Intent(Intent.ACTION_ASSIST).setPackage(pkg);
        // Needed when fired from WakeWordService (no activity context);
        // harmless when fired from MainActivity.
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            SummonLog.log(context,
                    "Muse opening. Service is watching for the voice button…");
            return true;
        } catch (ActivityNotFoundException e) {
            SummonLog.disarm(context);
            SummonLog.setStatus(context, "Piece 3: Muse did not open.");
            SummonLog.log(context,
                    "FAILED ActivityNotFoundException: " + e.getMessage() + " Disarmed.");
            return false;
        } catch (SecurityException e) {
            SummonLog.disarm(context);
            SummonLog.setStatus(context, "Piece 3: Muse did not open.");
            SummonLog.log(context,
                    "FAILED SecurityException: " + e.getMessage() + " Disarmed.");
            return false;
        }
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
