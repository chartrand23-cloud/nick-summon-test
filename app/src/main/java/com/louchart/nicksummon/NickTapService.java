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
import android.view.accessibility.AccessibilityWindowInfo;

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
 * window (10s, or 30s from the widget). While
 * armed it looks
 * for Muse's voice-call button in the window's node tree
 * (content description / text / view id), taps it once, logs
 * exactly what it found and tapped, and disarms. If no node
 * matches after several seconds of searching, it makes ONE
 * fallback tap at a configurable screen position (if Louis
 * left that toggle on), logs that it was a fallback, and
 * disarms. On timeout it disarms and logs that too.
 *
 * v1.4 locked assistant experiment: while the keyguard is
 * locked it may search Muse's window (e.g. an assistant
 * session sheet) and ACTION_CLICK only an exact, clickable
 * "Start voice call" node. It NEVER makes a fallback/gesture
 * tap while locked, and logs the clickable candidates it can
 * see while locked so we learn what the sheet exposes. If
 * still locked with nothing tapped ~10s after the knock, it
 * logs that once and stays armed; if Louis then unlocks
 * inside the window, it fires proven Route 5 once (no loop)
 * and the normal unlocked search/fallback rules apply, with
 * the fallback timer starting at unlock.
 *
 * It never reads other apps, never types, never sends
 * anything anywhere. The log stays on the phone.
 */
public class NickTapService extends AccessibilityService {

    private static final long SEARCH_INTERVAL_MS = 700L;
    private static final long FALLBACK_AFTER_MS = 6000L;
    private static final long LOCKED_NO_TAP_LOG_AFTER_MS = 10_000L;
    private static final long POLL_ARMED_MS = 500L;
    private static final long POLL_IDLE_MS = 2000L;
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
    // v1.4 locked-session state, reset for each new arm window.
    private long sessionArmUntil = 0L;
    private boolean wasLockedDuringArm = false;
    private boolean lockedCandidatesLogged = false;
    private boolean lockedNoMatchLogged = false;
    private boolean lockedNoTapLogged = false;
    private boolean lockedClickFailed = false;
    private boolean lockedListeningLogged = false;
    private boolean lockedRootLogged = false;
    private boolean polling = false;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            long delay = handleArmedState(System.currentTimeMillis(), false)
                    ? POLL_ARMED_MS : POLL_IDLE_MS;
            handler.postDelayed(this, delay);
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        SummonLog.log(this, "Piece 3 service connected (accessibility ON). "
                + "It only watches Muse, and only taps while armed.");
        SummonLog.setStatus(this, "Piece 3: service ON, not armed.");
        startPolling();
    }

    private void startPolling() {
        if (polling) return;
        polling = true;
        handler.postDelayed(poll, POLL_IDLE_MS);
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
        startPolling();
        handleArmedState(System.currentTimeMillis(), true);
    }

    /**
     * Central armed-state machine, driven by Muse accessibility
     * events and by a light poll (the poll is what notices the
     * 10s locked no-tap point, an unlock with no Muse event,
     * and timeout when no event ever arrives).
     * Returns true while armed (poll faster).
     */
    private boolean handleArmedState(long now, boolean fromEvent) {
        long until = SummonLog.armedUntil(this);
        if (until == 0L) return false; // not armed: do nothing, ever
        if (until != sessionArmUntil) {
            // New arm window (or first sight of one): fresh session.
            sessionArmUntil = until;
            resetSession();
            sessionArmUntil = until;
        }
        if (now > until) {
            if (!acted) {
                SummonLog.disarm(this);
                SummonLog.setStatus(this, "Piece 3: TIMED OUT — no voice button tapped.");
                SummonLog.log(this, "Piece 3 TIMED OUT: arm window passed, disarmed, nothing tapped.");
            }
            resetSession();
            return false;
        }
        if (acted) return true;

        KeyguardManager keyguard = (KeyguardManager)
                getSystemService(Context.KEYGUARD_SERVICE);
        boolean locked = keyguard != null && keyguard.isKeyguardLocked();
        boolean assistantMode = SummonLog.ARM_MODE_ASSISTANT_LOCKED
                .equals(SummonLog.armMode(this));

        if (locked) {
            wasLockedDuringArm = true;
            if (!lockedLogged) {
                lockedLogged = true;
                SummonLog.setStatus(this, assistantMode
                        ? "Piece 3: ARMED, assistant knock sent, phone locked…"
                        : "Piece 3: ARMED, waiting for unlock…");
                SummonLog.log(this, assistantMode
                        ? "Piece 3: phone locked, assistant-session mode. "
                                + "Searching Muse's window over the lock "
                                + "screen; only an exact \"Start voice "
                                + "call\" ACTION_CLICK is allowed, never "
                                + "a fallback gesture."
                        : "Piece 3: Muse event seen but keyguard "
                                + "is locked. Waiting for unlock; nothing tapped.");
            }
            long startedAt = SummonLog.armStartedAt(this);
            if (assistantMode && !lockedNoTapLogged && startedAt > 0L
                    && now - startedAt >= LOCKED_NO_TAP_LOG_AFTER_MS) {
                lockedNoTapLogged = true;
                SummonLog.log(this, "Piece 3: assistant route did not open "
                        + "voice over the lock screen within "
                        + (LOCKED_NO_TAP_LOG_AFTER_MS / 1000L)
                        + "s (still locked, nothing tapped). Staying "
                        + "armed: unlock inside the window and Route 5 "
                        + "fires once so the proven chain completes.");
                SummonLog.setStatus(this,
                        "Piece 3: no voice over lock screen yet — unlock to finish, or wait for timeout.");
            }
            if (assistantMode && !lockedClickFailed
                    && now - lastSearchAt >= SEARCH_INTERVAL_MS) {
                lastSearchAt = now;
                searchAndMaybeTap(now, true);
            }
            return true;
        }

        // Unlocked.
        if (wasLockedDuringArm && assistantMode
                && !SummonLog.isRoute5RefireDone(this)) {
            SummonLog.setRoute5RefireDone(this);
            // Fallback timer and candidate log restart from the
            // unlocked Muse window, not the locked sheet.
            armedSeenAt = 0L;
            candidatesLogged = false;
            lastSearchAt = 0L;
            VoiceOpener.refireRoute5(this, "unlock after assistant knock");
        }
        if (armedSeenAt == 0L) {
            // Only start the unlocked search clock once Muse's
            // window is actually in front (event) or visible to
            // the poll; otherwise fallback could fire blind.
            if (!fromEvent && findMuseRoot(false) == null) return true;
            armedSeenAt = now;
            SummonLog.setStatus(this, "Piece 3: WAITING — Muse is open, looking for the voice button…");
            SummonLog.log(this, "Piece 3: Muse window seen while armed. Searching for voice button…");
            scheduleTimeoutCheck(until);
        }
        if (now - lastSearchAt < SEARCH_INTERVAL_MS) return true;
        lastSearchAt = now;
        searchAndMaybeTap(now, false);
        return true;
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
        sessionArmUntil = 0L;
        wasLockedDuringArm = false;
        lockedCandidatesLogged = false;
        lockedNoMatchLogged = false;
        lockedNoTapLogged = false;
        lockedClickFailed = false;
        lockedListeningLogged = false;
        lockedRootLogged = false;
    }

    /**
     * Muse's window root, preferring the interactive-windows
     * list (an assistant sheet may not be the "active" window
     * over the keyguard), falling back to the active window.
     * Null if no Muse window is visible. Never returns another
     * app's root for searching.
     */
    private AccessibilityNodeInfo findMuseRoot(boolean locked) {
        // Unlocked: active window only (proven behaviour; never
        // tap a Muse window that is not in front). Locked: the
        // assistant sheet may not be "active" over the keyguard,
        // so also scan the interactive-windows list.
        if (locked) try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo window : windows) {
                    if (window == null) continue;
                    AccessibilityNodeInfo root = window.getRoot();
                    if (root == null) continue;
                    CharSequence pkg = root.getPackageName();
                    if (pkg != null && SummonLog.MUSE_PACKAGE.contentEquals(pkg)) {
                        return root;
                    }
                }
            }
        } catch (Exception ignored) {
            // Fall through to the active window.
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        CharSequence pkg = root.getPackageName();
        return (pkg != null && SummonLog.MUSE_PACKAGE.contentEquals(pkg))
                ? root : null;
    }

    private String activeWindowPackage() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || root.getPackageName() == null) return "(none)";
        return root.getPackageName().toString();
    }

    private void searchAndMaybeTap(long now, boolean locked) {
        AccessibilityNodeInfo root = findMuseRoot(locked);
        if (root == null) {
            if (locked) {
                if (!lockedRootLogged) {
                    lockedRootLogged = true;
                    SummonLog.log(this, "Piece 3 (locked): no Muse window "
                            + "visible over the lock screen yet; active "
                            + "window package is " + activeWindowPackage()
                            + ". Nothing tapped.");
                }
            } else {
                SummonLog.log(this, "Piece 3: Muse window has no readable node tree yet.");
                maybeFallback(now, "no node tree");
            }
            return;
        }

        List<AccessibilityNodeInfo> nodes = new ArrayList<>();
        collect(root, nodes);

        AccessibilityNodeInfo best = null;
        int bestScore = 0;
        String bestWhy = "";
        String bestPhrase = "";
        boolean bestClickable = false;
        List<String> candidates = new ArrayList<>();
        boolean looksListening = false;

        for (AccessibilityNodeInfo node : nodes) {
            if (!node.isVisibleToUser()) continue;
            String desc = textOf(node.getContentDescription());
            String text = textOf(node.getText());
            String viewId = textOf(node.getViewIdResourceName());
            String haystack = (desc + " | " + text + " | " + viewId)
                    .toLowerCase(Locale.US);
            boolean clickable = node.isClickable() || hasClickableAncestor(node);

            if (haystack.contains("listening") || haystack.contains("speak now")
                    || haystack.contains("ask nick") || haystack.contains("ask muse")
                    || haystack.contains("tap to talk")) {
                looksListening = true;
            }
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
                        bestPhrase = match[0];
                        bestClickable = clickable;
                        bestWhy = "matched \"" + match[0] + "\" in desc=\"" + desc
                                + "\" text=\"" + text + "\" id=\"" + viewId
                                + "\" clickable=" + clickable;
                    }
                    break;
                }
            }
        }

        boolean firstLook = locked ? !lockedCandidatesLogged : !candidatesLogged;
        if (firstLook && !candidates.isEmpty()) {
            if (locked) lockedCandidatesLogged = true; else candidatesLogged = true;
            StringBuilder sb = new StringBuilder(locked
                    ? "Piece 3 (locked): clickable things in Muse window over lock screen (first look):"
                    : "Piece 3: clickable things in Muse window (first look):");
            int shown = Math.min(candidates.size(), MAX_CANDIDATES_LOGGED);
            for (int i = 0; i < shown; i++) {
                sb.append("\n  • ").append(candidates.get(i));
            }
            if (candidates.size() > shown) {
                sb.append("\n  • …and ").append(candidates.size() - shown).append(" more");
            }
            SummonLog.log(this, sb.toString());
        }
        if (locked && looksListening && !lockedListeningLogged) {
            lockedListeningLogged = true;
            SummonLog.log(this, "Piece 3 (locked): Muse sheet labels suggest "
                    + "it may already be listening/ready to talk over the "
                    + "lock screen (no button tap needed for that). "
                    + "Logged only; nothing tapped for this.");
        }

        if (locked) {
            // Locked rule: exact phrase, clickable, ACTION_CLICK
            // only. No gesture, no fallback, no weaker matches.
            if (best != null && "start voice call".equals(bestPhrase)
                    && bestClickable && bestScore >= 100) {
                Rect bounds = new Rect();
                best.getBoundsInScreen(bounds);
                SummonLog.log(this, "Piece 3 (locked): exact voice button "
                        + "candidate " + bestWhy + " bounds=" + bounds
                        + " score=" + bestScore
                        + ". Trying ACTION_CLICK over the lock screen.");
                tapNodeLocked(best, bounds);
            } else if (!lockedNoMatchLogged) {
                lockedNoMatchLogged = true;
                SummonLog.log(this, "Piece 3 (locked): no exact clickable "
                        + "\"Start voice call\" node yet (" + nodes.size()
                        + " nodes, " + candidates.size() + " clickable"
                        + (best == null ? "" : ", best weaker match score="
                                + bestScore + " phrase=\"" + bestPhrase + "\"")
                        + "). Nothing tapped while locked; still watching.");
            }
            return;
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

    /** Locked tap: ACTION_CLICK on the exact node only. */
    private void tapNodeLocked(AccessibilityNodeInfo node, Rect bounds) {
        AccessibilityNodeInfo target = node;
        while (target != null && !target.isClickable()) {
            target = target.getParent();
        }
        boolean clicked = target != null
                && target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        if (clicked) {
            acted = true;
            finishTap("Piece 3 TAPPED via ACTION_CLICK on exact node at "
                    + bounds + " WHILE LOCKED. Voice call should be "
                    + "starting over the lock screen.");
        } else {
            lockedClickFailed = true;
            SummonLog.log(this, "Piece 3 (locked): ACTION_CLICK on exact "
                    + "node returned false. No gesture/fallback while "
                    + "locked; staying armed so an unlock can finish "
                    + "the chain via Route 5.");
            SummonLog.setStatus(this,
                    "Piece 3: locked tap refused — unlock to finish, or wait for timeout.");
        }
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
        handler.removeCallbacks(poll);
        polling = false;
        SummonLog.log(this, "Piece 3 service turned OFF.");
        SummonLog.setStatus(this, "Piece 3: service OFF.");
        return super.onUnbind(intent);
    }

}
