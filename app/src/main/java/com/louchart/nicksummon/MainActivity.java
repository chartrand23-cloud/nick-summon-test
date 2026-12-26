package com.louchart.nicksummon;

import android.Manifest;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * Nick Summon Test v1.4
 *
 * v1.0 proved (Louis's Galaxy, 2026-12-25): Route 5
 * (ACTION_ASSIST aimed at the default assistant package,
 * com.facebook.aura) opens Muse directly with no picker,
 * but lands in the app, not in a live voice call.
 *
 * v1.1 "piece 3", the finger — PROVEN on the Galaxy the same
 * evening: one tap on the orange button arms NickTapService
 * for 10 seconds and fires Route 5; the service (enabled by
 * Louis in Accessibility Settings, Muse events only) taps
 * Muse's voice-call button once. Voice call started with no
 * further touch. That chain now lives in VoiceOpener.
 *
 * v1.2 added "piece 4", the ears: START LISTENING runs
 * WakeWordService listening for "Hey Nick". Louis tested it
 * 2026-12-25: recognizer beeping annoyed him and battery was
 * a worry, so he pivoted — "just a lockscreen button so when
 * i press it i can talk to you while locked."
 *
 * v1.3 made that the main route: the "Talk to Nick" widget
 * (home screen, lock screen via Good Lock/LockStar) taps via
 * broadcast PendingIntent into TalkWidgetReceiver. Proven
 * v1.3.2: locked tap -> Muse held behind keyguard -> Louis
 * unlocks -> exact "Start voice call" node tapped -> call.
 * Louis: "if i gotta unlock the screen anyway then whats
 * the point" — he chose the assistant-session route.
 *
 * v1.4: locked widget tap knocks on Muse as default
 * assistant (un-aimed ACTION_ASSIST) instead of opening its
 * app; an assistant sheet may show over the lock screen.
 * While locked only an exact "Start voice call" ACTION_CLICK
 * is allowed, never a fallback gesture. If voice does not
 * open locked and Louis unlocks within 30s, Route 5 refires
 * once. Unlocked taps keep the proven chain. Ears remain
 * optional/off.
 *
 * The six-route test from v1.0 is unchanged below the piece 3
 * controls. Gemini's hub review fixes are in: insets guarded
 * for API 30+, MATCH_DEFAULT_ONLY handler lookup, and the
 * Settings.Secure "assistant" fallback.
 */
public class MainActivity extends Activity {

    private static final int MIC_PERMISSION_REQUEST = 41;

    private TextView logView;
    private TextView statusView;
    private ScrollView scroll;
    private Button summonButton;
    private Button listenButton;
    private Button wakeLockToggle;
    private Button onDeviceToggle;
    private TextView wakeStatusView;
    private TextView lastHeardView;
    private Button fallbackToggle;
    private EditText fallbackX;
    private EditText fallbackY;
    private int nextRoute = 0;

    private final Handler poller = new Handler(Looper.getMainLooper());
    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            refreshFromPrefs();
            poller.postDelayed(this, 600L);
        }
    };

    private static final String[] ROUTE_NAMES = {
            "Route 1: ACTION_ASSIST",
            "Route 2: VOICE_ASSIST (literal action string)",
            "Route 3: ACTION_VOICE_COMMAND",
            "Route 4: ACTION_SEARCH_LONG_PRESS",
            "Route 5: ACTION_ASSIST -> assistant package",
            "Route 6: ACTION_VOICE_COMMAND -> assistant package",
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(11, 26, 60));
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top;
            int bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                top = insets.getInsets(WindowInsets.Type.statusBars()).top;
                bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            } else {
                // API 26-29: WindowInsets.Type does not exist yet
                // (Gemini hub review bug 1 — this used to crash).
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(pad, pad + top, pad, pad + bottom);
            return insets;
        });

        TextView title = new TextView(this);
        title.setText("Nick Summon Test v1.4 — assistant knock");
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        root.addView(title);

        statusView = new TextView(this);
        statusView.setTextColor(Color.rgb(255, 213, 128));
        statusView.setTextSize(20);
        statusView.setPadding(0, dp(8), 0, dp(4));
        root.addView(statusView);

        Button piece3 = new Button(this);
        piece3.setText("OPEN VOICE\n(open Muse + auto-tap voice button)");
        piece3.setTextSize(26);
        piece3.setBackgroundColor(Color.rgb(230, 126, 34));
        piece3.setTextColor(Color.WHITE);
        LinearLayout.LayoutParams p3 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(150));
        p3.topMargin = dp(8);
        p3.bottomMargin = dp(8);
        piece3.setLayoutParams(p3);
        piece3.setOnClickListener(v -> runPiece3());
        root.addView(piece3);

        TextView widgetHow = new TextView(this);
        widgetHow.setTextColor(Color.rgb(207, 216, 240));
        widgetHow.setTextSize(17);
        widgetHow.setPadding(0, dp(8), 0, dp(4));
        widgetHow.setText("Main route: the Talk to Nick widget.\n"
                + "Add it like any widget: long-press the home screen > "
                + "Widgets > Nick Summon Test > Talk to Nick. For the "
                + "lock screen, use Good Lock > LockStar and add the "
                + "same widget there (same as the Direct Remote voice "
                + "widget). No screen of this app appears.\n"
                + "Unlocked tap: proven chain — opens Muse, auto-taps "
                + "voice.\n"
                + "Locked tap (v1.4 experiment): knocks on Muse as "
                + "the default assistant instead of opening its app, "
                + "because an assistant sheet may show over the lock "
                + "screen. Honest unknown: whether it appears, "
                + "listens, or talks without unlock, or still demands "
                + "unlock. While locked, only an exact \"Start voice "
                + "call\" button may be tapped — never a fallback "
                + "guess-tap. If nothing opens voice locked, unlock "
                + "within 30 seconds and the proven chain finishes "
                + "by itself. The log below records everything.");
        root.addView(widgetHow);


        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button settings = new Button(this);
        settings.setText("Open Accessibility Settings");
        settings.setTextSize(16);
        settings.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        settings.setOnClickListener(v -> {
            log("Opening Accessibility Settings…");
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (Exception e) {
                log("Could not open Accessibility Settings: " + e.getMessage());
            }
        });
        row.addView(settings);

        fallbackToggle = new Button(this);
        fallbackToggle.setTextSize(16);
        fallbackToggle.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        fallbackToggle.setOnClickListener(v -> {
            boolean now = !SummonLog.prefs(this)
                    .getBoolean(SummonLog.KEY_FALLBACK_ON, true);
            SummonLog.prefs(this).edit()
                    .putBoolean(SummonLog.KEY_FALLBACK_ON, now).apply();
            updateFallbackUi();
            log("Fallback position tap is now " + (now ? "ON" : "OFF") + ".");
        });
        row.addView(fallbackToggle);
        root.addView(row);

        LinearLayout posRow = new LinearLayout(this);
        posRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView posLabel = new TextView(this);
        posLabel.setText("Fallback tap spot (% across, % down): ");
        posLabel.setTextColor(Color.WHITE);
        posLabel.setTextSize(16);
        posRow.addView(posLabel);
        fallbackX = percentField(SummonLog.KEY_FALLBACK_X, 92);
        fallbackY = percentField(SummonLog.KEY_FALLBACK_Y, 7);
        posRow.addView(fallbackX);
        posRow.addView(fallbackY);
        root.addView(posRow);

        TextView how = new TextView(this);
        how.setTextColor(Color.rgb(207, 216, 240));
        how.setTextSize(16);
        how.setPadding(0, dp(8), 0, dp(4));
        how.setText("How piece 3 works, plainly:\n"
                + "1. Turn the service on once: Settings > Accessibility > "
                + "Installed apps > Nick Summon Test > On. If Android says "
                + "\"Restricted setting\", go Settings > Apps > Nick Summon "
                + "Test > ⋮ (top right) > Allow restricted settings, then "
                + "try again.\n"
                + "2. Tap the orange button. It opens Muse (Route 5) and "
                + "arms the service for 10 seconds.\n"
                + "3. The service watches ONLY the Muse app, looks for the "
                + "voice-call button, taps it once, logs what it did below, "
                + "and switches itself back off. At every other time it "
                + "does nothing and sees nothing.\n"
                + "4. If it cannot find the button by name after 6 seconds, "
                + "it taps the fallback spot above once (top-right corner, "
                + "where the phone icon usually is) — turn that off with "
                + "the toggle if you don't want it.\n"
                + "Nothing is recorded or sent anywhere. The log stays on "
                + "this phone. Turn the service off any time in the same "
                + "Settings screen.");
        root.addView(how);

        TextView earsHeader = new TextView(this);
        earsHeader.setTextColor(Color.WHITE);
        earsHeader.setTextSize(19);
        earsHeader.setPadding(0, dp(14), 0, dp(2));
        earsHeader.setText("Optional ears (off unless you start them)");
        root.addView(earsHeader);

        wakeStatusView = new TextView(this);
        wakeStatusView.setTextColor(Color.rgb(140, 255, 170));
        wakeStatusView.setTextSize(24);
        wakeStatusView.setPadding(0, dp(8), 0, dp(2));
        root.addView(wakeStatusView);

        lastHeardView = new TextView(this);
        lastHeardView.setTextColor(Color.WHITE);
        lastHeardView.setTextSize(18);
        lastHeardView.setPadding(0, 0, 0, dp(4));
        root.addView(lastHeardView);

        listenButton = new Button(this);
        listenButton.setTextSize(26);
        listenButton.setTextColor(Color.WHITE);
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(150));
        lb.topMargin = dp(4);
        lb.bottomMargin = dp(8);
        listenButton.setLayoutParams(lb);
        listenButton.setOnClickListener(v -> toggleListening());
        root.addView(listenButton);

        LinearLayout earsRow = new LinearLayout(this);
        earsRow.setOrientation(LinearLayout.HORIZONTAL);
        wakeLockToggle = new Button(this);
        wakeLockToggle.setTextSize(15);
        wakeLockToggle.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        wakeLockToggle.setOnClickListener(v -> {
            boolean now = !SummonLog.prefs(this)
                    .getBoolean(SummonLog.KEY_WAKELOCK_ON, true);
            SummonLog.prefs(this).edit()
                    .putBoolean(SummonLog.KEY_WAKELOCK_ON, now).apply();
            updateEarsToggles();
            log("Ears wake lock is now " + (now ? "ON" : "OFF")
                    + " (takes effect next START LISTENING).");
        });
        earsRow.addView(wakeLockToggle);
        onDeviceToggle = new Button(this);
        onDeviceToggle.setTextSize(15);
        onDeviceToggle.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        onDeviceToggle.setOnClickListener(v -> {
            boolean now = !SummonLog.prefs(this)
                    .getBoolean(SummonLog.KEY_ONDEVICE_ON, true);
            SummonLog.prefs(this).edit()
                    .putBoolean(SummonLog.KEY_ONDEVICE_ON, now).apply();
            updateEarsToggles();
            log("Ears on-device preference is now " + (now ? "ON" : "OFF")
                    + " (takes effect next START LISTENING).");
        });
        earsRow.addView(onDeviceToggle);
        root.addView(earsRow);

        TextView earsHow = new TextView(this);
        earsHow.setTextColor(Color.rgb(207, 216, 240));
        earsHow.setTextSize(16);
        earsHow.setPadding(0, dp(8), 0, dp(4));
        earsHow.setText("Optional, and off by default. Louis tested these on 2026-12-25: the beeping was annoying and battery was a worry, so the widget above is the main route now. The ears stay for a plugged-in shelf phone that can live with them; they never start on their own.\n"
                + "How the ears work, plainly:\n"
                + "Tap START LISTENING and say \"Hey Nick\". The phone "
                + "listens in short sessions, restarted in a loop. When "
                + "it hears the words it does exactly what the orange "
                + "button does: opens Muse and auto-taps voice.\n"
                + "Honest limits: the gaps between sessions can miss a "
                + "\"Hey Nick\" — say it again. If the log says the "
                + "default engine is active, audio goes to Google's "
                + "speech service; the on-device engine (Android 12+, "
                + "if this phone offers it) keeps audio on the phone. "
                + "You may hear small beeps and see the mic dot. "
                + "Listening drains battery — keep a shelf phone "
                + "plugged in. After a trigger the ears pause during "
                + "the call and resume when it ends. Heard phrases go "
                + "in the log below, on this phone only. STOP any time "
                + "with the big button or the notification.");
        root.addView(earsHow);

        summonButton = new Button(this);
        summonButton.setTextSize(24);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(130));
        bp.topMargin = dp(10);
        bp.bottomMargin = dp(8);
        summonButton.setLayoutParams(bp);
        summonButton.setOnClickListener(v -> tryNextRoute());
        root.addView(summonButton);

        Button reset = new Button(this);
        reset.setText("Start over (back to Route 1, clear log)");
        reset.setTextSize(17);
        reset.setOnClickListener(v -> {
            nextRoute = 0;
            SummonLog.prefs(this).edit()
                    .putString(SummonLog.KEY_LOG, "")
                    .putInt(SummonLog.KEY_ROUTE, 0)
                    .apply();
            log("Log cleared. Back to Route 1.");
            logDeviceInfo();
            updateButton();
            refreshFromPrefs();
        });
        root.addView(reset);

        TextView logHeading = new TextView(this);
        logHeading.setText("LOG — newest at the bottom:");
        logHeading.setTextColor(Color.WHITE);
        logHeading.setTextSize(18);
        logHeading.setPadding(0, dp(14), 0, dp(4));
        root.addView(logHeading);

        logView = new TextView(this);
        logView.setTextColor(Color.rgb(190, 255, 200));
        logView.setTextSize(17);
        logView.setTextIsSelectable(true);
        root.addView(logView);

        // Whole page scrolls. Before v1.3.2 only the log area was
        // meant to scroll, but the buttons/text above filled the
        // screen and squeezed it to zero height — Louis could not
        // reach the log at all.
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(11, 26, 60));
        scroll.setFillViewport(true);
        scroll.addView(root);
        setContentView(scroll);

        SharedPreferences prefs = SummonLog.prefs(this);
        nextRoute = prefs.getInt(SummonLog.KEY_ROUTE, 0);
        log("App opened (v1.4).");
        logDeviceInfo();
        updateButton();
        updateFallbackUi();
        updateEarsToggles();
        refreshFromPrefs();
    }

    @Override
    protected void onResume() {
        super.onResume();
        SharedPreferences prefs = SummonLog.prefs(this);
        if (prefs.getBoolean(SummonLog.KEY_AWAITING_RETURN, false)) {
            prefs.edit().putBoolean(SummonLog.KEY_AWAITING_RETURN, false).apply();
            log("Back in test app. If Nick appeared, the last route worked.");
        }
        refreshFromPrefs();
        poller.post(poll);
    }

    @Override
    protected void onPause() {
        super.onPause();
        poller.removeCallbacks(poll);
        saveFallbackPosition();
    }

    private EditText percentField(String key, int defaultValue) {
        EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setTextColor(Color.WHITE);
        field.setTextSize(18);
        field.setText(String.valueOf(
                SummonLog.prefs(this).getInt(key, defaultValue)));
        field.setLayoutParams(new LinearLayout.LayoutParams(
                dp(64), LinearLayout.LayoutParams.WRAP_CONTENT));
        return field;
    }

    private void saveFallbackPosition() {
        int x = parsePct(fallbackX, 92);
        int y = parsePct(fallbackY, 7);
        SummonLog.prefs(this).edit()
                .putInt(SummonLog.KEY_FALLBACK_X, x)
                .putInt(SummonLog.KEY_FALLBACK_Y, y)
                .apply();
    }

    private int parsePct(EditText field, int fallback) {
        try {
            int value = Integer.parseInt(field.getText().toString().trim());
            return Math.max(1, Math.min(99, value));
        } catch (Exception e) {
            return fallback;
        }
    }

    private void updateFallbackUi() {
        boolean on = SummonLog.prefs(this)
                .getBoolean(SummonLog.KEY_FALLBACK_ON, true);
        fallbackToggle.setText("Fallback tap: " + (on ? "ON" : "OFF"));
    }

    private void refreshFromPrefs() {
        String saved = SummonLog.readLog(this);
        if (!saved.contentEquals(logView.getText())) {
            logView.setText(saved);
        }
        String status = SummonLog.getStatus(this);
        if (SummonLog.isArmed(this)) {
            long left = (SummonLog.armedUntil(this) - System.currentTimeMillis()) / 1000L;
            status = "Piece 3: ARMED (" + Math.max(0L, left) + "s left) — " + status;
        }
        if (!status.contentEquals(statusView.getText())) {
            statusView.setText(status);
        }
        String wake = SummonLog.getWakeStatus(this);
        if (!wake.contentEquals(wakeStatusView.getText())) {
            wakeStatusView.setText(wake);
        }
        String heard = "Last heard: \"" + SummonLog.getLastHeard(this) + "\"";
        if (!heard.contentEquals(lastHeardView.getText())) {
            lastHeardView.setText(heard);
        }
        boolean listening = SummonLog.isListening(this);
        String label = listening
                ? "STOP LISTENING"
                : "START LISTENING (optional ears)\nfor \"Hey Nick\"";
        if (!label.contentEquals(listenButton.getText())) {
            listenButton.setText(label);
            listenButton.setBackgroundColor(listening
                    ? Color.rgb(192, 57, 43) : Color.rgb(39, 174, 96));
        }
    }

    private void updateEarsToggles() {
        boolean wakeLock = SummonLog.prefs(this)
                .getBoolean(SummonLog.KEY_WAKELOCK_ON, true);
        wakeLockToggle.setText("Wake lock: " + (wakeLock ? "ON" : "OFF"));
        boolean onDevice = SummonLog.prefs(this)
                .getBoolean(SummonLog.KEY_ONDEVICE_ON, true);
        onDeviceToggle.setText("Prefer on-device: " + (onDevice ? "ON" : "OFF"));
    }

    private void toggleListening() {
        if (SummonLog.isListening(this)) {
            Intent stop = new Intent(this, WakeWordService.class)
                    .setAction(WakeWordService.ACTION_STOP);
            startService(stop);
            log("Ears: stop requested.");
            refreshFromPrefs();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            log("Ears need the microphone permission. Android will ask now — "
                    + "tap Allow (\"While using the app\" is fine; listening "
                    + "starts from this button).");
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[]{
                        Manifest.permission.RECORD_AUDIO,
                        Manifest.permission.POST_NOTIFICATIONS},
                        MIC_PERMISSION_REQUEST);
            } else {
                requestPermissions(new String[]{
                        Manifest.permission.RECORD_AUDIO},
                        MIC_PERMISSION_REQUEST);
            }
            return;
        }
        startListeningService();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != MIC_PERMISSION_REQUEST) return;
        boolean micGranted = false;
        for (int i = 0; i < permissions.length; i++) {
            if (Manifest.permission.RECORD_AUDIO.equals(permissions[i])
                    && grantResults[i] == PackageManager.PERMISSION_GRANTED) {
                micGranted = true;
            }
        }
        if (micGranted) {
            log("Microphone permission granted. Starting ears…");
            startListeningService();
        } else {
            log("Microphone permission NOT granted, so the ears cannot "
                    + "listen. To allow later: Settings > Apps > Nick "
                    + "Summon Test > Permissions > Microphone > Allow.");
            SummonLog.setWakeStatus(this,
                    "Ears: microphone permission needed — see log.");
        }
        refreshFromPrefs();
    }

    private void startListeningService() {
        if (!VoiceOpener.isTapServiceEnabled(this)) {
            log("Warning: piece 3 tap service is OFF. The ears will "
                    + "listen and log what they hear, but \"Hey Nick\" "
                    + "cannot open voice until the service is on "
                    + "(Settings > Accessibility > Installed apps).");
        }
        Intent start = new Intent(this, WakeWordService.class)
                .setAction(WakeWordService.ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(start);
            } else {
                startService(start);
            }
            log("Ears: start requested. Say \"Hey Nick\" and watch "
                    + "the status and log.");
        } catch (Exception e) {
            log("Ears: could not start service: "
                    + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        refreshFromPrefs();
    }

    private void runPiece3() {
        saveFallbackPosition();
        VoiceOpener.openVoice(this, "OPEN VOICE button");
        refreshFromPrefs();
    }

    private void updateButton() {
        if (nextRoute < ROUTE_NAMES.length) {
            summonButton.setText("Summon Nick\n(" + ROUTE_NAMES[nextRoute] + ")");
        } else {
            summonButton.setText("All routes tried\n(tap Start over to repeat)");
        }
    }

    private void tryNextRoute() {
        if (nextRoute >= ROUTE_NAMES.length) {
            log("All 6 routes already tried. Tap Start over to repeat.");
            return;
        }
        int route = nextRoute;
        nextRoute++;
        SummonLog.prefs(this).edit()
                .putInt(SummonLog.KEY_ROUTE, nextRoute)
                .putBoolean(SummonLog.KEY_AWAITING_RETURN, true)
                .apply();
        updateButton();

        log("--- " + ROUTE_NAMES[route] + " ---");
        Intent intent = buildIntent(route);
        if (intent == null) {
            log("SKIPPED: could not work out the default assistant package.");
            refreshFromPrefs();
            return;
        }
        log("Intent: " + intent.getAction()
                + (intent.getPackage() != null ? " package=" + intent.getPackage() : " (no package set)"));

        // MATCH_DEFAULT_ONLY (Gemini hub review bug 2): only report
        // handlers startActivity() could actually launch.
        PackageManager pm = getPackageManager();
        List<ResolveInfo> candidates = pm.queryIntentActivities(
                intent, PackageManager.MATCH_DEFAULT_ONLY);
        ResolveInfo handler = pm.resolveActivity(
                intent, PackageManager.MATCH_DEFAULT_ONLY);
        if (handler == null || handler.activityInfo == null) {
            log("Handler: NONE launchable found by Android ("
                    + candidates.size() + " candidates). This route has nobody to open.");
        } else {
            CharSequence label = handler.loadLabel(pm);
            log("Handler: " + label + " (" + handler.activityInfo.packageName
                    + "/" + handler.activityInfo.name + "), "
                    + candidates.size() + " launchable candidate(s).");
        }

        try {
            startActivity(intent);
            log("startActivity: handed to Android, no exception. Did Nick appear?");
        } catch (ActivityNotFoundException e) {
            log("FAILED ActivityNotFoundException: " + e.getMessage());
        } catch (SecurityException e) {
            log("FAILED SecurityException: " + e.getMessage());
        } catch (Exception e) {
            log("FAILED " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        refreshFromPrefs();
    }

    private Intent buildIntent(int route) {
        switch (route) {
            case 0:
                return new Intent(Intent.ACTION_ASSIST);
            case 1:
                // No public Intent.ACTION_VOICE_ASSIST constant exists;
                // this literal is the underlying action string (seen in
                // Chromium's GSAUtils as VOICE_SEARCH_INTENT_ACTION).
                return new Intent("android.intent.action.VOICE_ASSIST");
            case 2:
                return new Intent(Intent.ACTION_VOICE_COMMAND);
            case 3:
                return new Intent(Intent.ACTION_SEARCH_LONG_PRESS);
            case 4: {
                String pkg = VoiceOpener.defaultAssistantPackage(this);
                if (pkg == null) return null;
                return new Intent(Intent.ACTION_ASSIST).setPackage(pkg);
            }
            case 5: {
                String pkg = VoiceOpener.defaultAssistantPackage(this);
                if (pkg == null) return null;
                return new Intent(Intent.ACTION_VOICE_COMMAND).setPackage(pkg);
            }
            default:
                return null;
        }
    }

    private void logDeviceInfo() {
        log("Phone: " + Build.MANUFACTURER + " " + Build.MODEL
                + ", Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        String service = Settings.Secure.getString(
                getContentResolver(), "voice_interaction_service");
        log("Default assistant service: " + (TextUtils.isEmpty(service) ? "(none set)" : service));
        log("Default assistant package: " + VoiceOpener.defaultAssistantPackage(this));
        log("Piece 3 tap service: " + (VoiceOpener.isTapServiceEnabled(this) ? "ON" : "OFF")
                + " (Settings > Accessibility > Installed apps > Nick Summon Test)");
        log("Note: showSession() is assistant-only; not available to this app.");
        KeyguardManager keyguard = (KeyguardManager)
                getSystemService(Context.KEYGUARD_SERVICE);
        log("Keyguard locked right now: "
                + (keyguard != null && keyguard.isKeyguardLocked())
                + " (widget taps log their own lock state).");
        log("Ears: microphone permission "
                + (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED
                        ? "granted" : "NOT granted")
                + "; recognizer: "
                + WakeWordService.describeEngineAvailability(this)
                + "; listening now: " + SummonLog.isListening(this));
    }

    private void log(String message) {
        SummonLog.log(this, message);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
