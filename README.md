# Nick Summon Test

Tiny test app for Louis's hands-free Nick project: can a normal
app summon the phone's default assistant (Muse / Nick) and get
all the way into a live voice call with no hands?

Signing: from v1.3.1 every build uses the fixed committed test
key (`nick-test.keystore`, test-only, never a store key) so new
builds install over old ones. Builds before that each had a
fresh runner debug key, forcing an uninstall every time.

## v1.0 result (Galaxy S25 FE, 2026-12-25)

Route 5 — `ACTION_ASSIST` aimed at the default assistant package
(`com.facebook.aura`) — opens Muse directly, no picker. But it
lands in the app, not in voice mode. The voice routes go to
Google or nobody.

## v1.1 — piece 3, the finger — PROVEN

Louis confirmed on his Galaxy S25 FE on 2026-12-25 evening:
tapping OPEN VOICE opened Muse, the accessibility service
auto-tapped the voice button, and the live voice call started
with no further touch.

One tap on the orange **OPEN VOICE** button:

1. Arms `NickTapService` (an accessibility service Louis enables
   himself in Settings > Accessibility > Installed apps) for
   10 seconds.
2. Fires Route 5 so Muse opens.
3. The service — restricted to Muse events only
   (`packageNames="com.facebook.aura"` in
   `res/xml/accessibility_service_config.xml`) — searches Muse's
   window for the voice-call button by content description /
   text / view id, taps it once, logs exactly what it found and
   tapped, and disarms.
4. If no node matches after 6 seconds, one fallback tap at a
   configurable screen position (default 92% across, 7% down —
   top-right, where the phone icon usually is), if the toggle is
   on. Logged as a fallback.
5. On timeout (10 s) it disarms and logs that. It never taps
   outside the armed window and never looks at other apps.

The first armed look also logs the clickable things in Muse's
window, so one screenshot shows what the voice button is
actually called on this Muse version.

Also fixed from Gemini's hub review of v1.0: API 26–29 insets
crash, `MATCH_DEFAULT_ONLY` handler lookup, `assistant` setting
fallback, log noise, redundant saves.

The original six-route test is still in the app, unchanged:

1. `ACTION_ASSIST`
2. `ACTION_VOICE_ASSIST`
3. `ACTION_VOICE_COMMAND`
4. `ACTION_SEARCH_LONG_PRESS`
5. `ACTION_ASSIST` aimed at the default assistant's package
6. `ACTION_VOICE_COMMAND` aimed at the default assistant's package

## v1.4 — assistant-session knock (locked widget tap)

v1.3.2 result (Louis's Galaxy, 2026-12-25 ~22:36): lock-screen
widget tap did nothing visible until unlock; log showed
keyguard locked -> waited -> Muse window seen after unlock ->
exact "Start voice call" node tapped via ACTION_CLICK, no
fallback -> call started. Louis: "if i gotta unlock the
screen anyway then whats the point" — and chose to try the
assistant-session route.

v1.4 changes only the **locked** widget tap:

- Unlocked widget tap, OPEN VOICE button, ears, and the
  six-route test are unchanged (proven Route 5 chain).
- Locked widget tap arms the tap service for 30s and fires
  `ACTION_ASSIST` **un-aimed** (no package), so Android routes
  it to the default assistant (Muse) as an assistant
  invocation instead of opening Muse's app activity. An
  assistant session/sheet may be allowed over the lock screen
  where an app window is held behind the keyguard.
- Intent research: `ACTION_ASSIST` documented extras are
  `EXTRA_ASSIST_PACKAGE`, `EXTRA_ASSIST_CONTEXT`, optionally
  `EXTRA_REFERRER`; those are what we set (logged verbatim).
  `VoiceInteractionSession.SHOW_WITH_ASSIST` / `SHOW_SOURCE_*`
  are `onShow()` flags set by the system/assistant service via
  `showSession()` — no documented intent extra lets a
  third-party app request them, so we don't pretend to.
- While locked, the tap service searches Muse's window
  (interactive-windows list, Muse root only) and may
  `ACTION_CLICK` **only** an exact, clickable
  "Start voice call" node (score 100). Never a gesture or
  fallback tap while locked. It logs the clickable candidates
  seen while locked (first look), whether labels suggest the
  sheet is already listening, and the active-window package if
  no Muse window is visible.
- If still locked with nothing tapped ~10s after the knock,
  it logs "assistant route did not open voice over the lock
  screen" once and stays armed. If Louis then unlocks inside
  the 30s window, it fires proven Route 5 **once** (no loop,
  window not extended) and normal unlocked search/fallback
  rules apply, fallback timer starting at unlock.
- No lock-screen bypass is attempted. If Muse/Android demand
  unlock, that is the result.

Honest unknowns: whether un-aimed `ACTION_ASSIST` from a
widget broadcast produces Muse's assistant session at all
(it may open the app, a picker, or nothing); whether any
sheet shows over the keyguard; whether it listens/talks
locked; what nodes it exposes to accessibility; whether
background-launch restrictions silently block the knock.

Test: install over v1.3.2 (fixed test key; accessibility
should stay on — if the service shows OFF, re-enable it),
lock the phone, tap the lock-screen widget, touch nothing.
Note: sheet appears? listening? Nick talks without unlock?
unlock demanded? Then screenshot the log either way.

## v1.3 — Talk to Nick widget (main route)

Louis tested the v1.2 ears on his Galaxy on 2026-12-25:
the recognizer beeping was annoying and battery use was a
worry. His pivot: "just a lockscreen button so when i press
it i can talk to you while locked."

v1.3 adds the **Talk to Nick** app widget (orange, mic motif,
2x2 by default, resizable smaller):

- Place it on the home screen like any widget, and on the
  lock screen through Samsung Good Lock / LockStar — the
  same placement route as Direct Remote's proven 2x2 voice
  widget.
- The tap is a **broadcast PendingIntent** to
  `TalkWidgetReceiver` (proven Direct Remote pattern:
  broadcast taps from the lock screen don't demand unlock the
  way activity taps do). No screen of our own appears.
- The receiver logs the tap and the keyguard lock state, then
  runs the same `VoiceOpener` chain, armed for **30 seconds**
  instead of 10. Honest unknown: whether Muse opens over the
  lock screen or Android demands unlock first. If unlock is
  demanded, the longer arm window means the chain still
  completes right after unlock — Muse comes forward, the
  still-armed tap service presses voice. The tap service
  never searches or taps while the keyguard is locked, and
  its fallback timer starts at unlock, not behind the lock.
  No lock-screen bypass is attempted.
- If Android blocks the background activity launch outright
  (silent, no exception), the log shows the launch was handed
  over with no following "Muse window seen" line — that
  absence is the tell.
- The widget is static (`updatePeriodMillis=0`): no polling,
  no battery cost while it sits there.

The ears stay in the app but are now clearly secondary:
labelled optional, below the widget instructions, default
OFF, never auto-starting. They may still suit a plugged-in
shelf phone (Motorola) where beeping/battery matter less.

## v1.2 — piece 4, the ears (tested; beeping/battery annoyed Louis)

**START LISTENING** runs `WakeWordService`, a foreground
service (microphone type, ongoing notification with a Stop
action) that listens for "Hey Nick" and then runs the exact
piece-3 chain above (`VoiceOpener`, shared with the orange
button). No hands: say the words, Muse opens, voice button
auto-taps, Nick talks.

- Listening is a `SpeechRecognizer` restart loop (short
  sessions, restarted on result/error with backoff). Gaps
  between sessions can miss a "Hey Nick"; repeat it.
- Engine: on-device recognition is preferred when the phone
  offers it (Android 12+, toggleable); otherwise the default
  recognizer (usually Google's) processes audio, often on
  Google's servers. The log always names the active engine,
  and an on-device language failure falls back to default.
- Matching (`WakePhrase`): greeting (hey/hay/eh/ok/okay) +
  nick/nik/nic/nicky/nicki, anywhere in the phrase, partial
  results included. Near misses ("a nick", "hey mick", bare
  "nick") are logged with the reason, never fired on.
- After a trigger the ears pause: Muse gets the mic, a
  30-second minimum cooldown runs, and listening resumes
  only once the phone no longer reports a call in progress
  (`AudioManager` mode), so conversation can't re-fire it.
- Big status (LISTENING / HEARD HEY NICK / OPENING VOICE),
  last-heard phrase, restart counts and every heard phrase
  go to the same on-phone diagnostic log. Wake lock is a
  toggle (default on; battery cost stated in-app). Possible
  recognizer beeps and the system mic indicator cannot be
  silenced by the app.
- Microphone permission is requested in-app with plain
  instructions. The six-route test and OPEN VOICE button are
  unchanged.

No ads. No tracking. Heard phrases are logged on the phone
only. The accessibility service and microphone permission
are Louis's to turn on/off any time.

Package: `com.louchart.nicksummon` · Version 1.3
