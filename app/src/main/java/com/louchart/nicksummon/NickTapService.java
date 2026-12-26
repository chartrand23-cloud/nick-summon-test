package com.louchart.nicksummon;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Piece 3: the "finger".
 *
 * An accessibility service Louis turns on himself in Settings.
 * It is restricted (in accessibility_service_config.xml) to
 * events from the Muse app only (com.facebook.aura), and even
 * then it does nothing unless a trigger (OPEN VOICE button,
 * ears, or the Talk to Nick widget) has ARMED it for a short
 * window (10s, or 30s from the widget so an unlock can come
 * first; it never taps while the keyguard is locked). While
 * armed it looks
 * for Muse's voice-call button in the window's node tree
 * (content description / text / view id), taps it once, logs
 * exactly what it found and tapped, and disarms. If no node
 * matches after several seconds of searching, it makes ONE
 * fallback tap at a configurable screen position (if Louis
 * left that toggle on), logs that it was a fallback, and
 * disarms. On timeout it disarms and logs that too.
 *
 * It never reads other apps, never types, never sends
 * anything anywhere. The log stays on the phone.
 */
public class NickTapService extends AccessibilityService {

    private static final long SEARCH_INTERVAL_MS = 700L;
    private static final long FALLBACK_AFTER_MS = 6000L;
    private static final int MAX_NODES = 2500;
    private static final int MAX_CANDIDATES_LOGGED = 30;

    /** Phrases that likely name the voice-call button, best first. */
    private static final String[][] MATCHES = {
            {"start voice call", "90"},
            {"voice call", "85"},
            {"start call", "80"},
            {"call nick", "80"},
            {"talk to nick", "75"},
            {"voice chat", "70"},
            {"voice mode", "65"},
            {"phone call", "60"},
            {"call", "40"},
            {"microphone", "35"},
            {"mic", "30"},
            {"voice", "25"},
            {"talk", "20"},
    };

    /** Labels that must never be tapped by this test. */
    private static final String[] EXCLUDE = {
            "end call", "hang up", "mute", "unmute", "speaker",
            "video", "camera", "send", "dictat", "keyboard",
            "voice input", "voice typing", "record", "attach",
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private long lastSearchAt = 0L;
    private long armedSeenAt = 0L;
    private boolean candidatesLogged = false;
    private boolean acted = false;
    private boolean lockedLogged = false;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        SummonLog.log(this, "Piece 3 service connected (accessibility ON). "
                + "It only watches Muse, and only taps while armed.");
        SummonLog.setStatus(this, "Piece 3: service ON, not armed.");
    }

    @Override
    public void onInterrupt() {
        SummonLog.log(this, "Piece 3 service interrupted by Android.");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        CharSequence pkg = event.getPackageName();
        if (pkg == null || !SummonLog.MUSE_PACKAGE.contentEquals(pkg)) return;

        long now = System.currentTimeMillis();
        long until = SummonLog.armedUntil(this);
        if (until == 0L) return; // not armed: do nothing, ever
        if (now > until) {
            SummonLog.disarm(this);
            SummonLog.setStatus(this, "Piece 3: TIMED OUT — no voice button tapped.");
            SummonLog.log(this, "Piece 3 TIMED OUT: arm window passed, disarmed, nothing tapped.");
            resetSession();
            return;
        }
        if (acted) return;
        // Widget taps can arm us while the phone is locked. Never
        // search or tap behind/over the lock screen: wait (still
        // armed) until Louis unlocks, then the normal search runs
        // and its fallback timer starts from the unlock, not from
        // behind the keyguard.
        KeyguardManager keyguard = (KeyguardManager)
                getSystemService(Context.KEYGUARD_SERVICE);
        if (keyguard != null && keyguard.isKeyguardLocked()) {
            if (!lockedLogged) {
                lockedLogged = true;
                SummonLog.setStatus(this,
                        "Piece 3: ARMED, waiting for unlock…");
                SummonLog.log(this, "Piece 3: Muse event seen but keyguard "
                        + "is locked. Waiting for unlock; nothing tapped.");
            }
            return;
        }
        if (armedSeenAt == 0L) {
            armedSeenAt = now;
            SummonLog.setStatus(this, "Piece 3: WAITING — Muse is open, looking for the voice button…");
            SummonLog.log(this, "Piece 3: Muse window seen while armed. Searching for voice button…");
            scheduleTimeoutCheck(until);
        }
        if (now - lastSearchAt < SEARCH_INTERVAL_MS) return;
        lastSearchAt = now;
        searchAndMaybeTap(now);
    }

    private void scheduleTimeoutCheck(final long until) {
        long delay = Math.max(0L, until - System.currentTimeMillis()) + 250L;
        handler.postDelayed(() -> {
            if (acted) return;
            if (SummonLog.armedUntil(this) == until
                    && System.currentTimeMillis() > until) {
                SummonLog.disarm(this);
                SummonLog.setStatus(this, "Piece 3: TIMED OUT — no voice button tapped.");
                SummonLog.log(this, "Piece 3 TIMED OUT: arm window passed, disarmed, nothing tapped.");
                resetSession();
            }
        }, delay);
    }

    private void resetSession() {
        armedSeenAt = 0L;
        candidatesLogged = false;
        acted = false;
        lastSearchAt = 0L;
        lockedLogged = false;
    }

    private void searchAndMaybeTap(long now) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            SummonLog.log(this, "Piece 3: Muse window has no readable node tree yet.");
            maybeFallback(now, "no node tree");
            return;
        }
        CharSequence rootPkg = root.getPackageName();
        if (rootPkg == null || !SummonLog.MUSE_PACKAGE.contentEquals(rootPkg)) {
            return; // some other window is in front; wait
        }

        List<AccessibilityNodeInfo> nodes = new ArrayList<>();
        collect(root, nodes);

        AccessibilityNodeInfo best = null;
        int bestScore = 0;
        String bestWhy = "";
        List<String> candidates = new ArrayList<>();

        for (AccessibilityNodeInfo node : nodes) {
            if (!node.isVisibleToUser()) continue;
            String desc = textOf(node.getContentDescription());
            String text = textOf(node.getText());
            String viewId = textOf(node.getViewIdResourceName());
            String haystack = (desc + " | " + text + " | " + viewId)
                    .toLowerCase(Locale.US);
            boolean clickable = node.isClickable() || hasClickableAncestor(node);

            if (clickable && (!desc.isEmpty() || !text.isEmpty())) {
                Rect b = new Rect();
                node.getBoundsInScreen(b);
                candidates.add("\"" + (desc.isEmpty() ? text : desc) + "\" at " + b);
            }

            if (containsAny(haystack, EXCLUDE)) continue;
            for (String[] match : MATCHES) {
                if (haystack.contains(match[0])) {
                    int score = Integer.parseInt(match[1]) + (clickable ? 10 : 0);
                    if (score > bestScore) {
                        bestScore = score;
                        best = node;
                        bestWhy = "matched \"" + match[0] + "\" in desc=\"" + desc
                                + "\" text=\"" + text + "\" id=\"" + viewId
                                + "\" clickable=" + clickable;
                    }
                    break;
                }
            }
        }

        if (!candidatesLogged && !candidates.isEmpty()) {
            candidatesLogged = true;
            StringBuilder sb = new StringBuilder("Piece 3: clickable things in Muse window (first look):");
            int shown = Math.min(candidates.size(), MAX_CANDIDATES_LOGGED);
            for (int i = 0; i < shown; i++) {
                sb.append("\n  • ").append(candidates.get(i));
            }
            if (candidates.size() > shown) {
                sb.append("\n  • …and ").append(candidates.size() - shown).append(" more");
            }
            SummonLog.log(this, sb.toString());
        }

        if (best != null && bestScore >= 45) {
            Rect bounds = new Rect();
            best.getBoundsInScreen(bounds);
            SummonLog.log(this, "Piece 3: voice button candidate " + bestWhy
                    + " bounds=" + bounds + " score=" + bestScore);
            tapNode(best, bounds);
            return;
        }

        SummonLog.log(this, "Piece 3: no voice-button match yet ("
                + nodes.size() + " nodes, " + candidates.size() + " clickable).");
        maybeFallback(now, "no node matched");
    }

    private void tapNode(AccessibilityNodeInfo node, Rect bounds) {
        acted = true;
        AccessibilityNodeInfo target = node;
        while (target != null && !target.isClickable()) {
            target = target.getParent();
        }
        boolean clicked = false;
        String method;
        if (target != null) {
            clicked = target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            method = "ACTION_CLICK on node";
        } else {
            method = "no clickable ancestor";
        }
        if (clicked) {
            finishTap("Piece 3 TAPPED via " + method + " at " + bounds
                    + ". Voice call should be starting.");
        } else {
            SummonLog.log(this, "Piece 3: " + method + " returned false; "
                    + "trying a gesture tap at the button's centre.");
            gestureTap(bounds.centerX(), bounds.centerY(),
                    "gesture tap on matched button centre " + bounds);
        }
    }

    private void maybeFallback(long now, String reason) {
        if (acted) return;
        if (armedSeenAt == 0L || now - armedSeenAt < FALLBACK_AFTER_MS) return;
        boolean fallbackOn = SummonLog.prefs(this)
                .getBoolean(SummonLog.KEY_FALLBACK_ON, true);
        if (!fallbackOn) {
            SummonLog.log(this, "Piece 3: fallback tap is OFF, still waiting ("
                    + reason + ").");
            return;
        }
        int xPct = clampPct(SummonLog.prefs(this)
                .getInt(SummonLog.KEY_FALLBACK_X, 92));
        int yPct = clampPct(SummonLog.prefs(this)
                .getInt(SummonLog.KEY_FALLBACK_Y, 7));
        int width = getResources().getDisplayMetrics().widthPixels;
        int height = getResources().getDisplayMetrics().heightPixels;
        int x = width * xPct / 100;
        int y = height * yPct / 100;
        acted = true;
        SummonLog.log(this, "Piece 3 FALLBACK: node search failed (" + reason
                + ") after " + (FALLBACK_AFTER_MS / 1000)
                + "s; one tap at " + xPct + "%," + yPct + "% = (" + x + "," + y + ").");
        gestureTap(x, y, "fallback position tap");
    }

    private void gestureTap(int x, int y, String what) {
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 60))
                .build();
        boolean dispatched = dispatchGesture(gesture,
                new GestureResultCallback() {
                    @Override
                    public void onCompleted(GestureDescription gestureDescription) {
                        finishTap("Piece 3 TAPPED via " + what + " at (" + x + "," + y
                                + "). Voice call should be starting.");
                    }

                    @Override
                    public void onCancelled(GestureDescription gestureDescription) {
                        SummonLog.disarm(NickTapService.this);
                        SummonLog.setStatus(NickTapService.this,
                                "Piece 3: tap gesture was CANCELLED by Android.");
                        SummonLog.log(NickTapService.this,
                                "Piece 3: gesture tap cancelled by Android. Disarmed.");
                        resetSession();
                    }
                }, handler);
        if (!dispatched) {
            SummonLog.disarm(this);
            SummonLog.setStatus(this, "Piece 3: Android refused the tap gesture.");
            SummonLog.log(this, "Piece 3: dispatchGesture returned false. Disarmed.");
            resetSession();
        }
    }

    private void finishTap(String message) {
        SummonLog.disarm(this);
        SummonLog.setStatus(this, "Piece 3: TAPPED — check if Nick is talking.");
        SummonLog.log(this, message + " Disarmed.");
        resetSession();
    }

    private void collect(AccessibilityNodeInfo node, List<AccessibilityNodeInfo> out) {
        if (node == null || out.size() >= MAX_NODES) return;
        out.add(node);
        for (int i = 0; i < node.getChildCount(); i++) {
            collect(node.getChild(i), out);
            if (out.size() >= MAX_NODES) return;
        }
    }

    private boolean hasClickableAncestor(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo parent = node.getParent();
        int depth = 0;
        while (parent != null && depth < 6) {
            if (parent.isClickable()) return true;
            parent = parent.getParent();
            depth++;
        }
        return false;
    }

    private boolean containsAny(String haystack, String[] needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) return true;
        }
        return false;
    }

    private String textOf(CharSequence value) {
        return value == null ? "" : value.toString().trim();
    }

    private int clampPct(int value) {
        return Math.max(1, Math.min(99, value));
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        SummonLog.log(this, "Piece 3 service turned OFF.");
        SummonLog.setStatus(this, "Piece 3: service OFF.");
        return super.onUnbind(intent);
    }

}
