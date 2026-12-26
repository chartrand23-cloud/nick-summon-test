# Nick Summon Test

Tiny test app for Louis's hands-free Nick project: can a normal
app summon the phone's default assistant (Muse / Nick) and get
all the way into a live voice call with no hands?

## v1.0 result (Galaxy S25 FE, 2026-12-25)

Route 5 — `ACTION_ASSIST` aimed at the default assistant package
(`com.facebook.aura`) — opens Muse directly, no picker. But it
lands in the app, not in voice mode. The voice routes go to
Google or nobody.

## v1.1 — piece 3, the finger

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

No ads. No tracking. Nothing leaves the phone. The only
permission-like switch is the accessibility service, which
Louis turns on himself and can turn off any time.

Package: `com.louchart.nicksummon` · Version 1.1
