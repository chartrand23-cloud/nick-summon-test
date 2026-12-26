# Nick Summon Test

Tiny test app: can a normal app summon the phone's default
assistant (Muse / Nick) the way holding the power button does?

Tap the big button. Each tap tries the next standard Android
assist route and logs what happened on screen:

1. `ACTION_ASSIST`
2. `ACTION_VOICE_ASSIST`
3. `ACTION_VOICE_COMMAND`
4. `ACTION_SEARCH_LONG_PRESS`
5. `ACTION_ASSIST` aimed at the default assistant's package
6. `ACTION_VOICE_COMMAND` aimed at the default assistant's package

If Nick pops up (ideally in voice mode), that route works.
Screenshot the log either way — it names the handler Android
found, or the exact failure.

No ads. No tracking. No permissions. Just a test button.

Package: `com.louchart.nicksummon` · Version 1.0
