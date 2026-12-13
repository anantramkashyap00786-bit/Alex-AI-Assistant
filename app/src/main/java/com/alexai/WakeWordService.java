package com.alexai;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import androidx.annotation.RequiresApi;

import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.KeywordSpotter;
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig;
import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class WakeWordService extends Service {

    public static final String EXTRA_MODEL_DIRECTORY = "model_directory";
    public static final String EXTRA_START_LISTENING = "start_listening";
    public static final String EXTRA_RECOGNIZED_COMMAND = "recognized_command";
    public static final String EXTRA_ACCESSIBILITY_COMMAND =
        "accessibility_command";
    public static final String EXTRA_DETECTED_LANGUAGE = "detected_language";
    private static final String EXTRA_STOP = "stop_wake_word";
    private static final String SERVICE_PREFERENCES = "wake_word_service";
    private static final String MODEL_PATH_KEY = "model_path";
    private static final String AI_MODE_PREFERENCES = "assistant_ai_mode";
    private static final String ALWAYS_LISTENING_KEY = "always_listening";
    private static final String VOICE_PREFERENCES = "assistant_voice";
    private static final String VOICE_REPLIES_KEY = "voice_replies_enabled";
    private static final String CHANNEL_LISTENING = "alex_wake_word_listening";
    private static final String CHANNEL_ALERTS = "alex_wake_word_alerts";
    private static final int LISTENING_NOTIFICATION_ID = 41;
    private static final int WAKE_NOTIFICATION_ID = 42;
    private static final int ERROR_NOTIFICATION_ID = 43;
    private static final int SAMPLE_RATE = 16000;
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static volatile WeakReference<WakeListener> wakeListener =
        new WeakReference<>(null);
    private static volatile boolean running;

    public interface WakeListener {
        void onWakeWordDetected(String keyword);
        boolean isActivityVisible();
        void onCommandRecognitionStarted();
        void onOnDeviceRecognitionUnavailable();
        void onVoiceCommandRecognized(String command, String detectedLanguage);
    }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean listening;
    private volatile AudioRecord audioRecord;
    private SpeechRecognizer commandRecognizer;
    private TextToSpeech wakeGreetingVoice;

    public static boolean isRunning() {
        return running;
    }

    public static void setWakeListener(WakeListener listener) {
        wakeListener = new WeakReference<>(listener);
    }

    public static void start(Context context, File modelDirectory) {
        context.getSharedPreferences(SERVICE_PREFERENCES, MODE_PRIVATE)
            .edit()
            .putString(MODEL_PATH_KEY, modelDirectory.getAbsolutePath())
            .apply();
        Intent intent = new Intent(context, WakeWordService.class);
        intent.putExtra(EXTRA_MODEL_DIRECTORY, modelDirectory.getAbsolutePath());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    public static void stop(Context context) {
        context.getSharedPreferences(SERVICE_PREFERENCES, MODE_PRIVATE)
            .edit()
            .remove(MODEL_PATH_KEY)
            .apply();
        context.stopService(new Intent(context, WakeWordService.class));
    }

    public static void postCommandNotification(Context context, String command) {
        postCommandNotification(context, command, false, null);
    }

    public static void postCommandNotification(
            Context context, String command, boolean accessibilityCommand) {
        postCommandNotification(
            context,
            command,
            accessibilityCommand,
            null
        );
    }

    public static void postCommandNotification(
            Context context,
            String command,
            boolean accessibilityCommand,
            String detectedLanguage) {
        NotificationManager manager = context.getSystemService(
            NotificationManager.class
        );
        if (manager == null || !manager.areNotificationsEnabled()
                || command == null || command.trim().isEmpty()) {
            return;
        }
        prepareNotificationChannels(context);
        Intent intent = new Intent(context, MainActivity.class);
        intent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
        );
        intent.putExtra(EXTRA_RECOGNIZED_COMMAND, command);
        intent.putExtra(EXTRA_ACCESSIBILITY_COMMAND, accessibilityCommand);
        if (detectedLanguage != null) {
            intent.putExtra(EXTRA_DETECTED_LANGUAGE, detectedLanguage);
        }
        PendingIntent openPendingIntent = PendingIntent.getActivity(
            context,
            49,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Notification notification = createNotificationBuilder(
            context,
            CHANNEL_ALERTS
        )
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Alex heard your request")
            .setContentText("Tap to review and continue in Alex.")
            .setContentIntent(openPendingIntent)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build();
        manager.notify(49, notification);
    }

    public static void resumeAfterBoot(Context context) {
        Context appContext = context.getApplicationContext();
        boolean enabled = appContext.getSharedPreferences(
            AI_MODE_PREFERENCES,
            Context.MODE_PRIVATE
        ).getBoolean(ALWAYS_LISTENING_KEY, false);
        if (!enabled) {
            return;
        }

        String modelPath = appContext.getSharedPreferences(
            SERVICE_PREFERENCES,
            Context.MODE_PRIVATE
        ).getString(MODEL_PATH_KEY, null);
        if (modelPath == null || !new File(modelPath).isDirectory()) {
            Log.w("WakeWordService", "Wake-word model is unavailable after boot.");
            return;
        }
        if (appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w("WakeWordService", "Microphone permission is unavailable after boot.");
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && appContext.checkSelfPermission(
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED) {
            Log.w("WakeWordService", "Notification permission is unavailable after boot.");
            return;
        }

        NotificationManager manager = appContext.getSystemService(
            NotificationManager.class
        );
        if (manager == null || !manager.areNotificationsEnabled()) {
            Log.w("WakeWordService", "Notifications are disabled after boot.");
            return;
        }
        prepareNotificationChannels(appContext);

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            start(appContext, new File(modelPath));
            return;
        }

        Intent openIntent = new Intent(appContext, MainActivity.class);
        openIntent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
        );
        PendingIntent openPendingIntent = PendingIntent.getActivity(
            appContext,
            47,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Notification.Builder builder = Build.VERSION.SDK_INT
                >= Build.VERSION_CODES.O
            ? new Notification.Builder(appContext, CHANNEL_ALERTS)
            : new Notification.Builder(appContext);
        Notification notification = builder
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Tap to resume Alex wake-word listening")
            .setContentText(
                "Open Alex once after restart to resume microphone listening."
            )
            .setContentIntent(openPendingIntent)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build();
        manager.notify(48, notification);
    }

    public static void prepareNotificationChannels(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager manager = context.getSystemService(
            NotificationManager.class
        );
        if (manager == null) {
            return;
        }
        manager.createNotificationChannel(new NotificationChannel(
            CHANNEL_LISTENING,
            "Alex wake-word listening",
            NotificationManager.IMPORTANCE_LOW
        ));
        manager.createNotificationChannel(new NotificationChannel(
            CHANNEL_ALERTS,
            "Alex wake-word alerts",
            NotificationManager.IMPORTANCE_DEFAULT
        ));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        prepareNotificationChannels(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getBooleanExtra(EXTRA_STOP, false)) {
            clearSavedModelPath();
            getSharedPreferences(AI_MODE_PREFERENCES, MODE_PRIVATE)
                .edit()
                .putBoolean(ALWAYS_LISTENING_KEY, false)
                .apply();
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (running) {
            return START_NOT_STICKY;
        }
        String modelPath = intent == null
            ? getSavedModelPath()
            : intent.getStringExtra(EXTRA_MODEL_DIRECTORY);
        if (modelPath == null) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        try {
            Notification notification = buildListeningNotification();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(
                    LISTENING_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                );
            } else {
                startForeground(LISTENING_NOTIFICATION_ID, notification);
            }
        } catch (RuntimeException exception) {
            postServiceError(exception.getMessage());
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        running = true;
        listening = true;
        try {
            worker.execute(() -> listenForWakeWord(new File(modelPath)));
        } catch (RuntimeException exception) {
            listening = false;
            running = false;
            stopForeground(true);
            stopSelf(startId);
        }
        return START_NOT_STICKY;
    }

    private String getSavedModelPath() {
        return getSharedPreferences(SERVICE_PREFERENCES, MODE_PRIVATE)
            .getString(MODEL_PATH_KEY, null);
    }

    private void clearSavedModelPath() {
        getSharedPreferences(SERVICE_PREFERENCES, MODE_PRIVATE)
            .edit()
            .remove(MODEL_PATH_KEY)
            .apply();
    }

    private void listenForWakeWord(File modelDirectory) {
        KeywordSpotter spotter = null;
        OnlineStream stream = null;
        AudioRecord recorder = null;
        boolean continueWithCommandRecognition = false;
        try {
            if (!modelDirectory.isDirectory()) {
                throw new IOException("The wake-word model directory is missing.");
            }
            WakeWordModelManager.ensureWakeKeywords(modelDirectory);
            KeywordSpotterConfig spotterConfig = createSpotterConfig(
                modelDirectory
            );
            spotter = new KeywordSpotter(null, spotterConfig);
            stream = spotter.createStream("");

            int minimumBufferBytes = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            );
            if (minimumBufferBytes <= 0) {
                throw new IOException(
                    "This device could not allocate a microphone buffer."
                );
            }
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                throw new SecurityException(
                    "Microphone permission is no longer available."
                );
            }
            recorder = new AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                Math.max(minimumBufferBytes * 2, SAMPLE_RATE)
            );
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IOException(
                    "The microphone is unavailable for wake-word listening."
                );
            }
            audioRecord = recorder;
            recorder.startRecording();
            continueWithCommandRecognition = processAudio(
                recorder,
                spotter,
                stream
            );
        } catch (Exception exception) {
            if (listening) {
                postServiceError(exception.getMessage());
            }
        } catch (LinkageError error) {
            if (listening) {
                postServiceError(
                    "The offline wake-word engine is unavailable on this device."
                );
            }
        } finally {
            listening = false;
            audioRecord = null;
            if (recorder != null) {
                try {
                    if (recorder.getRecordingState()
                            == AudioRecord.RECORDSTATE_RECORDING) {
                        recorder.stop();
                    }
                } catch (IllegalStateException ignored) {
                    // The recorder may already have stopped after a device error.
                }
                recorder.release();
            }
            if (stream != null) {
                stream.release();
            }
            if (spotter != null) {
                spotter.release();
            }
        }
        if (continueWithCommandRecognition) {
            MAIN_HANDLER.post(this::speakWakeGreetingThenListen);
        } else {
            running = false;
            stopSelf();
        }
    }

    private void speakWakeGreetingThenListen() {
        boolean voiceRepliesEnabled = getSharedPreferences(
            VOICE_PREFERENCES,
            MODE_PRIVATE
        ).getBoolean(VOICE_REPLIES_KEY, true);
        if (!voiceRepliesEnabled) {
            startOnDeviceCommandRecognition();
            return;
        }

        wakeGreetingVoice = new TextToSpeech(this, status -> {
            if (status != TextToSpeech.SUCCESS || wakeGreetingVoice == null) {
                startOnDeviceCommandRecognition();
                return;
            }
            wakeGreetingVoice.setLanguage(Locale.US);
            wakeGreetingVoice.setOnUtteranceProgressListener(
                new UtteranceProgressListener() {
                    @Override
                    public void onStart(String utteranceId) {
                    }

                    @Override
                    public void onDone(String utteranceId) {
                        MAIN_HANDLER.post(
                            WakeWordService.this::startOnDeviceCommandRecognition
                        );
                    }

                    @Override
                    public void onError(String utteranceId) {
                        MAIN_HANDLER.post(
                            WakeWordService.this::startOnDeviceCommandRecognition
                        );
                    }
                }
            );
            int result = wakeGreetingVoice.speak(
                "Hello Boss, how may I help you?",
                TextToSpeech.QUEUE_FLUSH,
                null,
                "alex_wake_greeting"
            );
            if (result == TextToSpeech.ERROR) {
                startOnDeviceCommandRecognition();
            }
        });
    }

    private KeywordSpotterConfig createSpotterConfig(File directory) {
        FeatureConfig featureConfig = new FeatureConfig();
        featureConfig.setSampleRate(SAMPLE_RATE);
        featureConfig.setFeatureDim(80);

        OnlineTransducerModelConfig transducer =
            new OnlineTransducerModelConfig();
        transducer.setEncoder(new File(directory,
            "encoder-epoch-12-avg-2-chunk-16-left-64.onnx").getAbsolutePath());
        transducer.setDecoder(new File(directory,
            "decoder-epoch-12-avg-2-chunk-16-left-64.onnx").getAbsolutePath());
        transducer.setJoiner(new File(directory,
            "joiner-epoch-12-avg-2-chunk-16-left-64.onnx").getAbsolutePath());

        OnlineModelConfig modelConfig = new OnlineModelConfig();
        modelConfig.setTransducer(transducer);
        modelConfig.setTokens(
            new File(directory, "tokens.txt").getAbsolutePath()
        );
        modelConfig.setModelType("zipformer2");
        modelConfig.setNumThreads(1);
        modelConfig.setModelingUnit("bpe");
        modelConfig.setBpeVocab(
            new File(directory, "bpe.model").getAbsolutePath()
        );

        KeywordSpotterConfig config = new KeywordSpotterConfig();
        config.setFeatConfig(featureConfig);
        config.setModelConfig(modelConfig);
        config.setKeywordsFile(
            new File(directory, "alex_keywords.txt").getAbsolutePath()
        );
        config.setKeywordsThreshold(0.25f);
        return config;
    }

    private boolean processAudio(
            AudioRecord recorder,
            KeywordSpotter spotter,
            OnlineStream stream) throws IOException {
        short[] pcm = new short[SAMPLE_RATE / 10];
        while (listening) {
            int count = recorder.read(pcm, 0, pcm.length);
            if (count < 0) {
                throw new IOException("Microphone audio became unavailable.");
            }
            if (count == 0) {
                continue;
            }

            float[] samples = new float[count];
            for (int i = 0; i < count; i++) {
                samples[i] = pcm[i] / 32768.0f;
            }
            stream.acceptWaveform(samples, SAMPLE_RATE);
            while (spotter.isReady(stream)) {
                spotter.decode(stream);
                String keyword = spotter.getResult(stream).getKeyword();
                if (PhoneControlParser.isAlexWakeWord(keyword)) {
                    spotter.reset(stream);
                    listening = false;
                    WakeListener listener = wakeListener.get();
                    if (listener != null && listener.isActivityVisible()) {
                        notifyWakeListener(keyword);
                    } else {
                        postWakeNotification(keyword);
                    }
                    return true;
                }
            }
        }
        return false;
    }

    private void startOnDeviceCommandRecognition() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            Log.i(
                "WakeWordService",
                "On-device speech recognition is unavailable; tap-to-open remains available."
            );
            notifyOnDeviceRecognitionUnavailable();
            running = false;
            stopSelf();
            return;
        }
        startOnDeviceCommandRecognitionApi31();
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private void startOnDeviceCommandRecognitionApi31() {
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            Log.i(
                "WakeWordService",
                "On-device speech recognition is unavailable; tap-to-open remains available."
            );
            notifyOnDeviceRecognitionUnavailable();
            running = false;
            stopSelf();
            return;
        }
        try {
            commandRecognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(
                this
            );
            commandRecognizer.setRecognitionListener(
                new RecognitionListener() {
                    @Override
                    public void onReadyForSpeech(Bundle params) {
                        WakeListener listener = wakeListener.get();
                        if (listener != null) {
                            MAIN_HANDLER.post(() -> {
                                WakeListener activeListener = wakeListener.get();
                                if (activeListener != null
                                        && activeListener.isActivityVisible()) {
                                    activeListener.onCommandRecognitionStarted();
                                }
                            });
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
                    public void onError(int error) {
                        Log.i(
                            "WakeWordService",
                            "On-device speech recognition ended with code "
                                + error + "."
                        );
                        finishCommandRecognition(null, null);
                    }

                    @Override
                    public void onResults(Bundle results) {
                        ArrayList<String> matches = results.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION
                        );
                        String detectedLanguage = null;
                        if (Build.VERSION.SDK_INT
                                >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            int confidence = results.getInt(
                                SpeechRecognizer.LANGUAGE_DETECTION_CONFIDENCE_LEVEL,
                                SpeechRecognizer.LANGUAGE_DETECTION_CONFIDENCE_LEVEL_UNKNOWN
                            );
                            String language = results.getString(
                                SpeechRecognizer.DETECTED_LANGUAGE
                            );
                            if (confidence
                                    == SpeechRecognizer.LANGUAGE_DETECTION_CONFIDENCE_LEVEL_CONFIDENT
                                    || confidence
                                    == SpeechRecognizer.LANGUAGE_DETECTION_CONFIDENCE_LEVEL_HIGHLY_CONFIDENT) {
                                detectedLanguage = language;
                            }
                        }
                        finishCommandRecognition(
                            matches == null || matches.isEmpty()
                                ? null
                                : matches.get(0),
                            detectedLanguage
                        );
                    }

                    @Override
                    public void onPartialResults(Bundle partialResults) {
                    }

                    @Override
                    public void onEvent(int eventType, Bundle params) {
                    }
                }
            );
            Intent recognitionIntent = new Intent(
                RecognizerIntent.ACTION_RECOGNIZE_SPEECH
            );
            recognitionIntent.putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            );
            recognitionIntent.putExtra(
                RecognizerIntent.EXTRA_LANGUAGE,
                getConfiguredRecognitionLocale()
            );
            recognitionIntent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            recognitionIntent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            String languageMode = getSharedPreferences(
                "assistant_language",
                MODE_PRIVATE
            ).getString("selected_mode", "auto");
            if (Build.VERSION.SDK_INT
                        >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                    && ("auto".equals(languageMode)
                        || "hinglish".equals(languageMode))) {
                recognitionIntent.putExtra(
                    RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION,
                    true
                );
                recognitionIntent.putExtra(
                    RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH,
                    RecognizerIntent.LANGUAGE_SWITCH_BALANCED
                );
                recognitionIntent.putStringArrayListExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,
                    new ArrayList<>(java.util.Arrays.asList("hi-IN", "en-IN"))
                );
            }
            Notification.Builder builder = createNotificationBuilder(
                CHANNEL_LISTENING
            )
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Alex is listening for a command")
                .setContentText(
                    "On-device speech recognition is active. Audio is not sent to a speech service."
                )
                .setContentIntent(createOpenPendingIntent(false))
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE);
            startForeground(
                LISTENING_NOTIFICATION_ID,
                builder.build(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            );
            commandRecognizer.startListening(recognitionIntent);
        } catch (RuntimeException exception) {
            Log.e(
                "WakeWordService",
                "Could not start on-device speech recognition.",
                exception
            );
            finishCommandRecognition(null, null);
        }
    }

    private void notifyOnDeviceRecognitionUnavailable() {
        WakeListener listener = wakeListener.get();
        if (listener != null && listener.isActivityVisible()) {
            MAIN_HANDLER.post(() -> {
                WakeListener activeListener = wakeListener.get();
                if (activeListener != null
                        && activeListener.isActivityVisible()) {
                    activeListener.onOnDeviceRecognitionUnavailable();
                } else {
                    postWakeNotification("Alex", true);
                }
            });
        } else {
            postWakeNotification("Alex", true);
        }
    }

    private String getConfiguredRecognitionLocale() {
        String language = getSharedPreferences(
            "assistant_language",
            MODE_PRIVATE
        ).getString("selected_mode", "auto");
        return "hindi".equals(language) ? "hi-IN" : "en-IN";
    }

    private void finishCommandRecognition(
            String command, String detectedLanguage) {
        SpeechRecognizer recognizer = commandRecognizer;
        commandRecognizer = null;
        if (recognizer != null) {
            recognizer.destroy();
        }
        if (command != null && !command.trim().isEmpty()) {
            WakeListener listener = wakeListener.get();
            if (listener == null) {
                postCommandNotification(
                    this,
                    command,
                    false,
                    detectedLanguage
                );
            } else {
                MAIN_HANDLER.post(() -> {
                    WakeListener activeListener = wakeListener.get();
                    if (activeListener == null) {
                        postCommandNotification(
                            this,
                            command,
                            false,
                            detectedLanguage
                        );
                    } else {
                        activeListener.onVoiceCommandRecognized(
                            command,
                            detectedLanguage
                        );
                    }
                });
            }
        } else {
            notifyOnDeviceRecognitionUnavailable();
        }
        running = false;
        stopForeground(true);
        stopSelf();
    }

    private void notifyWakeListener(String keyword) {
        WakeListener listener = wakeListener.get();
        if (listener != null) {
            MAIN_HANDLER.post(() -> listener.onWakeWordDetected(keyword));
        }
    }

    private Notification buildListeningNotification() {
        PendingIntent openPendingIntent = createOpenPendingIntent(false);
        PendingIntent stopPendingIntent = PendingIntent.getService(
            this,
            44,
            new Intent(this, WakeWordService.class).putExtra(EXTRA_STOP, true),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Notification.Builder builder = createNotificationBuilder(CHANNEL_LISTENING)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Alex wake-word listening is on")
            .setContentText(
                "On-device only. Say “Hello Alex”. Audio is not saved."
            )
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(
                android.R.drawable.ic_media_pause,
                "Turn off",
                stopPendingIntent
            );
        return builder.build();
    }

    private void postWakeNotification(String keyword) {
        postWakeNotification(keyword, false);
    }

    private void postWakeNotification(
            String keyword, boolean startListeningOnTap) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null) {
            return;
        }
        String phrase = "HEY ALEX".equalsIgnoreCase(keyword)
            ? "Hey Alex"
            : "Hello Alex";
        Notification notification = createNotificationBuilder(CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(phrase + " detected on device")
            .setContentText(startListeningOnTap
                ? "On-device listening is unavailable. Tap to speak in Alex."
                : "Alex is ready for one on-device voice command."
            )
            .setContentIntent(createOpenPendingIntent(startListeningOnTap))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .build();
        manager.notify(WAKE_NOTIFICATION_ID, notification);
    }

    private void postServiceError(String detail) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null) {
            return;
        }
        Notification notification = createNotificationBuilder(CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("Alex wake-word listening stopped")
            .setContentText(detail == null || detail.trim().isEmpty()
                ? "Check microphone permission and try again."
                : detail)
            .setContentIntent(createOpenPendingIntent(false))
            .setAutoCancel(true)
            .build();
        manager.notify(ERROR_NOTIFICATION_ID, notification);
    }

    private Notification.Builder createNotificationBuilder(String channelId) {
        return createNotificationBuilder(this, channelId);
    }

    private static Notification.Builder createNotificationBuilder(
            Context context, String channelId) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return new Notification.Builder(context, channelId);
        }
        return new Notification.Builder(context);
    }

    private PendingIntent createOpenPendingIntent(boolean startListening) {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
        );
        if (startListening) {
            intent.putExtra(EXTRA_START_LISTENING, true);
        }
        return PendingIntent.getActivity(
            this,
            startListening ? 45 : 46,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    @Override
    public void onDestroy() {
        listening = false;
        running = false;
        SpeechRecognizer recognizer = commandRecognizer;
        commandRecognizer = null;
        if (recognizer != null) {
            recognizer.destroy();
        }
        if (wakeGreetingVoice != null) {
            wakeGreetingVoice.stop();
            wakeGreetingVoice.shutdown();
            wakeGreetingVoice = null;
        }
        AudioRecord recorder = audioRecord;
        if (recorder != null) {
            try {
                if (recorder.getRecordingState()
                        == AudioRecord.RECORDSTATE_RECORDING) {
                    recorder.stop();
                }
            } catch (IllegalStateException ignored) {
                // The worker releases the recorder after the read loop exits.
            }
        }
        worker.shutdownNow();
        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
