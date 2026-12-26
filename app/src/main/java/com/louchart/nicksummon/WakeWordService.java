package com.louchart.nicksummon;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;

/**
 * Piece 4: the ears. A foreground service that listens for
 * "Hey Nick" and, when it hears it, runs the proven piece-3
 * chain (VoiceOpener: arm the tap service, open Muse, auto-tap
 * the voice button). Goal: Louis never touches the phone.
 *
 * How listening works, honestly: Android's SpeechRecognizer
 * only listens in short sessions, so this service restarts it
 * in a loop (the pattern Direct Remote's voice service uses).
 * That means:
 *  - There are small gaps between sessions. A "Hey Nick" said
 *    into a gap can be missed; saying it again works.
 *  - If the phone offers on-device recognition (Android 12+)
 *    and Louis leaves that toggle on, audio is processed on
 *    the phone. Otherwise the default recognizer (usually
 *    Google's) processes the audio on Google's servers. The
 *    log always names which engine is active.
 *  - The recognizer may beep when a session starts and the
 *    system mic indicator will show. This app cannot silence
 *    either; the log notes restarts so beeps can be matched.
 *  - Always listening uses battery. A shelf phone should stay
 *    plugged in. The wake-lock toggle trades battery for
 *    reliability when the screen is off.
 *
 * After a trigger it stops listening (Muse needs the mic for
 * the call), waits out a cooldown, and only resumes once the
 * phone no longer reports a call in progress — so it cannot
 * re-fire on conversation during the call.
 *
 * Louis starts and stops it himself with the big button or the
 * notification's Stop action. Heard phrases are written to the
 * on-phone log only; nothing is sent anywhere by this app.
 */
public class WakeWordService extends Service implements RecognitionListener {

    static final String ACTION_START = "com.louchart.nicksummon.START_LISTENING";
    static final String ACTION_STOP = "com.louchart.nicksummon.STOP_LISTENING";

    private static final String CHANNEL_ID = "nick_ears";
    private static final int NOTIFICATION_ID = 42;

    /** Minimum quiet time after a trigger before ears may resume. */
    private static final long COOLDOWN_MIN_MS = 30_000L;
    /** How often to check whether the voice call has ended. */
    private static final long CALL_CHECK_MS = 10_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private SpeechRecognizer recognizer;
    private boolean wantListening = false;
    private boolean sessionActive = false;
    private boolean onDeviceEngine = false;
    private boolean engineReadyLogged = false;
    private int restartCount = 0;
    private int quietErrorStreak = 0;
    private long cooldownUntil = 0L;
    private PowerManager.WakeLock wakeLock;

    private final Runnable restartRunnable = this::startSession;
    private final Runnable resumeRunnable = this::tryResumeAfterCall;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Nick ears (wake word)",
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription(
                    "Shows while the phone is listening for \"Hey Nick\".");
            nm.createNotificationChannel(channel);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            stopListening("stopped by Louis");
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        // Must go foreground promptly, with the microphone type so
        // Android lets the mic keep working while backgrounded.
        // Started from the app's button tap, which is what modern
        // Android requires for a microphone foreground service.
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, buildNotification("Starting…"),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIFICATION_ID, buildNotification("Starting…"));
            }
        } catch (Exception e) {
            SummonLog.log(this, "Ears: could not start foreground service: "
                    + e.getClass().getSimpleName() + ": " + e.getMessage());
            SummonLog.setWakeStatus(this, "Ears: FAILED to start — see log.");
            SummonLog.prefs(this).edit()
                    .putBoolean(SummonLog.KEY_LISTENING, false).apply();
            stopSelf();
            return START_NOT_STICKY;
        }

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            SummonLog.log(this, "Ears: no speech recognition service on this "
                    + "phone. Cannot listen.");
            SummonLog.setWakeStatus(this, "Ears: no speech recognizer on this phone.");
            SummonLog.prefs(this).edit()
                    .putBoolean(SummonLog.KEY_LISTENING, false).apply();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        wantListening = true;
        cooldownUntil = 0L;
        restartCount = 0;
        SummonLog.prefs(this).edit()
                .putBoolean(SummonLog.KEY_LISTENING, true).apply();
        acquireWakeLockIfWanted();
        SummonLog.log(this, "--- Ears started ---");
        SummonLog.log(this, "Listening for \"Hey Nick\". Restart gaps can miss "
                + "it; say it again if nothing happens.");
        createRecognizer();
        startSession();
        // Not sticky on purpose: if Android kills the service, a
        // silent auto-restart of a microphone service is exactly
        // what modern Android blocks. Louis restarts with the
        // button, and the log will say the service died.
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        boolean wasListening = wantListening;
        stopListening("service destroyed");
        if (wasListening) {
            SummonLog.log(this, "Ears: service was destroyed while listening "
                    + "(Android or Samsung may have killed it). Tap START "
                    + "LISTENING to restart.");
        }
        super.onDestroy();
    }

    // ---------- recognizer lifecycle ----------

    private void createRecognizer() {
        destroyRecognizer();
        engineReadyLogged = false;
        boolean preferOnDevice = SummonLog.prefs(this)
                .getBoolean(SummonLog.KEY_ONDEVICE_ON, true);
        if (preferOnDevice && Build.VERSION.SDK_INT >= 31
                && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
            onDeviceEngine = true;
            SummonLog.log(this, "Ears engine: ON-DEVICE recognition "
                    + "(audio processed on this phone).");
        } else {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            onDeviceEngine = false;
            SummonLog.log(this, "Ears engine: default recognizer (usually "
                    + "Google's; audio is processed by that service, "
                    + "often on its servers).");
            if (preferOnDevice && Build.VERSION.SDK_INT < 31) {
                SummonLog.log(this, "Ears: on-device recognition needs "
                        + "Android 12+; this phone is older.");
            } else if (preferOnDevice) {
                SummonLog.log(this, "Ears: on-device recognition not "
                        + "available on this phone right now.");
            }
        }
        recognizer.setRecognitionListener(this);
    }

    private void destroyRecognizer() {
        if (recognizer != null) {
            try {
                recognizer.cancel();
            } catch (Exception ignored) {
            }
            try {
                recognizer.destroy();
            } catch (Exception ignored) {
            }
            recognizer = null;
        }
        sessionActive = false;
    }

    private void startSession() {
        if (!wantListening) return;
        if (System.currentTimeMillis() < cooldownUntil) {
            scheduleResumeCheck();
            return;
        }
        if (recognizer == null) createRecognizer();
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-CA");
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        // Short phrase, quick verdict: ask for a fast end-of-speech.
        // Recognizers may ignore these; harmless if so.
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 800L);
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 500L);
        try {
            recognizer.startListening(intent);
            sessionActive = true;
            setWakeStatus("LISTENING for \"Hey Nick\" ("
                    + (onDeviceEngine ? "on-device" : "default engine")
                    + ", restarts: " + restartCount + ")");
        } catch (Exception e) {
            sessionActive = false;
            SummonLog.log(this, "Ears: startListening failed: "
                    + e.getClass().getSimpleName() + ": " + e.getMessage()
                    + " Retrying in 1s with a fresh recognizer.");
            destroyRecognizer();
            scheduleRestart(1000L);
        }
    }

    private void scheduleRestart(long delayMs) {
        if (!wantListening) return;
        handler.removeCallbacks(restartRunnable);
        handler.postDelayed(restartRunnable, delayMs);
    }

    private void stopListening(String why) {
        boolean was = wantListening;
        wantListening = false;
        handler.removeCallbacks(restartRunnable);
        handler.removeCallbacks(resumeRunnable);
        destroyRecognizer();
        releaseWakeLock();
        SummonLog.prefs(this).edit()
                .putBoolean(SummonLog.KEY_LISTENING, false).apply();
        if (was) {
            SummonLog.log(this, "Ears stopped (" + why + "). Sessions restarted: "
                    + restartCount + ".");
            SummonLog.setWakeStatus(this, "Ears: OFF.");
        }
    }

    // ---------- wake word heard ----------

    private void onWakeWord(String phrase) {
        SummonLog.setWakeStatus(this, "HEARD \"HEY NICK\" — OPENING VOICE…");
        updateNotification("Heard \"Hey Nick\" — opening voice…");
        SummonLog.log(this, "Ears: WAKE WORD accepted from \"" + phrase
                + "\". Opening voice; ears pausing so Muse gets the mic.");
        // Stop recognizer first: Muse needs the microphone.
        handler.removeCallbacks(restartRunnable);
        destroyRecognizer();
        cooldownUntil = System.currentTimeMillis() + COOLDOWN_MIN_MS;
        boolean opened = VoiceOpener.openVoice(this, "wake word \"Hey Nick\"");
        if (!opened) {
            SummonLog.log(this, "Ears: voice did not open (see log above). "
                    + "Ears will resume after the cooldown.");
        }
        scheduleResumeCheck();
    }

    private void scheduleResumeCheck() {
        handler.removeCallbacks(resumeRunnable);
        handler.postDelayed(resumeRunnable, CALL_CHECK_MS);
    }

    private void tryResumeAfterCall() {
        if (!wantListening) return;
        long now = System.currentTimeMillis();
        if (now < cooldownUntil) {
            setWakeStatus("Ears: paused after trigger ("
                    + ((cooldownUntil - now) / 1000L) + "s cooldown)…");
            scheduleResumeCheck();
            return;
        }
        AudioManager audio = getSystemService(AudioManager.class);
        int mode = audio != null ? audio.getMode() : AudioManager.MODE_NORMAL;
        if (mode == AudioManager.MODE_IN_COMMUNICATION
                || mode == AudioManager.MODE_IN_CALL) {
            // Voice call still running; keep the mic free for Nick.
            setWakeStatus("Ears: paused — voice call in progress. "
                    + "Will resume when it ends.");
            scheduleResumeCheck();
            return;
        }
        SummonLog.log(this, "Ears: call over / cooldown done. Listening again.");
        createRecognizer();
        startSession();
    }

    // ---------- RecognitionListener ----------

    @Override
    public void onReadyForSpeech(Bundle params) {
        if (!engineReadyLogged) {
            engineReadyLogged = true;
            SummonLog.log(this, "Ears: recognizer ready and hearing.");
        }
    }

    @Override
    public void onBeginningOfSpeech() {
    }

    @Override
    public void onRmsChanged(float rmsdB) {
    }

    @Override
    public void onBufferReceived(byte[] buffer) {
    }

    @Override
    public void onEndOfSpeech() {
    }

    @Override
    public void onPartialResults(Bundle partialResults) {
        // Partials let us fire the moment "hey nick" appears,
        // without waiting for the session to end. Only accepts
        // act here; near misses wait for the final result so the
        // log is not flooded with half-heard fragments.
        ArrayList<String> phrases = partialResults.getStringArrayList(
                SpeechRecognizer.RESULTS_RECOGNITION);
        if (phrases == null || !wantListening) return;
        for (String phrase : phrases) {
            if (WakePhrase.isAccept(WakePhrase.check(phrase))) {
                onWakeWord(phrase);
                return;
            }
        }
    }

    @Override
    public void onResults(Bundle results) {
        sessionActive = false;
        if (!wantListening) return;
        ArrayList<String> phrases = results.getStringArrayList(
                SpeechRecognizer.RESULTS_RECOGNITION);
        if (phrases != null && !phrases.isEmpty()) {
            String best = phrases.get(0);
            SummonLog.setLastHeard(this, best);
            String verdict = WakePhrase.check(best);
            if (WakePhrase.isAccept(verdict)) {
                onWakeWord(best);
                return;
            }
            if (verdict != null) {
                SummonLog.log(this, "Ears heard: \"" + best + "\" — " + verdict);
            } else {
                SummonLog.log(this, "Ears heard: \"" + best
                        + "\" — not the wake phrase.");
            }
            // A lower-ranked alternative can still be the wake word.
            for (int i = 1; i < phrases.size(); i++) {
                if (WakePhrase.isAccept(WakePhrase.check(phrases.get(i)))) {
                    SummonLog.log(this, "Ears: alternative result \""
                            + phrases.get(i) + "\" matched instead.");
                    onWakeWord(phrases.get(i));
                    return;
                }
            }
        }
        restartCount++;
        scheduleRestart(250L);
    }

    @Override
    public void onError(int error) {
        sessionActive = false;
        if (!wantListening) return;
        restartCount++;

        // Quiet, expected errors in a silent room: restart fast,
        // log only a periodic summary so the log stays readable.
        if (error == SpeechRecognizer.ERROR_NO_MATCH
                || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
            quietErrorStreak++;
            if (quietErrorStreak % 20 == 0) {
                SummonLog.log(this, "Ears: still listening ("
                        + quietErrorStreak + " quiet sessions in a row, "
                        + restartCount + " restarts total).");
            }
            scheduleRestart(300L);
            return;
        }
        quietErrorStreak = 0;

        switch (error) {
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                SummonLog.log(this, "Ears: microphone permission missing. "
                        + "Grant it: Settings > Apps > Nick Summon Test "
                        + "> Permissions > Microphone > Allow. Ears stopping.");
                SummonLog.setWakeStatus(this,
                        "Ears: microphone permission missing — see log.");
                stopListening("no mic permission");
                stopForeground(true);
                stopSelf();
                break;
            case 12: // ERROR_LANGUAGE_NOT_SUPPORTED (Android 12+)
            case 13: // ERROR_LANGUAGE_UNAVAILABLE (Android 12+)
                if (onDeviceEngine) {
                    SummonLog.log(this, "Ears: on-device engine cannot do "
                            + "en-CA here (error " + error + "). Switching "
                            + "to the default recognizer.");
                    SummonLog.prefs(this).edit()
                            .putBoolean(SummonLog.KEY_ONDEVICE_ON, false).apply();
                    createRecognizer();
                    scheduleRestart(500L);
                } else {
                    SummonLog.log(this, "Ears: language error " + error
                            + " on the default recognizer. Retrying in 3s.");
                    scheduleRestart(3000L);
                }
                break;
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                SummonLog.log(this, "Ears: recognizer busy (another app may "
                        + "have the mic). Retrying in 1.2s.");
                scheduleRestart(1200L);
                break;
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
            case SpeechRecognizer.ERROR_SERVER:
                SummonLog.log(this, "Ears: network/server error " + error
                        + " (the default engine needs internet). "
                        + "Retrying in 4s.");
                scheduleRestart(4000L);
                break;
            case 11: // ERROR_TOO_MANY_REQUESTS (Android 12+)
                SummonLog.log(this, "Ears: recognizer rate-limited (error 11). "
                        + "Backing off 10s.");
                scheduleRestart(10_000L);
                break;
            case SpeechRecognizer.ERROR_AUDIO:
                SummonLog.log(this, "Ears: audio error. Retrying in 1s.");
                scheduleRestart(1000L);
                break;
            case SpeechRecognizer.ERROR_CLIENT:
            default:
                SummonLog.log(this, "Ears: recognizer error " + error
                        + " (" + errorName(error) + "). Recreating recognizer.");
                createRecognizer();
                scheduleRestart(800L);
                break;
        }
    }

    @Override
    public void onEvent(int eventType, Bundle params) {
    }

    private String errorName(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_AUDIO: return "AUDIO";
            case SpeechRecognizer.ERROR_CLIENT: return "CLIENT";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                return "INSUFFICIENT_PERMISSIONS";
            case SpeechRecognizer.ERROR_NETWORK: return "NETWORK";
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: return "NETWORK_TIMEOUT";
            case SpeechRecognizer.ERROR_NO_MATCH: return "NO_MATCH";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: return "RECOGNIZER_BUSY";
            case SpeechRecognizer.ERROR_SERVER: return "SERVER";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: return "SPEECH_TIMEOUT";
            default: return "code " + error;
        }
    }

    // ---------- notification / wake lock ----------

    private void setWakeStatus(String status) {
        SummonLog.setWakeStatus(this, status);
        updateNotification(status);
    }

    private Notification buildNotification(String text) {
        Intent openApp = new Intent(this, MainActivity.class);
        PendingIntent openPending = PendingIntent.getActivity(
                this, 0, openApp,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, WakeWordService.class)
                .setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(
                this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Nick ears")
                .setContentText(text)
                .setContentIntent(openPending)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_media_pause,
                        "Stop listening", stopPending).build())
                .build();
    }

    private void updateNotification(String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && wantListening) {
            nm.notify(NOTIFICATION_ID, buildNotification(text));
        }
    }

    private void acquireWakeLockIfWanted() {
        boolean wanted = SummonLog.prefs(this)
                .getBoolean(SummonLog.KEY_WAKELOCK_ON, true);
        if (!wanted) {
            SummonLog.log(this, "Ears: wake lock OFF (toggle). Listening may "
                    + "pause when the phone sleeps deeply.");
            return;
        }
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm == null) return;
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,
                "nicksummon:ears");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire();
        SummonLog.log(this, "Ears: wake lock ON — CPU stays awake while "
                + "listening (uses battery; keep the phone plugged in).");
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        wakeLock = null;
    }

    static String describeEngineAvailability(android.content.Context context) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            return "no speech recognizer on this phone";
        }
        if (Build.VERSION.SDK_INT >= 31) {
            return SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
                    ? "on-device recognition available"
                    : "only the default (usually Google) recognizer";
        }
        return "Android " + Build.VERSION.RELEASE
                + " — default recognizer only (on-device needs Android 12+)";
    }

}
