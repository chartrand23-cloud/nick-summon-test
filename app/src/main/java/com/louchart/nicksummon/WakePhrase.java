package com.louchart.nicksummon;

import java.util.Locale;

/**
 * Wake-phrase matching for "Hey Nick", kept pure and simple so
 * the rules are easy to read and argue with.
 *
 * Accept: a greeting word (hey / hay / eh / ok / okay) directly
 * followed by a Nick word (nick / nik / nic / nicky / nicki),
 * anywhere in the phrase — "hey nick", "hey, Nick!", "okay nick
 * are you there" all count. Punctuation and capitals are ignored.
 *
 * Reject-but-log (near misses Louis should see in the log):
 * a Nick-like word with no greeting ("nick", "a nick", "hey
 * mick", "hey neck"), or a greeting with no Nick after it.
 * "a nick" is deliberately NOT accepted: too many ordinary
 * sentences contain it, and a shelf phone that fires on the TV
 * is worse than one that occasionally needs a repeat.
 *
 * Unrelated speech returns null: shown as last-heard, not
 * treated as a near miss.
 */
final class WakePhrase {

    private static final String[] GREETINGS = {"hey", "hay", "eh", "ok", "okay"};
    private static final String[] NICK_WORDS = {"nick", "nik", "nic", "nicky", "nicki"};
    private static final String[] NICK_LIKE = {
            "nick", "nik", "nic", "nicky", "nicki", "nicks", "mick", "neck", "knick"
    };

    private WakePhrase() {
    }

    /**
     * Returns "ACCEPT: ...", "REJECT: ..." for near misses, or
     * null when the phrase has nothing to do with the wake word.
     */
    static String check(String phrase) {
        if (phrase == null) return null;
        String normalized = phrase.toLowerCase(Locale.US)
                .replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (normalized.isEmpty()) return null;
        String[] tokens = normalized.split(" ");

        for (int i = 0; i + 1 < tokens.length; i++) {
            if (isIn(tokens[i], GREETINGS) && isIn(tokens[i + 1], NICK_WORDS)) {
                return "ACCEPT: \"" + tokens[i] + " " + tokens[i + 1]
                        + "\" is the wake phrase.";
            }
        }

        boolean hasGreeting = false;
        boolean hasNickLike = false;
        String nickLikeWord = null;
        for (String token : tokens) {
            if (isIn(token, GREETINGS)) hasGreeting = true;
            if (isIn(token, NICK_LIKE)) {
                hasNickLike = true;
                nickLikeWord = token;
            }
        }
        if (hasNickLike && hasGreeting) {
            return "REJECT: heard \"" + nickLikeWord
                    + "\" near a greeting, but not \"hey nick\" together.";
        }
        if (hasNickLike) {
            return "REJECT: heard \"" + nickLikeWord
                    + "\" with no \"hey\" before it.";
        }
        if (hasGreeting) {
            return "REJECT: heard a greeting but no \"nick\" after it.";
        }
        return null;
    }

    static boolean isAccept(String verdict) {
        return verdict != null && verdict.startsWith("ACCEPT");
    }

    private static boolean isIn(String token, String[] words) {
        for (String word : words) {
            if (word.equals(token)) return true;
        }
        return false;
    }
}
