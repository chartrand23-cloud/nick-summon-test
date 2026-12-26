package com.louchart.nicksummon;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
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
 * Nick Summon Test v1.1
 *
 * v1.0 proved (Louis's Galaxy, 2026-12-25): Route 5
 * (ACTION_ASSIST aimed at the default assistant package,
 * com.facebook.aura) opens Muse directly with no picker,
 * but lands in the app, not in a live voice call.
 *
 * v1.1 adds "piece 3", the finger: one tap on the orange
 * button arms NickTapService for 10 seconds and fires
 * Route 5. The service (which Louis enables himself in
 * Accessibility Settings, restricted to Muse events only)
 * finds Muse's voice-call button and taps it once, logging
 * exactly what it found and did. Goal: voice call starts
 * with no further touch — the last piece before a wake-word
 * shelf phone that needs no hands.
 *
 * The six-route test from v1.0 is unchanged below the piece 3
 * controls. Gemini's hub review fixes are in: insets guarded
 * for API 30+, MATCH_DEFAULT_ONLY handler lookup, and the
 * Settings.Secure "assistant" fallback.
 */
public class MainActivity extends Activity {

    private static final long ARM_WINDOW_MS = 10_000L;

    private TextView logView;
    private TextView statusView;
    private ScrollView scroll;
    private Button summonButton;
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
        title.setText("Nick Summon Test v1.1 — piece 3: the finger");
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

        scroll = new ScrollView(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        sp.topMargin = dp(10);
        scroll.setLayoutParams(sp);
        logView = new TextView(this);
        logView.setTextColor(Color.rgb(190, 255, 200));
        logView.setTextSize(17);
        logView.setTextIsSelectable(true);
        scroll.addView(logView);
        root.addView(scroll);

        setContentView(root);

        SharedPreferences prefs = SummonLog.prefs(this);
        nextRoute = prefs.getInt(SummonLog.KEY_ROUTE, 0);
        log("App opened (v1.1).");
        logDeviceInfo();
        updateButton();
        updateFallbackUi();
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
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        }
        String status = SummonLog.getStatus(this);
        if (SummonLog.isArmed(this)) {
            long left = (SummonLog.armedUntil(this) - System.currentTimeMillis()) / 1000L;
            status = "Piece 3: ARMED (" + Math.max(0L, left) + "s left) — " + status;
        }
        if (!status.contentEquals(statusView.getText())) {
            statusView.setText(status);
        }
    }

    /** Is NickTapService switched on in Accessibility Settings? */
    private boolean isTapServiceEnabled() {
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(enabled)) return false;
        ComponentName mine = new ComponentName(this, NickTapService.class);
        for (String part : enabled.split(":")) {
            ComponentName cn = ComponentName.unflattenFromString(part);
            if (mine.equals(cn)) return true;
        }
        return false;
    }

    private void runPiece3() {
        saveFallbackPosition();
        if (!isTapServiceEnabled()) {
            SummonLog.setStatus(this,
                    "Piece 3: service is OFF — turn it on in Accessibility Settings first.");
            log("Piece 3: tap service is OFF. Turn it on: Settings > Accessibility "
                    + "> Installed apps > Nick Summon Test. (Button above opens Settings.)");
            refreshFromPrefs();
            return;
        }
        String pkg = defaultAssistantPackage();
        if (pkg == null) {
            log("Piece 3: could not work out the default assistant package. "
                    + "Is Muse set as the default assistant?");
            refreshFromPrefs();
            return;
        }
        SummonLog.arm(this, System.currentTimeMillis() + ARM_WINDOW_MS);
        SummonLog.setStatus(this, "Piece 3: ARMED — opening Muse…");
        SummonLog.prefs(this).edit()
                .putBoolean(SummonLog.KEY_AWAITING_RETURN, true).apply();
        log("--- Piece 3 test ---");
        log("Armed for 10s. Firing Route 5 (ACTION_ASSIST -> " + pkg + ").");
        Intent intent = new Intent(Intent.ACTION_ASSIST).setPackage(pkg);
        try {
            startActivity(intent);
            log("Muse opening. Service is watching for the voice button…");
        } catch (ActivityNotFoundException e) {
            SummonLog.disarm(this);
            SummonLog.setStatus(this, "Piece 3: Muse did not open.");
            log("FAILED ActivityNotFoundException: " + e.getMessage() + " Disarmed.");
        } catch (SecurityException e) {
            SummonLog.disarm(this);
            SummonLog.setStatus(this, "Piece 3: Muse did not open.");
            log("FAILED SecurityException: " + e.getMessage() + " Disarmed.");
        }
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
                String pkg = defaultAssistantPackage();
                if (pkg == null) return null;
                return new Intent(Intent.ACTION_ASSIST).setPackage(pkg);
            }
            case 5: {
                String pkg = defaultAssistantPackage();
                if (pkg == null) return null;
                return new Intent(Intent.ACTION_VOICE_COMMAND).setPackage(pkg);
            }
            default:
                return null;
        }
    }

    /**
     * Package of the currently selected assistant, or null.
     *
     * Primary: voice_interaction_service (the selected assistant's
     * VoiceInteractionService component). Fallback (Gemini hub
     * review bug 3): the older "assistant" secure setting, which
     * names the assistant component directly and can be set even
     * when voice_interaction_service is empty.
     */
    private String defaultAssistantPackage() {
        String pkg = packageFromSetting("voice_interaction_service");
        if (pkg != null) return pkg;
        return packageFromSetting("assistant");
    }

    private String packageFromSetting(String key) {
        String value = Settings.Secure.getString(getContentResolver(), key);
        if (!TextUtils.isEmpty(value)) {
            ComponentName cn = ComponentName.unflattenFromString(value);
            if (cn != null) return cn.getPackageName();
        }
        return null;
    }

    private void logDeviceInfo() {
        log("Phone: " + Build.MANUFACTURER + " " + Build.MODEL
                + ", Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        String service = Settings.Secure.getString(
                getContentResolver(), "voice_interaction_service");
        log("Default assistant service: " + (TextUtils.isEmpty(service) ? "(none set)" : service));
        log("Default assistant package: " + defaultAssistantPackage());
        log("Piece 3 tap service: " + (isTapServiceEnabled() ? "ON" : "OFF")
                + " (Settings > Accessibility > Installed apps > Nick Summon Test)");
        log("Note: showSession() is assistant-only; not available to this app.");
    }

    private void log(String message) {
        SummonLog.log(this, message);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
