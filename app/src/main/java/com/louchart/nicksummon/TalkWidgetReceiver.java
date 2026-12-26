package com.louchart.nicksummon;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Receives the "Talk to Nick" widget tap (broadcast
 * PendingIntent — see TalkWidgetProvider for why).
 *
 * Unlocked: proven VoiceOpener Route 5 chain, unchanged.
 *
 * Locked (v1.4 experiment): knock on Muse as the default
 * assistant (un-aimed ACTION_ASSIST) instead of opening its
 * app activity, because an assistant session/sheet may show
 * over the lock screen where an app window is held behind
 * the keyguard (proven v1.3.2 behaviour). Louis's verdict on
 * that: "if i gotta unlock the screen anyway then whats the
 * point" — he chose to try this route. Honest unknown:
 * whether Muse's session appears/listens/talks while locked
 * or still demands unlock. We do not bypass lock security.
 * While locked the tap service may ACTION_CLICK only an
 * exact "Start voice call" node, never a fallback gesture.
 * If voice does not open over the lock screen and Louis
 * unlocks inside the 30s arm window, the tap service fires
 * proven Route 5 once so the chain still completes.
 * If Android blocks the background launch outright,
 * startActivity fails silently; absence of any Muse-window
 * log line after the knock is the tell.
 *
 * Every step is logged on-phone: widget tap, keyguard state,
 * opener result.
 */
public class TalkWidgetReceiver extends BroadcastReceiver {

    static final String ACTION_TALK = "com.louchart.nicksummon.TALK_TO_NICK";

    /** Longer than the button's 10s: covers an unlock first. */
    static final long WIDGET_ARM_WINDOW_MS = 30_000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_TALK.equals(intent.getAction())) return;

        KeyguardManager keyguard = (KeyguardManager)
                context.getSystemService(Context.KEYGUARD_SERVICE);
        boolean locked = keyguard != null && keyguard.isKeyguardLocked();
        boolean deviceLocked = keyguard != null && keyguard.isDeviceLocked();
        SummonLog.log(context, "--- Talk to Nick widget tapped ---");
        SummonLog.log(context, "Keyguard locked: " + locked
                + " (device locked: " + deviceLocked + ").");
        boolean opened;
        if (locked) {
            SummonLog.log(context, "Phone is locked. v1.4: arming for 30s "
                    + "and knocking on the default assistant "
                    + "(un-aimed ACTION_ASSIST) instead of opening "
                    + "Muse's app. Touch nothing: note whether a "
                    + "sheet appears, whether it listens, and "
                    + "whether Nick talks without unlock.");
            opened = VoiceOpener.openVoiceAssistantLocked(
                    context, "Talk to Nick widget", WIDGET_ARM_WINDOW_MS);
        } else {
            opened = VoiceOpener.openVoice(
                    context, "Talk to Nick widget", WIDGET_ARM_WINDOW_MS);
        }
        SummonLog.log(context, "Widget opener result: "
                + (opened
                        ? (locked
                                ? "assistant knock handed to Android. If no "
                                        + "Muse session/window line follows, "
                                        + "Android/Muse did not show a sheet "
                                        + "over the lock screen."
                                : "Muse launch handed to Android. If Muse does "
                                        + "not appear and no \"Muse window seen\" "
                                        + "line follows, Android blocked the "
                                        + "background launch.")
                        : "opener refused (see line above)."));
    }
}
