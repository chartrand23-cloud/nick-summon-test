package com.louchart.nicksummon;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Nick Summon Test v1.0
 *
 * One question: can a normal third-party app summon the phone's
 * default assistant (Muse / Nick) the way holding the power
 * button does, ideally into voice mode?
 *
 * Each tap of the big button tries the NEXT standard assist
 * route, in order, and logs exactly what happened on screen.
 * One screenshot of the log settles which routes work.
 *
 * Routes (standard Android assist intents — no accessibility
 * tricks, no consent bypass; Louis summoning his own
 * assistant on his own phone):
 *   1. ACTION_ASSIST
 *   2. "android.intent.action.VOICE_ASSIST" (literal string;
 *      Intent has no public ACTION_VOICE_ASSIST constant)
 *   3. ACTION_VOICE_COMMAND
 *   4. ACTION_SEARCH_LONG_PRESS
 *   5. ACTION_ASSIST aimed at the default assistant's package
 *   6. ACTION_VOICE_COMMAND aimed at the default assistant's package
 *
 * VoiceInteractionService.showSession() is NOT tried: only the
 * currently selected assistant service itself may call it.
 * This app is not the assistant, so that route does not exist
 * for third-party apps. The log says so on startup.
 */
public class MainActivity extends Activity {

    private static final String PREFS = "nick_summon";
    private static final String KEY_LOG = "log";
    private static final String KEY_ROUTE = "route";

    private TextView logView;
    private ScrollView scroll;
    private Button summonButton;
    private int nextRoute = 0;
    private boolean firstResume = true;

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
            int top = insets.getInsets(WindowInsets.Type.statusBars()).top;
            int bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            v.setPadding(pad, pad + top, pad, pad + bottom);
            return insets;
        });

        TextView title = new TextView(this);
        title.setText("Nick Summon Test v1.0\nTap the big button. Each tap tries the next route.\nIf Nick pops up, that route works — note which one.");
        title.setTextColor(Color.WHITE);
        title.setTextSize(19);
        root.addView(title);

        summonButton = new Button(this);
        summonButton.setTextSize(34);
        summonButton.setMinHeight(dp(200));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(200));
        bp.topMargin = dp(16);
        bp.bottomMargin = dp(12);
        summonButton.setLayoutParams(bp);
        summonButton.setOnClickListener(v -> tryNextRoute());
        root.addView(summonButton);

        Button reset = new Button(this);
        reset.setText("Start over (back to Route 1, clear log)");
        reset.setTextSize(17);
        reset.setOnClickListener(v -> {
            nextRoute = 0;
            saveState("");
            logView.setText("");
            log("Log cleared. Back to Route 1.");
            logDeviceInfo();
            updateButton();
        });
        root.addView(reset);

        scroll = new ScrollView(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        sp.topMargin = dp(12);
        scroll.setLayoutParams(sp);
        logView = new TextView(this);
        logView.setTextColor(Color.rgb(190, 255, 200));
        logView.setTextSize(17);
        logView.setTextIsSelectable(true);
        scroll.addView(logView);
        root.addView(scroll);

        setContentView(root);

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        nextRoute = prefs.getInt(KEY_ROUTE, 0);
        String savedLog = prefs.getString(KEY_LOG, "");
        if (!TextUtils.isEmpty(savedLog)) {
            logView.setText(savedLog);
        }
        log("App opened.");
        logDeviceInfo();
        updateButton();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (firstResume) {
            firstResume = false;
        } else {
            log("Back in test app (onResume). If Nick appeared, the last route worked.");
        }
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
        saveState(logView.getText().toString());
        updateButton();

        log("--- " + ROUTE_NAMES[route] + " ---");
        Intent intent = buildIntent(route);
        if (intent == null) {
            log("SKIPPED: could not work out the default assistant package.");
            saveState(logView.getText().toString());
            return;
        }
        log("Intent: " + intent.getAction()
                + (intent.getPackage() != null ? " package=" + intent.getPackage() : " (no package set)"));

        ResolveInfo handler = getPackageManager().resolveActivity(intent, 0);
        if (handler == null || handler.activityInfo == null) {
            log("Handler: NONE found by Android. This route has nobody to open.");
        } else {
            CharSequence label = handler.loadLabel(getPackageManager());
            log("Handler: " + label + " (" + handler.activityInfo.packageName
                    + "/" + handler.activityInfo.name + ")");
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
        saveState(logView.getText().toString());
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
     * Read from the voice_interaction_service secure setting, which
     * names the selected assistant's VoiceInteractionService component.
     * RoleManager has no public API to list role holders
     * (getRoleHolders is not public), so there is no public fallback;
     * if the setting is empty, routes 5-6 report the skip honestly.
     */
    private String defaultAssistantPackage() {
        String service = Settings.Secure.getString(
                getContentResolver(), "voice_interaction_service");
        if (!TextUtils.isEmpty(service)) {
            ComponentName cn = ComponentName.unflattenFromString(service);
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
        log("Default assistant package (from voice_interaction_service): "
                + defaultAssistantPackage());
        log("Note: showSession() is assistant-only; not available to this app.");
    }

    private void log(String message) {
        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        logView.append(time + "  " + message + "\n");
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        saveState(logView.getText().toString());
    }

    private void saveState(String logText) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_LOG, logText)
                .putInt(KEY_ROUTE, nextRoute)
                .apply();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
