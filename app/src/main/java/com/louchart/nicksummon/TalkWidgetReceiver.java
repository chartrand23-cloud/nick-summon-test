package com.louchart.nicksummon;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Receives the "Talk to Nick" widget tap (broadcast
 * PendingIntent — see TalkWidgetProvider for why) and runs
 * the proven VoiceOpener chain: arm NickTapService, fire
 * Route 5 so Muse opens, tap service presses voice.
 *
 * Lock-screen honesty: we do not bypass the lock screen and
 * cannot promise Muse opens over it. Two cases:
 *  - Muse (as default assistant) may appear over the keyguard,
 *    or Android may hold it behind the lock screen until Louis
 *    unlocks. Either way the tap service is armed for a longer
 *    30-second window on widget taps, so if unlock is demanded
 *    the chain still completes right after unlock: Muse comes
 *    to the front, the still-armed service sees its window and
 *    taps voice. No re-fire loop needed, and the service
 *    refuses to tap anything while the keyguard is locked.
 *  - If Android blocks the background activity launch
 *    outright, startActivity fails silently (no exception);
 *    the log says the launch was handed over, and the absence
 *    of any "Muse window seen" line after that is the tell.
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
        if (locked) {
            SummonLog.log(context, "Phone is locked. Arming for 30s and "
                    + "opening Muse anyway: if Android demands unlock, "
                    + "unlock and the chain should finish by itself. "
                    + "Nothing taps while the lock screen is up.");
        }
        boolean opened = VoiceOpener.openVoice(
                context, "Talk to Nick widget", WIDGET_ARM_WINDOW_MS);
        SummonLog.log(context, "Widget opener result: "
                + (opened
                        ? "Muse launch handed to Android. If Muse does "
                                + "not appear and no \"Muse window seen\" "
                                + "line follows, Android blocked the "
                                + "background launch."
                        : "opener refused (see line above)."));
    }
}
