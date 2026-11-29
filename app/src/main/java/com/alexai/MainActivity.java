package com.alexai;

import android.Manifest;
import android.app.AlertDialog;
import android.app.Activity;
import android.app.SearchManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.BatteryManager;
import android.os.Build;
import android.speech.RecognizerIntent;
import android.speech.RecognitionListener;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.provider.CalendarContract;
import android.provider.ContactsContract;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.content.SharedPreferences;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity implements WakeWordService.WakeListener {

    private static final int RECORD_AUDIO_REQUEST = 100;
    private static final int WAKE_WORD_RECORD_AUDIO_REQUEST = 104;
    private static final int WAKE_WORD_NOTIFICATION_REQUEST = 105;
    private static final int CONTACTS_PERMISSION_REQUEST = 101;
    private static final int CAMERA_PERMISSION_REQUEST = 102;
    private static final int MAX_CONTEXT_MESSAGES = 12;
    private static final String LANGUAGE_PREFERENCES = "assistant_language";
    private static final String CHAT_PREFERENCES = "assistant_chat_history";
    private static final String CHAT_HISTORY_KEY = "messages";
    private static final String LANGUAGE_MODE_KEY = "selected_mode";
    private static final String LANGUAGE_AUTO = "auto";
    private static final String LANGUAGE_HINDI = "hindi";
    private static final String LANGUAGE_ENGLISH = "english";
    private static final String LANGUAGE_HINGLISH = "hinglish";
    private static final String AI_MODE_PREFERENCES = "assistant_ai_mode";
    private static final String AI_MODE_ONLINE = "online";
    private static final String ALWAYS_LISTENING_KEY = "always_listening";
    private static final String ONLINE_SPEECH_CONSENT_KEY = "online_speech_consent";
    private static final Set<String> HINDI_WORDS = new HashSet<>(Arrays.asList(
        "hai", "hain", "ho", "kaise", "kya", "mujhe", "mera", "meri",
        "aap", "tum", "kitni", "kitna", "batao", "kholo", "chalao",
        "karo", "karna", "kahan", "kyun", "nahi", "haan", "namaste",
        "accha", "achha", "bahut", "aaj", "kal", "ka", "ki", "ko",
        "se", "mein", "par", "raha", "rahi", "rahe", "lagao", "samay",
        "tareekh", "mummy", "papa", "bhejo", "bataiye", "chahiye"
    ));
    private static final Set<String> ENGLISH_WORDS = new HashSet<>(Arrays.asList(
        "the", "a", "is", "are", "what", "when", "where", "why", "how",
        "can", "please", "open", "tell", "you", "my", "about", "do",
        "does", "who", "hello", "okay", "yes", "with", "for", "good",
        "thanks", "call", "phone", "whatsapp", "youtube", "chrome", "google"
    ));

    private LinearLayout chatContainer;
    private ScrollView chatScrollView;
    private EditText messageInput;
    private TextView statusLabel;
    private TextView modelStatusLabel;
    private TextView wakeWordStatusLabel;
    private TextView voiceStatusLabel;
    private View statusDot;
    private SoundWaveView soundWave;
    private VoiceOrbView listenButton;
    private Button wakeWordButton;
    private CompoundButton alwaysListeningSwitch;
    private SpeechRecognizer recognizer;
    private TextToSpeech alexVoice;
    private AiProvider aiProvider;
    private RemoteAiProvider remoteAiProvider;
    private WakeWordModelManager wakeWordModelManager;
    private AlertDialog wakeWordProgressDialog;
    private ProgressBar wakeWordProgressBar;
    private TextView wakeWordProgressLabel;
    private final List<ConversationMessage> conversation =
        new ArrayList<>();
    private String remoteAiConfigurationError;
    private boolean remoteAiResponded;
    private boolean remoteAiFailed;
    private boolean networkCallbackRegistered;
    private boolean lastValidatedInternet;
    private boolean isRecognitionInProgress;
    private boolean textToSpeechInitialized;
    private boolean hindiTtsWarningShown;
    private boolean autoDetectionNoticeShown;
    private String selectedLanguage = LANGUAGE_AUTO;
    private String currentResponseLanguage = LANGUAGE_ENGLISH;
    private String detectedSpeechLocale;
    private int recognitionGeneration;
    private int responseGeneration;
    private int speechSequence;
    private volatile String activeUtteranceId;
    private volatile int activeSpeechAudioFormat = AudioFormat.ENCODING_PCM_16BIT;
    private String pendingContactName;
    private String pendingMessageBody;
    private boolean pendingContactActionIsCall;
    private boolean pendingContactActionIsSearch;
    private boolean pendingTorchState;
    private boolean wakeWordModelOperationActive;
    private boolean pendingWakeRecognition;
    private String pendingRecognizedCommand;
    private String pendingRecognizedLanguage;
    private boolean pendingAccessibilityCommand;
    private volatile boolean activityVisible;
    private boolean conversationListeningSuspended;
    private boolean pendingListeningStart;
    private final ConnectivityManager.NetworkCallback networkCallback =
        new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                refreshNetworkState();
            }

            @Override
            public void onLost(Network network) {
                refreshNetworkState();
            }

            @Override
            public void onCapabilitiesChanged(
                    Network network, NetworkCapabilities capabilities) {
                refreshNetworkState();
            }
        };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        window.setStatusBarColor(Color.rgb(7, 13, 25));
        window.setNavigationBarColor(Color.rgb(7, 13, 25));
        window.getDecorView().setSystemUiVisibility(0);
        setContentView(R.layout.activity_main);
        pendingRecognizedCommand = getIntent() == null
            ? null
            : getIntent().getStringExtra(
                WakeWordService.EXTRA_RECOGNIZED_COMMAND
            );
        pendingRecognizedLanguage = getIntent() == null
            ? null
            : getIntent().getStringExtra(
                WakeWordService.EXTRA_DETECTED_LANGUAGE
            );
        pendingAccessibilityCommand = getIntent() != null
            && getIntent().getBooleanExtra(
                WakeWordService.EXTRA_ACCESSIBILITY_COMMAND,
                false
            );
        pendingWakeRecognition = getIntent() != null
            && getIntent().getBooleanExtra(
                WakeWordService.EXTRA_START_LISTENING,
                false
            );

        chatContainer = findViewById(R.id.chat_container);
        chatScrollView = findViewById(R.id.chat_scroll_view);
        messageInput = findViewById(R.id.message_input);
        statusLabel = findViewById(R.id.status_label);
        voiceStatusLabel = findViewById(R.id.voice_status_label);
        modelStatusLabel = findViewById(R.id.model_status_label);
        wakeWordStatusLabel = findViewById(R.id.wake_word_status_label);
        statusDot = findViewById(R.id.status_dot);
        soundWave = findViewById(R.id.sound_wave);
        alwaysListeningSwitch = findViewById(R.id.always_listening_switch);
        selectedLanguage = getSharedPreferences(
            LANGUAGE_PREFERENCES,
            MODE_PRIVATE
        ).getString(LANGUAGE_MODE_KEY, LANGUAGE_AUTO);
        if (!isValidLanguageMode(selectedLanguage)) {
            selectedLanguage = LANGUAGE_AUTO;
        }
        currentResponseLanguage = responseLanguageForMode();
        restoreChatHistory();
        if (!BuildConfig.ALEX_AI_BACKEND_URL.trim().isEmpty()) {
            if (BuildConfig.ALEX_AI_FIREBASE_API_KEY.trim().isEmpty()
                    || BuildConfig.ALEX_AI_FIREBASE_APP_ID.trim().isEmpty()
                    || BuildConfig.ALEX_AI_FIREBASE_PROJECT_ID.trim().isEmpty()) {
                remoteAiConfigurationError =
                    "Firebase configuration is missing. Set "
                        + "alexAiFirebaseApiKey, alexAiFirebaseAppId, and "
                        + "alexAiFirebaseProjectId in your user-level Gradle "
                        + "properties, then rebuild.";
            } else {
                try {
                    FirebaseApp firebaseApp = FirebaseApp.initializeApp(this);
                    if (firebaseApp == null) {
                        throw new IllegalStateException(
                            "Firebase could not initialize with the provided "
                                + "configuration."
                        );
                    }
                    if (!BuildConfig.ALEX_AI_FIREBASE_API_KEY.equals(
                                firebaseApp.getOptions().getApiKey())
                            || !BuildConfig.ALEX_AI_FIREBASE_APP_ID.equals(
                                firebaseApp.getOptions().getApplicationId())
                            || !BuildConfig.ALEX_AI_FIREBASE_PROJECT_ID.equals(
                                firebaseApp.getOptions().getProjectId())) {
                        throw new IllegalStateException(
                            "Firebase Gradle properties do not match "
                                + "app/google-services.json."
                        );
                    }
                    remoteAiProvider = new RemoteAiProvider(
                        BuildConfig.ALEX_AI_BACKEND_URL,
                        FirebaseAuth.getInstance(firebaseApp)
                    );
                } catch (IllegalArgumentException | IllegalStateException exception) {
                    remoteAiConfigurationError = exception.getMessage();
                    Log.e(
                        "MainActivity",
                        "Online AI authentication configuration is invalid.",
                        exception
                    );
                }
            }
        }
        wakeWordModelManager = new WakeWordModelManager(this);
        wakeWordButton = findViewById(R.id.wake_word_button);
        wakeWordButton.setOnClickListener(v -> onWakeWordButtonClicked());
        alwaysListeningSwitch.setChecked(getSharedPreferences(
            AI_MODE_PREFERENCES,
            MODE_PRIVATE
        ).getBoolean(ALWAYS_LISTENING_KEY, false));
        alwaysListeningSwitch.setOnCheckedChangeListener(
            (button, enabled) -> onAlwaysListeningChanged(enabled)
        );
        updateWakeWordUi();
        activateSelectedAiMode();

        listenButton = findViewById(R.id.listen_button);
        Button sendButton = findViewById(R.id.send_button);
        listenButton.setOnClickListener(v -> {
            if (isRecognitionInProgress) {
                cancelRecognition();
                updateStatus("Ready");
            } else {
                conversationListeningSuspended = false;
                startListening();
            }
        });
        sendButton.setOnClickListener(v -> sendTypedMessage());
        messageInput.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendTypedMessage();
                return true;
            }
            return false;
        });

        alexVoice = new TextToSpeech(this, result -> {
            if (result == TextToSpeech.SUCCESS) {
                textToSpeechInitialized = true;
                hindiTtsWarningShown = false;
                updateTtsStatusLabel();
                alexVoice.setOnUtteranceProgressListener(
                    new UtteranceProgressListener() {
                        @Override
                        public void onStart(String utteranceId) {
                            runOnUiThread(() -> {
                                if (utteranceId.equals(activeUtteranceId)) {
                                    updateStatus("Speaking");
                                }
                            });
                        }

                        @Override
                        public void onBeginSynthesis(
                                String utteranceId,
                                int sampleRateInHz,
                                int audioFormat,
                                int channelCount) {
                            if (utteranceId != null
                                    && utteranceId.equals(activeUtteranceId)) {
                                activeSpeechAudioFormat = audioFormat;
                            }
                        }

                        @Override
                        public void onAudioAvailable(
                                String utteranceId, byte[] audio) {
                            if (utteranceId == null
                                    || !utteranceId.equals(activeUtteranceId)
                                    || audio == null || !activityVisible) {
                                return;
                            }
                            float level = speechAudioLevel(
                                audio,
                                activeSpeechAudioFormat
                            );
                            if (Float.isNaN(level)) {
                                return;
                            }
                            runOnUiThread(() -> {
                                if (activityVisible
                                        && utteranceId.equals(activeUtteranceId)) {
                                    setVoiceAudioLevel(level);
                                }
                            });
                        }

                        @Override
                        public void onDone(String utteranceId) {
                            runOnUiThread(() -> {
                                if (utteranceId.equals(activeUtteranceId)) {
                                    finishSpeechUtterance();
                                }
                            });
                        }

                        @Override
                        public void onError(String utteranceId) {
                            runOnUiThread(() -> {
                                if (utteranceId.equals(activeUtteranceId)) {
                                    failSpeechUtterance();
                                }
                            });
                        }

                    }
                );
                if (LANGUAGE_HINDI.equals(selectedLanguage)
                        && !hasTtsVoice(Locale.forLanguageTag("hi-IN"),
                            true)) {
                    showHindiTtsUnavailable();
                }
                currentResponseLanguage = responseLanguageForMode();
                if (pendingRecognizedCommand != null || pendingWakeRecognition) {
                    return;
                }
                String greeting = localizeReply(
                    "Hello! I am Alex. How can I help you?",
                    currentResponseLanguage
                );
                speakReply(greeting);
            } else {
                updateStatus("Ready");
                Toast.makeText(
                    this,
                    "Text-to-speech is unavailable. Replies will appear in chat.",
                    Toast.LENGTH_LONG
                ).show();
            }
        });

    }

    private boolean isValidLanguageMode(String language) {
        return LANGUAGE_AUTO.equals(language)
            || LANGUAGE_HINDI.equals(language)
            || LANGUAGE_ENGLISH.equals(language)
            || LANGUAGE_HINGLISH.equals(language);
    }

    private void activateSelectedAiMode() {
        if (remoteAiProvider != null && hasValidatedInternet()) {
            aiProvider = remoteAiProvider;
            updateAiState();
            return;
        }
        aiProvider = null;
        updateAiState();
    }

    private void updateAiState() {
        if (modelStatusLabel == null) {
            return;
        }
        if (remoteAiProvider != null && hasValidatedInternet()) {
            modelStatusLabel.setText(remoteAiResponded
                ? "Online AI"
                : "Connecting");
        } else if (!hasValidatedInternet()) {
            modelStatusLabel.setText("Offline / Not connected");
        } else if (remoteAiProvider == null) {
            modelStatusLabel.setText("Online AI not configured");
        } else {
            modelStatusLabel.setText("Online AI unavailable");
        }
        updateWakeWordUi();
    }

    private void refreshNetworkState() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            boolean available = hasValidatedInternet();
            if (available != lastValidatedInternet) {
                lastValidatedInternet = available;
                remoteAiResponded = false;
                remoteAiFailed = false;
                activateSelectedAiMode();
                if (!available) {
                    setAlwaysListeningEnabled(false);
                    updateStatus("Offline");
                    Toast.makeText(
                        MainActivity.this,
                        "Offline / Not connected. Internet or backend access is unavailable.",
                        Toast.LENGTH_SHORT
                    ).show();
                }
            }
        });
    }

    private void registerNetworkCallback() {
        if (networkCallbackRegistered) {
            return;
        }
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        if (manager == null) {
            updateAiState();
            return;
        }
        lastValidatedInternet = hasValidatedInternet();
        try {
            manager.registerDefaultNetworkCallback(networkCallback);
            networkCallbackRegistered = true;
        } catch (RuntimeException exception) {
            Log.w("MainActivity", "Network change notifications are unavailable.",
                exception);
        }
        updateAiState();
    }

    private void unregisterNetworkCallback() {
        if (!networkCallbackRegistered) {
            return;
        }
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        if (manager != null) {
            try {
                manager.unregisterNetworkCallback(networkCallback);
            } catch (IllegalArgumentException exception) {
                Log.w("MainActivity", "Network callback was already removed.",
                    exception);
            }
        }
        networkCallbackRegistered = false;
    }

    private void onWakeWordButtonClicked() {
        if (WakeWordService.isRunning()) {
            setAlwaysListeningEnabled(false);
            updateWakeWordUi();
            return;
        }
        if (!alwaysListeningSwitch.isChecked()) {
            setAlwaysListeningEnabled(true);
            return;
        }
        File modelDirectory = wakeWordModelManager.getModelDirectoryIfPresent();
        if (modelDirectory != null) {
            requestWakeWordPermissionsAndStart();
        } else {
            showWakeWordSetupDialog();
        }
    }

    private void onAlwaysListeningChanged(boolean enabled) {
        getSharedPreferences(AI_MODE_PREFERENCES, MODE_PRIVATE)
            .edit()
            .putBoolean(ALWAYS_LISTENING_KEY, enabled)
            .apply();
        if (enabled) {
            if (!isOnlineAiAvailable()) {
                setAlwaysListeningEnabled(false);
                updateStatus("Offline");
                Toast.makeText(
                    this,
                    "Always Listening is unavailable while Offline / Not connected.",
                    Toast.LENGTH_LONG
                ).show();
                return;
            }
            conversationListeningSuspended = false;
            if (wakeWordModelManager.getModelDirectoryIfPresent() == null) {
                showWakeWordSetupDialog();
            } else {
                requestWakeWordPermissionsAndStart();
            }
            return;
        }
        conversationListeningSuspended = false;
        cancelRecognition();
        WakeWordService.stop(this);
        updateWakeWordUi();
    }

    private void setAlwaysListeningEnabled(boolean enabled) {
        if (alwaysListeningSwitch != null
                && alwaysListeningSwitch.isChecked() != enabled) {
            alwaysListeningSwitch.setChecked(enabled);
        } else {
            onAlwaysListeningChanged(enabled);
        }
    }

    private void showWakeWordSetupDialog() {
        String details = "Offline English wake-word model: "
            + WakeWordModelManager.MODEL_NAME
            + "\nDownload size: 17,626,723 bytes (about 16.8 MiB)"
            + "\nKeep at least 45 MiB free for installation."
            + "\n\nAfter setup, detection runs locally in a microphone "
            + "foreground service. Android shows an ongoing notification; "
            + "audio is not saved or sent. Say “Alex”, “Hey Alex” or "
            + "“Hello Alex”. When Alex is visible it starts voice input "
            + "directly; in the background Android may require you to tap "
            + "the wake notification before voice input can start."
            + "\n\nThe first setup requires internet to download the model. "
            + "Detection is English-focused and may miss wake words with "
            + "some accents or in noisy rooms. For Realme, allow Alex.ai "
            + "background activity in Battery settings; menu names vary by "
            + "Realme UI version. Android can still stop background work.";
        new AlertDialog.Builder(this)
            .setTitle("Set up offline wake word")
            .setMessage(details)
            .setPositiveButton("Download & enable", (dialog, which) ->
                startWakeWordModelDownload())
            .setNegativeButton("Not now", (dialog, which) ->
                setAlwaysListeningEnabled(false))
            .setOnCancelListener(dialog ->
                setAlwaysListeningEnabled(false))
            .show();
    }

    private void startWakeWordModelDownload() {
        if (wakeWordModelOperationActive) {
            return;
        }
        wakeWordModelOperationActive = true;
        showWakeWordProgressDialog();
        wakeWordModelManager.download(new WakeWordModelManager.Listener() {
            @Override
            public void onProgress(long downloadedBytes, long totalBytes) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()
                            || wakeWordProgressBar == null
                            || wakeWordProgressLabel == null) {
                        return;
                    }
                    int progress = (int) Math.min(
                        1000L,
                        downloadedBytes * 1000L / totalBytes
                    );
                    wakeWordProgressBar.setProgress(progress);
                    wakeWordProgressLabel.setText(
                        formatModelSize(downloadedBytes) + " / "
                            + formatModelSize(totalBytes)
                    );
                });
            }

            @Override
            public void onInstalled(File modelDirectory) {
                runOnUiThread(() -> {
                    wakeWordModelOperationActive = false;
                    dismissWakeWordProgressDialog();
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    Toast.makeText(
                        MainActivity.this,
                        "Verified offline wake-word model installed.",
                        Toast.LENGTH_LONG
                    ).show();
                    requestWakeWordPermissionsAndStart();
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    wakeWordModelOperationActive = false;
                    dismissWakeWordProgressDialog();
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    updateWakeWordUi();
                    new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Wake-word model installation")
                        .setMessage(message)
                        .setPositiveButton("OK", null)
                        .show();
                });
            }
        });
    }

    private void showWakeWordProgressDialog() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(20);
        content.setPadding(padding, padding, padding, dp(8));

        wakeWordProgressLabel = new TextView(this);
        wakeWordProgressLabel.setText("Preparing wake-word model...");
        wakeWordProgressLabel.setTextColor(Color.rgb(226, 236, 249));
        wakeWordProgressLabel.setTextSize(14);
        content.addView(wakeWordProgressLabel);

        wakeWordProgressBar = new ProgressBar(
            this,
            null,
            android.R.attr.progressBarStyleHorizontal
        );
        wakeWordProgressBar.setMax(1000);
        LinearLayout.LayoutParams progressParams =
            new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(12)
            );
        progressParams.topMargin = dp(14);
        content.addView(wakeWordProgressBar, progressParams);

        wakeWordProgressDialog = new AlertDialog.Builder(this)
            .setTitle("Downloading wake-word model")
            .setView(content)
            .setNegativeButton("Pause", (dialog, which) ->
                wakeWordModelManager.cancel())
            .create();
        wakeWordProgressDialog.setOnCancelListener(dialog ->
            wakeWordModelManager.cancel());
        wakeWordProgressDialog.show();
    }

    private void dismissWakeWordProgressDialog() {
        if (wakeWordProgressDialog != null
                && wakeWordProgressDialog.isShowing()) {
            wakeWordProgressDialog.dismiss();
        }
        wakeWordProgressDialog = null;
        wakeWordProgressBar = null;
        wakeWordProgressLabel = null;
    }

    private void requestWakeWordPermissionsAndStart() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                new String[]{Manifest.permission.RECORD_AUDIO},
                WAKE_WORD_RECORD_AUDIO_REQUEST
            );
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                new String[]{Manifest.permission.POST_NOTIFICATIONS},
                WAKE_WORD_NOTIFICATION_REQUEST
            );
            return;
        }
        android.app.NotificationManager notificationManager =
            getSystemService(android.app.NotificationManager.class);
        if (notificationManager == null
                || !notificationManager.areNotificationsEnabled()) {
            new AlertDialog.Builder(this)
                .setTitle("Notifications are disabled")
                .setMessage(
                    "Alex needs an ongoing notification while listening and "
                        + "a notification when the wake word is detected. "
                        + "Enable Alex.ai notifications in system settings "
                        + "before starting background listening."
                )
                .setPositiveButton("Open settings", (dialog, which) -> {
                    Intent settingsIntent;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        settingsIntent = new Intent(
                            Settings.ACTION_APP_NOTIFICATION_SETTINGS
                        ).putExtra(
                            Settings.EXTRA_APP_PACKAGE,
                            getPackageName()
                        );
                    } else {
                        settingsIntent = new Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + getPackageName())
                        );
                    }
                    startActivity(settingsIntent);
                })
                .setNegativeButton("Cancel", (dialog, which) ->
                    setAlwaysListeningEnabled(false))
                .show();
            return;
        }
        File modelDirectory = wakeWordModelManager.getModelDirectoryIfPresent();
        if (modelDirectory == null) {
            showWakeWordSetupDialog();
            return;
        }
        try {
            WakeWordService.prepareNotificationChannels(this);
            WakeWordService.start(this, modelDirectory);
            getSharedPreferences(AI_MODE_PREFERENCES, MODE_PRIVATE)
                .edit()
                .putBoolean(ALWAYS_LISTENING_KEY, true)
                .apply();
            wakeWordStatusLabel.setText("Starting wake-word listening...");
            wakeWordButton.setText("TURN OFF");
            wakeWordButton.postDelayed(this::updateWakeWordUi, 500);
        } catch (RuntimeException exception) {
            Toast.makeText(
                this,
                "Could not start wake-word listening: "
                    + exception.getMessage(),
                Toast.LENGTH_LONG
            ).show();
            updateWakeWordUi();
        }
    }

    private void updateWakeWordUi() {
        if (wakeWordButton == null || wakeWordStatusLabel == null) {
            return;
        }
        if (!isOnlineAiAvailable()) {
            WakeWordService.stop(this);
            wakeWordStatusLabel.setText("Wake word inactive • Offline / Not connected");
            wakeWordButton.setText("ENABLE WAKE");
            if (alwaysListeningSwitch != null
                    && alwaysListeningSwitch.isChecked()) {
                alwaysListeningSwitch.setChecked(false);
            }
            return;
        }
        boolean listening = WakeWordService.isRunning();
        if (listening) {
            wakeWordStatusLabel.setText("Wake-word standby • on-device");
            wakeWordButton.setText("TURN OFF");
        } else if (wakeWordModelManager != null
                && wakeWordModelManager.getModelDirectoryIfPresent() != null) {
            wakeWordStatusLabel.setText("Wake word ready • Alex / Hey Alex");
            wakeWordButton.setText("ENABLE WAKE");
        } else {
            wakeWordStatusLabel.setText("Wake word model not installed");
            wakeWordButton.setText("SET UP WAKE");
        }
    }

    private void stopWakeWordService() {
        if (WakeWordService.isRunning()) {
            WakeWordService.stop(this);
            updateWakeWordUi();
        }
    }

    @Override
    public void onWakeWordDetected(String keyword) {
        if (!activityVisible || listenButton == null) {
            return;
        }
        updateWakeWordUi();
        pendingWakeRecognition = false;
        conversationListeningSuspended = false;
        setListening(true);
        updateStatus("Listening");
    }

    @Override
    public boolean isActivityVisible() {
        return activityVisible && !isFinishing() && !isDestroyed();
    }

    @Override
    public void onCommandRecognitionStarted() {
        if (isActivityVisible()) {
            setListening(true);
            updateStatus("Listening");
        }
    }

    @Override
    public void onOnDeviceRecognitionUnavailable() {
        setListening(false);
        updateStatus("Ready");
        if (isActivityVisible()) {
            Toast.makeText(
                this,
                "On-device speech recognition is unavailable. Tap the mic to use the configured speech option.",
                Toast.LENGTH_LONG
            ).show();
        }
    }

    @Override
    public void onVoiceCommandRecognized(
            String command, String detectedLanguage) {
        setListening(false);
        if (command == null || command.trim().isEmpty()) {
            return;
        }
        if (isFinishing() || isDestroyed()) {
            WakeWordService.postCommandNotification(
                this,
                command,
                isAccessibilityVoiceCommand(command, false),
                detectedLanguage
            );
            return;
        }
        if (isAccessibilityVoiceCommand(command, false)) {
            if (!isAccessibilityServiceEnabled()) {
                WakeWordService.postCommandNotification(
                    this,
                    command,
                    true,
                    detectedLanguage
                );
                return;
            }
            processRecognizedCommand(command, true, detectedLanguage);
            return;
        }
        if (!activityVisible && !canProcessCommandInBackground(command)) {
            WakeWordService.postCommandNotification(
                this,
                command,
                false,
                detectedLanguage
            );
            return;
        }
        processRecognizedCommand(command, false, detectedLanguage);
    }

    private boolean canProcessCommandInBackground(String command) {
        String normalized = normalizeCommand(command);
        if (containsAny(normalized, "stop listening", "pause listening",
                "start listening", "resume listening")) {
            return true;
        }
        return !containsAny(normalized,
            "call ", "dial ", "phone ", "send ", "message ", "text ",
            "sms ", "open ", "launch ", "start ", "search ", "play ",
            "alarm", "reminder", "flashlight", "torch", "turn on ",
            "turn off ", "enable ", "disable ", "navigate ", "directions ",
            "camera", "contacts", "bluetooth", " wi-fi", " wifi", "volume",
            "brightness", "whatsapp", "settings"
        );
    }

    private void processRecognizedCommand(String command) {
        processRecognizedCommand(
            command,
            pendingAccessibilityCommand,
            pendingRecognizedLanguage
        );
    }

    private void processRecognizedCommand(
            String command, boolean forceAccessibilityCommand) {
        processRecognizedCommand(
            command,
            forceAccessibilityCommand,
            pendingRecognizedLanguage
        );
    }

    private void processRecognizedCommand(
            String command,
            boolean forceAccessibilityCommand,
            String detectedLanguage) {
        pendingRecognizedCommand = null;
        pendingRecognizedLanguage = null;
        pendingAccessibilityCommand = false;
        addMessage(command, true);
        currentResponseLanguage = resolveResponseLanguage(
            command,
            detectedLanguage
        );
        if (handleAccessibilityVoiceCommand(
                command,
                forceAccessibilityCommand)) {
            return;
        }
        updateStatus("Processing");
        handleCommand(command, detectedLanguage);
    }

    private boolean handleAccessibilityVoiceCommand(
            String command, boolean forceAccessibilityCommand) {
        if (!isAccessibilityVoiceCommand(
                command,
                forceAccessibilityCommand)) {
            return false;
        }
        if (!isAccessibilityServiceEnabled()) {
            showAccessibilitySetupDialog();
            return true;
        }
        if (!AppControlAccessibilityService.isConnected()) {
            replyAndSpeak(
                "Alex app control is enabled but not connected. Reopen Accessibility settings and try again."
            );
            return true;
        }

        String spoken = command.trim().replaceFirst(
            "(?i)^(?:hey\\s+|hello\\s+)?alex[,:\\s]*",
            ""
        );
        Matcher chatMatcher = Pattern.compile(
            "^(?:please\\s+)?(?:open|select)\\s+(.+?)(?:'s)?\\s+"
                + "(?:chat|conversation)$",
            Pattern.CASE_INSENSITIVE
        ).matcher(spoken);
        Matcher searchMatcher = Pattern.compile(
            "^(?:please\\s+)?(?:search for|find)\\s+(.+)$",
            Pattern.CASE_INSENSITIVE
        ).matcher(spoken);
        Matcher typeMatcher = Pattern.compile(
            "^(?:please\\s+)?type\\s+(.+)$",
            Pattern.CASE_INSENSITIVE
        ).matcher(spoken);

        AppControlAccessibilityService.Result result;
        if (chatMatcher.matches()) {
            result = AppControlAccessibilityService.clickUniqueText(
                chatMatcher.group(1).trim()
            );
        } else if (searchMatcher.matches()) {
            result = AppControlAccessibilityService.setSearchQuery(
                searchMatcher.group(1).trim()
            );
        } else if (typeMatcher.matches()) {
            result = AppControlAccessibilityService.typeInFocusedField(
                typeMatcher.group(1)
            );
        } else if (containsAny(normalizeCommand(command),
                "what is on screen", "what's on screen", "read the screen",
                "read screen", "screen par kya hai")) {
            result = AppControlAccessibilityService.readVisibleText();
            if (result.success) {
                updateStatus("Speaking");
                speakReply(result.message);
                return true;
            }
        } else if (containsAny(normalizeCommand(command),
                "scroll down", "neeche scroll")) {
            result = AppControlAccessibilityService.scroll(true);
        } else if (containsAny(normalizeCommand(command),
                "scroll up", "upar scroll")) {
            result = AppControlAccessibilityService.scroll(false);
        } else if (containsAny(normalizeCommand(command), "go back", "back")) {
            result = AppControlAccessibilityService.goBack();
        } else {
            result = AppControlAccessibilityService.requestSendConfirmation(this);
        }
        replyAndSpeak(result.message);
        return true;
    }

    private boolean isAccessibilityVoiceCommand(
            String command, boolean forceAccessibilityCommand) {
        if (!forceAccessibilityCommand && activityVisible) {
            return false;
        }
        String normalized = normalizeCommand(command);
        return Pattern.compile(
                "^(?:please\\s+)?(?:open|select)\\s+.+\\s+"
                    + "(?:'s\\s+)?(?:chat|conversation)$")
                .matcher(normalized).matches()
            || Pattern.compile(
                "^(?:please\\s+)?(?:search for|find)\\s+.+$")
                .matcher(normalized).matches()
            || Pattern.compile("^(?:please\\s+)?type\\s+.+$")
                .matcher(normalized).matches()
            || containsAny(normalized,
                "what is on screen", "what's on screen", "read the screen",
                "read screen", "screen par kya hai", "scroll down",
                "neeche scroll", "scroll up", "upar scroll", "go back",
                "send it", "send that", "send this")
            || "back".equals(normalized);
    }

    private boolean isAccessibilityServiceEnabled() {
        String enabledServices = Settings.Secure.getString(
            getContentResolver(),
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        );
        if (enabledServices == null) {
            return false;
        }
        ComponentName target = new ComponentName(
            this,
            AppControlAccessibilityService.class
        );
        for (String flattened : enabledServices.split(":")) {
            ComponentName enabled = ComponentName.unflattenFromString(flattened);
            if (target.equals(enabled)) {
                return true;
            }
        }
        return false;
    }

    private void showAccessibilitySetupDialog() {
        new AlertDialog.Builder(this)
            .setTitle("Enable optional app control")
            .setMessage(
                "Alex can read visible labels and perform only the app action "
                    + "you request. Screen text is read only for an explicit "
                    + "screen-reading command. Sending requires a separate "
                    + "confirmation. Enable Alex app control manually in "
                    + "Accessibility settings; you can turn it off there."
            )
            .setPositiveButton("Open Accessibility settings", (dialog, which) -> {
                try {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                } catch (ActivityNotFoundException | SecurityException exception) {
                    Toast.makeText(
                        this,
                        "Could not open Accessibility settings: "
                            + exception.getMessage(),
                        Toast.LENGTH_LONG
                    ).show();
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private boolean isAlwaysListeningEnabled() {
        return getSharedPreferences(AI_MODE_PREFERENCES, MODE_PRIVATE)
            .getBoolean(ALWAYS_LISTENING_KEY, false);
    }

    private void startWakeWordServiceIfAllowed() {
        if (!isOnlineAiAvailable()
                || !isAlwaysListeningEnabled()
                || WakeWordService.isRunning()
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        android.app.NotificationManager notificationManager =
            getSystemService(android.app.NotificationManager.class);
        if (notificationManager == null
                || !notificationManager.areNotificationsEnabled()) {
            return;
        }
        File directory = wakeWordModelManager.getModelDirectoryIfPresent();
        if (directory == null) {
            return;
        }
        try {
            WakeWordService.prepareNotificationChannels(this);
            WakeWordService.start(this, directory);
            updateWakeWordUi();
        } catch (RuntimeException exception) {
            wakeWordStatusLabel.setText("Wake-word service unavailable");
            Toast.makeText(
                this,
                "Android could not restart wake-word listening: "
                    + exception.getMessage(),
                Toast.LENGTH_LONG
            ).show();
        }
    }

    private String formatModelSize(long bytes) {
        return String.format(
            Locale.ROOT,
            "%.1f MiB",
            bytes / (1024.0 * 1024.0)
        );
    }

    private String responseLanguageForMode() {
        if (LANGUAGE_HINDI.equals(selectedLanguage)) {
            return LANGUAGE_HINDI;
        }
        if (LANGUAGE_ENGLISH.equals(selectedLanguage)) {
            return LANGUAGE_ENGLISH;
        }
        if (LANGUAGE_HINGLISH.equals(selectedLanguage)) {
            return LANGUAGE_HINGLISH;
        }
        return LANGUAGE_ENGLISH;
    }

    private String recognitionLocaleForMode() {
        if (LANGUAGE_HINDI.equals(selectedLanguage)) {
            return "hi-IN";
        }
        if (LANGUAGE_ENGLISH.equals(selectedLanguage)
                || LANGUAGE_HINGLISH.equals(selectedLanguage)) {
            return "en-IN";
        }
        return "en-IN";
    }

    private void configureAutomaticRecognition(Intent intent) {
        if (Build.VERSION.SDK_INT < 34
                || (!LANGUAGE_AUTO.equals(selectedLanguage)
                    && !LANGUAGE_HINGLISH.equals(selectedLanguage))) {
            return;
        }
        intent.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true);
        intent.putExtra(
            RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH,
            RecognizerIntent.LANGUAGE_SWITCH_BALANCED
        );
        ArrayList<String> allowedLanguages = new ArrayList<>(
            Arrays.asList("hi-IN", "en-IN")
        );
        intent.putStringArrayListExtra(
            RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,
            new ArrayList<>(allowedLanguages)
        );
        intent.putStringArrayListExtra(
            RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES,
            allowedLanguages
        );
    }

    private boolean isSupportedSpeechLanguage(String languageTag) {
        if (languageTag == null) {
            return false;
        }
        String language = Locale.forLanguageTag(languageTag).getLanguage();
        return "hi".equals(language) || "en".equals(language);
    }

    private void startListening() {
        if (isRecognitionInProgress || pendingListeningStart || !activityVisible) {
            return;
        }
        if (!isOnlineAiAvailable()) {
            updateStatus("Offline");
            setAlwaysListeningEnabled(false);
            replyAndSpeak(localizeReply(
                "Offline / Not connected. Voice chat is unavailable until internet and the AI backend are available.",
                currentResponseLanguage
            ));
            return;
        }
        if (WakeWordService.isRunning()) {
            WakeWordService.stop(this);
            updateWakeWordUi();
            pendingListeningStart = true;
            listenButton.postDelayed(() -> {
                pendingListeningStart = false;
                if (activityVisible) {
                    startListening();
                }
            }, 400);
            return;
        }
        if (!getSharedPreferences(AI_MODE_PREFERENCES, MODE_PRIVATE)
                    .getBoolean(ONLINE_SPEECH_CONSENT_KEY, false)) {
            new AlertDialog.Builder(this)
                .setTitle("Online speech recognition")
                .setMessage(
                    "The Android speech service may process voice audio "
                        + "remotely. Alex.ai does not record or upload the "
                        + "microphone audio itself. Continue with online "
                        + "speech recognition?"
                )
                .setPositiveButton("Continue", (dialog, which) -> {
                    getSharedPreferences(AI_MODE_PREFERENCES, MODE_PRIVATE)
                        .edit()
                        .putBoolean(ONLINE_SPEECH_CONSENT_KEY, true)
                        .apply();
                    startListening();
                })
                .setNegativeButton("Cancel", (dialog, which) ->
                    updateStatus("Ready"))
                .show();
            return;
        }
        currentResponseLanguage = responseLanguageForMode();
        if (LANGUAGE_AUTO.equals(selectedLanguage)
                && Build.VERSION.SDK_INT < 34
                && !autoDetectionNoticeShown) {
            autoDetectionNoticeShown = true;
            Toast.makeText(
                this,
                "Auto detection depends on your installed speech service on "
                    + "this Android version. Select Hindi or English if results "
                    + "are inaccurate.",
                Toast.LENGTH_LONG
            ).show();
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            updateStatus("Error");
            replyAndSpeak(localizeReply(
                "Speech recognition is not available on this device.",
                currentResponseLanguage
            ));
            return;
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                new String[]{Manifest.permission.RECORD_AUDIO},
                RECORD_AUDIO_REQUEST
            );
            return;
        }

        responseGeneration++;
        currentResponseLanguage = responseLanguageForMode();
        detectedSpeechLocale = null;
        if (alexVoice != null) {
            activeUtteranceId = null;
            alexVoice.stop();
        }
        if (recognizer != null) {
            recognizer.destroy();
        }

        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        } catch (RuntimeException exception) {
            setListening(false);
            updateStatus("Error");
            replyAndSpeak(localizeReply(
                "Speech recognition could not start: " + exception.getMessage(),
                currentResponseLanguage
            ));
            return;
        }
        final int generation = ++recognitionGeneration;
        isRecognitionInProgress = true;
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {
                if (!isCurrentRecognition(generation)) {
                    return;
                }
                setListening(true);
                updateStatus("Listening");
            }

            @Override
            public void onResults(Bundle results) {
                if (!isCurrentRecognition(generation)) {
                    return;
                }
                isRecognitionInProgress = false;
                recognitionGeneration++;
                setListening(false);
                ArrayList<String> matches = results.getStringArrayList(
                    SpeechRecognizer.RESULTS_RECOGNITION
                );
                if (matches != null && !matches.isEmpty()) {
                    String question = matches.get(0);
                    addMessage(question, true);
                    updateStatus("Processing");
                    String resultLanguage =
                        results.getString(SpeechRecognizer.DETECTED_LANGUAGE);
                    handleCommand(
                        question,
                        resultLanguage == null ? detectedSpeechLocale : resultLanguage
                    );
                } else {
                    updateStatus("Ready");
                    if (isAlwaysListeningEnabled()) {
                        conversationListeningSuspended = true;
                        startWakeWordServiceIfAllowed();
                    }
                }
            }

            @Override
            public void onError(int error) {
                if (!isCurrentRecognition(generation)) {
                    return;
                }
                isRecognitionInProgress = false;
                recognitionGeneration++;
                setListening(false);
                if (isAlwaysListeningEnabled()) {
                    conversationListeningSuspended = true;
                    if (error == SpeechRecognizer.ERROR_NO_MATCH
                            || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        updateStatus("Ready");
                        startWakeWordServiceIfAllowed();
                        return;
                    }
                }
                updateStatus("Error");
                if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED
                        || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
                    String language = recognitionLocaleForMode().startsWith("hi")
                        ? "Hindi"
                        : "English (India)";
                    replyAndSpeak(localizeReply(
                        language + " speech recognition is unavailable. "
                            + "Install its speech data or choose another language.",
                        currentResponseLanguage
                    ));
                } else {
                    replyAndSpeak(localizeReply(
                        "I couldn't catch that. Please try speaking again.",
                        currentResponseLanguage
                    ));
                }
            }

            @Override
            public void onBeginningOfSpeech() {
                if (!isCurrentRecognition(generation)) {
                    return;
                }
                setListening(true);
            }

            @Override
            public void onRmsChanged(float rmsdB) {
                if (!isCurrentRecognition(generation)) {
                    return;
                }
                float audioLevel = Math.max(0f, Math.min(1f, (rmsdB + 2f) / 30f));
                setVoiceAudioLevel(audioLevel);
            }

            @Override
            public void onBufferReceived(byte[] buffer) {}

            @Override
            public void onEndOfSpeech() {
                if (!isCurrentRecognition(generation)) {
                    return;
                }
                setListening(false);
                updateStatus("Processing");
            }

            @Override
            public void onPartialResults(Bundle partialResults) {}

            @Override
            public void onEvent(int eventType, Bundle params) {}

            @Override
            public void onLanguageDetection(Bundle results) {
                if (!isCurrentRecognition(generation)
                        || !LANGUAGE_AUTO.equals(selectedLanguage)) {
                    return;
                }
                int confidence = results.getInt(
                    SpeechRecognizer.LANGUAGE_DETECTION_CONFIDENCE_LEVEL,
                    SpeechRecognizer.LANGUAGE_DETECTION_CONFIDENCE_LEVEL_UNKNOWN
                );
                String detectedLanguage =
                    results.getString(SpeechRecognizer.DETECTED_LANGUAGE);
                if ((confidence
                        == SpeechRecognizer.LANGUAGE_DETECTION_CONFIDENCE_LEVEL_CONFIDENT
                        || confidence
                        == SpeechRecognizer.LANGUAGE_DETECTION_CONFIDENCE_LEVEL_HIGHLY_CONFIDENT)
                        && isSupportedSpeechLanguage(detectedLanguage)) {
                    detectedSpeechLocale = detectedLanguage;
                }
            }
        });

        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
        );
        String recognitionLanguage = recognitionLocaleForMode();
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, recognitionLanguage);
        intent.putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE,
            recognitionLanguage
        );
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        configureAutomaticRecognition(intent);
        setListening(true);
        updateStatus("Listening");
        try {
            recognizer.startListening(intent);
        } catch (RuntimeException exception) {
            isRecognitionInProgress = false;
            recognitionGeneration++;
            setListening(false);
            updateStatus("Error");
            replyAndSpeak("Voice recognition couldn't start: "
                + exception.getMessage());
        }
    }

    private void sendTypedMessage() {
        String message = messageInput.getText().toString().trim();
        if (message.isEmpty()) {
            return;
        }
        cancelRecognition();
        if (alexVoice != null) {
            activeUtteranceId = null;
            alexVoice.stop();
        }
        messageInput.setText("");
        addMessage(message, true);
        updateStatus("Processing");
        handleCommand(message, null, false);
    }

    private void handleCommand(String command) {
        handleCommand(command, null, true);
    }

    private void handleCommand(String command, String detectedLanguage) {
        handleCommand(command, detectedLanguage, true);
    }

    private void handleCommand(
            String command,
            String detectedLanguage,
            boolean voiceAuthorized) {
        if (!voiceAuthorized && isExternalAppActionRequest(command)) {
            replyAndSpeak(
                "For safety, I only open or control apps after a clear voice "
                    + "command. Please say the command aloud to Alex."
            );
            return;
        }
        int generation = ++responseGeneration;
        if (!isOnlineAiAvailable()) {
            updateStatus("Offline");
            showResponseError(
                generation,
                "Offline / Not connected. Internet or the configured AI backend is unavailable.",
                currentResponseLanguage
            );
            setAlwaysListeningEnabled(false);
            return;
        }
        if (aiProvider != null) {
            aiProvider.cancelCurrent();
        }
        String requestedLanguage = requestedConversationLanguage(command);
        if (requestedLanguage != null) {
            selectedLanguage = requestedLanguage;
            getSharedPreferences(LANGUAGE_PREFERENCES, MODE_PRIVATE)
                .edit()
                .putString(LANGUAGE_MODE_KEY, selectedLanguage)
                .apply();
            currentResponseLanguage = requestedLanguage;
        } else {
            currentResponseLanguage = resolveResponseLanguage(
                command,
                detectedLanguage
            );
        }
        String cmd = normalizeCommand(command);
        if (containsAny(cmd, "stop listening", "pause listening")) {
            conversationListeningSuspended = true;
            cancelRecognition();
            replyAndSpeak(
                "I will pause the conversation. Say “Alex” again to continue."
            );
            return;
        }
        if (containsAny(cmd, "start listening", "resume listening")) {
            conversationListeningSuspended = false;
            replyAndSpeak("I'm listening. What would you like?");
            return;
        }
        if (handleContactCommand(command, cmd)) {
            return;
        }
        if (handleFlashlightCommand(cmd)) {
            return;
        }

        String reply = handleOfflineCommand(command, cmd);
        if (reply == null) {
            requestAiResponse(generation);
            return;
        }

        reply = localizeReply(reply, currentResponseLanguage);
        addMessage(reply, false);
        speakReply(reply);
    }

    private boolean isExternalAppActionRequest(String command) {
        return AppAccessPolicy.requiresVoiceForExternalAction(
            normalizeCommand(command)
        );
    }

    private String requestedConversationLanguage(String text) {
        String normalized = text.toLowerCase(Locale.ROOT);
        if (containsAny(normalized,
                "mujhse hindi mein baat karo",
                "hindi mein baat karo",
                "speak hindi with me",
                "speak hindi",
                "talk to me in hindi",
                "मुझसे हिंदी में बात करो",
                "हिंदी में बात करो")) {
            return LANGUAGE_HINDI;
        }
        if (containsAny(normalized,
                "mujhse english mein baat karo",
                "english mein baat karo",
                "speak english with me",
                "speak english",
                "talk to me in english",
                "मुझसे अंग्रेज़ी में बात करो",
                "अंग्रेज़ी में बात करो")) {
            return LANGUAGE_ENGLISH;
        }
        if (containsAny(normalized,
                "speak hinglish",
                "talk to me in hinglish",
                "hinglish mein baat karo")) {
            return LANGUAGE_HINGLISH;
        }
        return null;
    }

    private String handleOfflineCommand(String original, String cmd) {
        if (containsAny(cmd, "battery", "charge", "kitni battery",
                "battery kitna")) {
            return getBatteryStatus();
        }
        if (containsAny(cmd, "samay", "kitne baje", "what time")
                || Pattern.compile("\\btime\\b").matcher(cmd).find()) {
            String time = new SimpleDateFormat(
                "hh:mm a", Locale.getDefault()
            ).format(new Date());
            return "The time is " + time;
        }
        if (containsAny(cmd, "tareekh", "tarikh", "aaj kya date")
                || Pattern.compile("\\bdate\\b").matcher(cmd).find()) {
            String date = new SimpleDateFormat(
                "dd MMMM yyyy", Locale.getDefault()
            ).format(new Date());
            return "Today's date is " + date;
        }

        if (containsAny(cmd, "volume up", "volume badhao", "awaz badhao")) {
            return adjustVolume(1);
        }
        if (containsAny(cmd, "volume down", "volume kam", "awaz kam")) {
            return adjustVolume(-1);
        }
        if (containsAny(cmd, "mute", "volume band")) {
            return setVolume(0);
        }
        Matcher volumePercent = Pattern.compile(
            "(?:volume|awaz)\\s*(?:to\\s*)?(\\d{1,3})\\s*%"
        ).matcher(cmd);
        if (volumePercent.find()) {
            int percent = Math.max(0, Math.min(100,
                Integer.parseInt(volumePercent.group(1))));
            AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            return setVolume(Math.round(max * percent / 100f));
        }

        if (containsAny(cmd, "wifi settings", "wi-fi settings",
                "wifi kholo", "wi-fi")) {
            return openIntent(new Intent(Settings.ACTION_WIFI_SETTINGS),
                "Opening Wi-Fi settings");
        }
        if (containsAny(cmd, "bluetooth settings", "bluetooth kholo",
                "bluetooth")) {
            return openIntent(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
                "Opening Bluetooth settings");
        }
        if (containsAny(cmd, "location settings", "location kholo",
                "gps settings")) {
            return openIntent(
                new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS),
                "Opening location settings"
            );
        }
        if (containsAny(cmd, "sound settings", "audio settings",
                "sound kholo")) {
            return openIntent(new Intent(Settings.ACTION_SOUND_SETTINGS),
                "Opening sound settings");
        }
        if (containsAny(cmd, "open settings", "settings kholo",
                "setting kholo")) {
            return openIntent(new Intent(Settings.ACTION_SETTINGS),
                "Opening Settings");
        }

        if (containsAny(cmd, "set alarm", "alarm laga", "alarm lagao",
                "alarm set")) {
            return setAlarm(cmd);
        }
        if (containsAny(cmd, "calendar event", "create event",
                "add event", "event schedule", "calendar mein")) {
            Intent intent = new Intent(Intent.ACTION_INSERT)
                .setData(CalendarContract.Events.CONTENT_URI);
            String title = removePhrases(cmd, "create calendar event",
                "create event", "add event", "calendar event",
                "event schedule", "calendar mein", "alex");
            if (!title.isEmpty()) {
                intent.putExtra(CalendarContract.Events.TITLE, title);
            }
            return openIntent(intent, "Opening Calendar to create an event");
        }
        if (containsAny(cmd, "navigate to", "directions to",
                "raasta", "navigation")) {
            String destination = removePhrases(cmd, "navigate to", "directions to",
                "raasta batao", "navigation", "alex");
            if (destination.isEmpty()) {
                destination = " ";
            }
            Intent intent = new Intent(
                Intent.ACTION_VIEW,
                Uri.parse("google.navigation:q=" + Uri.encode(destination))
            );
            if (!canResolve(intent)) {
                intent = new Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("geo:0,0?q=" + Uri.encode(destination))
                );
            }
            return openIntent(intent, "Opening navigation");
        }
        if (containsAny(cmd, "open maps", "maps kholo", "google maps")) {
            return openIntent(
                new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")),
                "Opening Maps"
            );
        }
        if (containsAny(cmd, "search web", "google search", "search for",
                "web par search", "internet par")) {
            String query = removePhrases(cmd, "search web for", "search web",
                "google search for", "google search", "search for",
                "web par search karo", "internet par", "alex");
            return openIntent(
                new Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/search?q="
                        + Uri.encode(query))
                ),
                "Searching the web for " + query
            );
        }
        if (containsAny(cmd, "play music", "music chalao", "gaana chalao",
                "song chalao")) {
            String query = removePhrases(cmd, "play music", "music chalao",
                "gaana chalao", "song chalao", "alex");
            Intent intent = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH);
            intent.putExtra(SearchManager.QUERY, query);
            if (canResolve(intent)) {
                return openIntent(intent, "Opening a music app");
            }
            return launchAppByName("music");
        }
        if (containsAny(cmd, "device info", "phone information",
                "about this phone", "mere phone ki jankari")) {
            return getDeviceInfo();
        }
        if (containsAny(cmd, "open whatsapp", "whatsapp kholo",
                "whatsapp chalao")) {
            return launchPackage("com.whatsapp", "WhatsApp");
        }
        if (containsAny(cmd, "open youtube", "youtube kholo",
                "youtube chalao", "youtube chala")) {
            return launchPackage("com.google.android.youtube", "YouTube");
        }
        if (containsAny(cmd, "open chrome", "chrome kholo",
                "chrome chalao")) {
            return launchPackage("com.android.chrome", "Chrome");
        }
        if (containsAny(cmd, "open google", "google kholo")) {
            return launchPackage(
                "com.google.android.googlequicksearchbox",
                "Google"
            );
        }
        if (containsAny(cmd, "open browser", "browser kholo")) {
            return openIntent(
                new Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com")
                ),
                "Opening your browser"
            );
        }
        if (containsAny(cmd, "open camera", "camera kholo")) {
            return openIntent(new Intent("android.media.action.IMAGE_CAPTURE"),
                "Opening Camera");
        }
        if (containsAny(cmd, "open gallery", "gallery kholo",
                "photos kholo", "open photos")) {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("image/*");
            return openIntent(intent, "Opening Gallery");
        }
        if (containsAny(cmd, "open phone", "phone kholo",
                "open dialer", "dialer kholo")) {
            return openIntent(new Intent(Intent.ACTION_DIAL),
                "Opening Phone Dialer");
        }
        if (containsAny(cmd, "open contacts", "contacts kholo")) {
            return openIntent(
                new Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI),
                "Opening Contacts"
            );
        }
        if (containsAny(cmd, "open messages", "messages kholo",
                "sms kholo")) {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_APP_MESSAGING);
            return openIntent(intent, "Opening Messages");
        }
        if (containsAny(cmd, "open play store", "play store kholo",
                "open playstore")) {
            return launchPackage("com.android.vending", "Play Store");
        }

        if (containsAny(cmd, "open ", "launch ", "start ", "kholo",
                "khol do", "chalao", "chala do")) {
            String appCommand = cmd.replaceFirst(
                "^(?:hello\\s+|hey\\s+|hi\\s+)?alex\\b[,:\\s]*",
                ""
            );
            String appName = removePhrases(appCommand, "open", "launch",
                "start", "please", "kholo", "khol do", "chalao", "chala do",
                "karo", "kar do");
            if (appName.isEmpty() || "app".equals(appName)) {
                return "Which app would you like me to open?";
            }
            return launchAppByName(appName);
        }
        return null;
    }

    private String normalizeCommand(String command) {
        String normalized = command.toLowerCase(Locale.ROOT);
        String[][] hindiWords = {
            {"प्ले स्टोर", "play store"}, {"खोल दीजिए", "kholo"},
            {"चला दो", "chala do"}, {"व्हाट्सएप", "whatsapp"},
            {"यूट्यूब", "youtube"}, {"गूगल", "google"},
            {"ब्लूटूथ", "bluetooth"}, {"फ्लैशलाइट", "flashlight"},
            {"कैलेंडर", "calendar"}, {"नेविगेशन", "navigation"},
            {"नमस्कार", "namaskar"}, {"नमस्ते", "namaste"},
            {"एलेक्स", "alex"}, {"मम्मी", "mummy"},
            {"मैसेज", "message"}, {"संदेश", "message"},
            {"सेटिंग्स", "settings"}, {"लोकेशन", "location"},
            {"बैटरी", "battery"}, {"तारीख", "tareekh"},
            {"अलार्म", "alarm"}, {"लगाओ", "lagao"},
            {"चलाओ", "chalao"}, {"खोलिए", "kholo"},
            {"खोलो", "kholo"}, {"खोल", "kholo"},
            {"चालू", "chalu"}, {"बंद", "band"},
            {"कैमरा", "camera"}, {"गैलरी", "gallery"},
            {"संपर्क", "contacts"},
            {"समय", "samay"}, {"कितनी", "kitni"},
            {"कितना", "kitna"}, {"बजे", "baje"},
            {"आज", "aaj"}, {"क्या", "kya"},
            {"मुझे", "mujhe"}, {"माँ", "maa"},
            {"कैसे", "kaise"}, {"हूँ", "hoon"},
            {"आप", "aap"}, {"तुम", "tum"},
            {"कौन", "kaun"}, {"हैं", "hain"},
            {"हो", "ho"}, {"मैं", "main"},
            {"कॉल", "call"}, {"फोन", "phone"},
            {"करो", "karo"}, {"कीजिए", "karo"},
            {"वाईफाई", "wifi"}, {"सर्च", "search"},
            {"रास्ता", "raasta"}, {"गाना", "gaana"},
            {"म्यूजिक", "music"}, {"ढूंढो", "dhundo"},
            {"खोजो", "khojo"}, {"कृपया", "please"},
            {"भेजो", "bhejo"}, {"भेज", "bhej"},
            {"लगा", "laga"},
            {"इंटरनेट", "internet"}, {"पर", "par"},
            {"बढ़ाओ", "badhao"}, {"आवाज़", "awaz"},
            {"आवाज", "awaz"}, {"कितने", "kitne"},
            {"कम", "kam"},
            {"हेलो", "hello"}, {"हाय", "hi"},
            {"है", "hai"}
        };
        for (String[] word : hindiWords) {
            normalized = normalized.replace(word[0], " " + word[1] + " ");
        }
        return normalized
            .replaceAll("[!?.,।]", " ")
            .replaceAll("^\\s*(hey\\s+)?alex[,: ]*", "")
            .replaceAll("\\s+", " ")
            .trim();
    }

    private boolean handleContactCommand(String original, String cmd) {
        boolean isCall = Pattern.compile(
            "^(?:please\\s+|can you\\s+|could you\\s+)?"
                + "(?:call|dial|phone)\\b.*"
        ).matcher(cmd).matches()
            || containsAny(cmd, " ko call", " call karo", "phone karo",
                "make a call", "place a call", "call me");
        if (containsAny(cmd, "phone kholo", "open phone", "phone number")) {
            isCall = false;
        }
        boolean isMessage = containsAny(cmd, "send message", "send sms",
            "send a message", "send a text", "message bhejo", "sms bhejo",
            "ko message")
            || cmd.startsWith("text ")
            || cmd.startsWith("message to ")
            || cmd.startsWith("sms to ");
        boolean isSearch = containsAny(cmd, "find contact", "search contact",
            "look up contact", "contact search", "contacts mein")
            || (containsAny(cmd, "dhundo", "khojo") && cmd.contains(" ko "));
        if (isSearch && !isCall && !isMessage) {
            String contactName = removePhrases(cmd, "find contact",
                "search contact", "look up contact", "contact search",
                "contacts mein", "dhundo", "khojo", "ko", "alex");
            if (contactName.isEmpty()) {
                replyAndSpeak("Which contact should I search for?");
            } else {
                beginContactLookup(contactName, null, false, true);
            }
            return true;
        }
        if (!isCall && !isMessage) {
            return false;
        }

        if (isMessage) {
            String text = original.replaceFirst(
                "(?i)^\\s*(hey\\s+)?alex[, :]*",
                ""
            );
            String[] request = parseMessageRequest(text);
            if (request == null) {
                request = parseMessageRequest(cmd);
            }
            if (request == null) {
                replyAndSpeak("Who should I message, and what should the message say?");
                return true;
            }
            String number = extractPhoneNumber(request[0]);
            if (number != null) {
                confirmSms(number, request[0], request[1]);
            } else {
                beginContactLookup(request[0], request[1], false, false);
            }
            return true;
        }

        String number = extractPhoneNumber(original);
        if (number != null) {
            confirmCall(number, number);
            return true;
        }
        String contactName = extractContactName(cmd);
        if (contactName.isEmpty()) {
            replyAndSpeak("Who would you like me to call?");
        } else {
            beginContactLookup(contactName, null, true, false);
        }
        return true;
    }

    private String[] parseMessageRequest(String cmd) {
        Matcher english = Pattern.compile(
            "(?i)(?:send|text|message|sms)\\s+(?:a\\s+)?"
                + "(?:(?:message|sms|text)\\s+)?"
                + "(?:to\\s+)?(.+?)\\s+(?:saying|that|:)\\s+(.+)"
        ).matcher(cmd);
        if (english.find()) {
            return new String[]{
                english.group(1).trim(),
                english.group(2).replaceFirst("^[:\\s]+", "").trim()
            };
        }
        Matcher hindi = Pattern.compile(
            "(.+?)\\s+ko\\s+(?:message|sms|text)\\s+"
                + "(?:bhejo|bhej do|bhej)\\s+(.+)"
        ).matcher(cmd);
        if (hindi.find()) {
            return new String[]{hindi.group(1).trim(), hindi.group(2).trim()};
        }
        return null;
    }

    private String extractPhoneNumber(String text) {
        Matcher matcher = Pattern.compile("\\+?[0-9][0-9() .-]{5,}[0-9]")
            .matcher(text);
        if (!matcher.find()) {
            return null;
        }
        String number = matcher.group().replaceAll("[() .-]", "");
        return number.length() >= 7 ? number : null;
    }

    private String extractContactName(String cmd) {
        return cmd.replaceAll("\\+?[0-9][0-9() .-]{5,}[0-9]", " ")
            .replaceAll(
                "\\b(alex|please|call|phone|dial|make|a|the|to|ko|karo|"
                    + "karna|lagao|lagana|mujhe|zara|my|can you|could you)\\b",
                " "
            )
            .replaceAll("\\s+", " ")
            .trim();
    }

    private void beginContactLookup(
            String name,
            String messageBody,
            boolean isCall,
            boolean isSearch) {
        pendingContactName = name;
        pendingMessageBody = messageBody;
        pendingContactActionIsCall = isCall;
        pendingContactActionIsSearch = isSearch;
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                new String[]{Manifest.permission.READ_CONTACTS},
                CONTACTS_PERMISSION_REQUEST
            );
            replyAndSpeak("I need contacts permission to look up "
                + name + ". Please allow it to continue.");
            return;
        }
        lookupContactAndConfirm();
    }

    private void lookupContactAndConfirm() {
        List<ContactMatch> matches = new ArrayList<>();
        String target = pendingContactName.toLowerCase(Locale.ROOT);
        try (Cursor cursor = getContentResolver().query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                },
                null,
                null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                    + " COLLATE NOCASE ASC")) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    String name = cursor.getString(0);
                    String number = cursor.getString(1);
                    if (name != null && number != null
                            && name.toLowerCase(Locale.ROOT).contains(target)
                            && matches.size() < 10) {
                        matches.add(new ContactMatch(name, number));
                    }
                }
            }
        } catch (SecurityException exception) {
            replyAndSpeak("Contacts access was denied. I can't look up that contact.");
            clearPendingContactAction();
            return;
        }

        if (matches.isEmpty()) {
            replyAndSpeak("I couldn't find " + pendingContactName
                + " in your contacts.");
            clearPendingContactAction();
            return;
        }

        if (pendingContactActionIsSearch) {
            String[] choices = new String[matches.size()];
            for (int i = 0; i < matches.size(); i++) {
                ContactMatch match = matches.get(i);
                choices[i] = match.name + " - " + match.number;
            }
            new AlertDialog.Builder(this)
                .setTitle("Matching contacts")
                .setItems(choices, null)
                .setPositiveButton("Close", null)
                .show();
            replyAndSpeak("I found " + matches.size()
                + " matching contacts. Their details are shown on screen.");
            clearPendingContactAction();
            return;
        }

        if (matches.size() == 1) {
            confirmResolvedContact(matches.get(0));
            return;
        }

        String[] choices = new String[matches.size()];
        for (int i = 0; i < matches.size(); i++) {
            ContactMatch match = matches.get(i);
            choices[i] = match.name + "  •  " + match.number;
        }
        new AlertDialog.Builder(this)
            .setTitle("Choose a contact")
            .setItems(choices, (dialog, which) ->
                confirmResolvedContact(matches.get(which)))
            .setNegativeButton("Cancel", (dialog, which) ->
                clearPendingContactAction())
            .setOnCancelListener(dialog -> clearPendingContactAction())
            .show();
    }

    private void confirmResolvedContact(ContactMatch match) {
        if (pendingContactActionIsCall) {
            confirmCall(match.number, match.name);
        } else {
            confirmSms(match.number, match.name, pendingMessageBody);
        }
        clearPendingContactAction();
    }

    private void confirmCall(String number, String displayName) {
        new AlertDialog.Builder(this)
            .setTitle("Confirm call")
            .setMessage("Open the dialer for " + displayName
                + " at " + number + "? You can review it before calling.")
            .setPositiveButton("Open dialer", (dialog, which) ->
                openIntent(
                    new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)),
                    "Opening the dialer"
                ))
            .setNegativeButton("Cancel", null)
            .show();
        replyAndSpeak("I found " + displayName
            + ". Please confirm in the dialog before opening the dialer.");
    }

    private void confirmSms(String number, String displayName, String body) {
        new AlertDialog.Builder(this)
            .setTitle("Review message")
            .setMessage("To: " + displayName + " (" + number + ")\n\n" + body
                + "\n\nContinue to the messaging app to review and send?")
            .setPositiveButton("Review message", (dialog, which) -> {
                Intent intent = new Intent(
                    Intent.ACTION_SENDTO,
                    Uri.fromParts("smsto", number, null)
                );
                intent.putExtra("sms_body", body);
                openIntent(intent, "Opening your messaging app");
            })
            .setNegativeButton("Cancel", null)
            .show();
        replyAndSpeak("I've prepared your message to " + displayName
            + ". Review and confirm it before sending.");
    }

    private void clearPendingContactAction() {
        pendingContactName = null;
        pendingMessageBody = null;
        pendingContactActionIsSearch = false;
    }

    private boolean handleFlashlightCommand(String cmd) {
        if (!containsAny(cmd, "flashlight", "flash light", "torch")) {
            return false;
        }
        boolean turnOn = containsAny(cmd, "turn on", "switch on", "enable",
            "torch on", "flashlight on", "flash light on", "chalu", "jalao");
        boolean turnOff = containsAny(cmd, "turn off", "switch off", "disable",
            "torch off", "flashlight off", "flash light off", "band karo");
        if (!turnOn && !turnOff) {
            replyAndSpeak("Should I turn the flashlight on or off?");
            return true;
        }

        pendingTorchState = turnOn;
        if (checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                new String[]{Manifest.permission.CAMERA},
                CAMERA_PERMISSION_REQUEST
            );
            replyAndSpeak("Camera permission is needed to control the flashlight.");
        } else {
            applyTorchState(turnOn);
        }
        return true;
    }

    private void applyTorchState(boolean enabled) {
        CameraManager cameraManager =
            (CameraManager) getSystemService(CAMERA_SERVICE);
        try {
            for (String cameraId : cameraManager.getCameraIdList()) {
                Boolean hasFlash = cameraManager.getCameraCharacteristics(cameraId)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (Boolean.TRUE.equals(hasFlash)) {
                    cameraManager.setTorchMode(cameraId, enabled);
                    replyAndSpeak(enabled
                        ? "Flashlight is on."
                        : "Flashlight is off.");
                    return;
                }
            }
            replyAndSpeak("This device does not report an available flashlight.");
        } catch (CameraAccessException | SecurityException exception) {
            replyAndSpeak("I couldn't change the flashlight: "
                + exception.getMessage());
        }
    }

    private String getBatteryStatus() {
        Intent battery = registerReceiver(
            null,
            new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        );
        if (battery == null) {
            return "Battery status is unavailable.";
        }
        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level < 0 || scale <= 0) {
            return "Battery status is unavailable.";
        }
        int percentage = Math.round(level * 100f / scale);
        return "Your battery is at " + percentage + " percent.";
    }

    private String adjustVolume(int delta) {
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        int current = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        return setVolume(current + delta);
    }

    private String setVolume(int volume) {
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        int maximum = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        if (maximum <= 0) {
            return "Media volume control is unavailable.";
        }
        int target = Math.max(0, Math.min(maximum, volume));
        try {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
            return "Media volume set to " + Math.round(target * 100f / maximum)
                + " percent.";
        } catch (SecurityException exception) {
            return "Android denied the volume change: " + exception.getMessage();
        }
    }

    private String setAlarm(String cmd) {
        Intent intent = new Intent(AlarmClock.ACTION_SET_ALARM);
        Matcher time = Pattern.compile(
            "(?:for|at|ko)\\s+(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?"
        ).matcher(cmd);
        if (!time.find()) {
            time = Pattern.compile(
                "\\b(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?\\s*baje"
            ).matcher(cmd);
        }
        if (time.find(0)) {
            int hour = Integer.parseInt(time.group(1));
            int minute = time.group(2) == null
                ? 0
                : Integer.parseInt(time.group(2));
            String meridiem = time.group(3);
            if (hour < 0 || hour > 23 || minute > 59) {
                return "That alarm time doesn't look valid.";
            }
            if (meridiem != null) {
                hour %= 12;
                if ("pm".equals(meridiem)) {
                    hour += 12;
                }
            }
            intent.putExtra(AlarmClock.EXTRA_HOUR, hour);
            intent.putExtra(AlarmClock.EXTRA_MINUTES, minute);
            return openIntent(intent, "Opening the Clock app to set your alarm");
        }
        return openIntent(intent, "Choose a time in the Clock app");
    }

    private String getDeviceInfo() {
        return "This device is a " + Build.MANUFACTURER + " " + Build.MODEL
            + ", running Android " + Build.VERSION.RELEASE + ".";
    }

    private String openIntent(Intent intent, String successMessage) {
        AppAccessPolicy.Decision decision =
            AppAccessPolicy.classifyIntent(this, intent);
        if (decision != AppAccessPolicy.Decision.ALLOWED) {
            if (decision == AppAccessPolicy.Decision.UNAVAILABLE) {
                return "That action isn't available on this device.";
            }
            return AppAccessPolicy.denialMessage(decision);
        }
        if (!canResolve(intent)) {
            return "That action isn't available on this device.";
        }
        try {
            startActivity(intent);
            return successMessage + ".";
        } catch (ActivityNotFoundException | SecurityException exception) {
            return "Android couldn't open that action. Nothing was launched.";
        }
    }

    private boolean canResolve(Intent intent) {
        return intent.resolveActivity(getPackageManager()) != null;
    }

    private String launchPackage(String packageName, String appName) {
        Intent intent = getPackageManager().getLaunchIntentForPackage(packageName);
        if (intent == null) {
            AppAccessPolicy.Decision decision =
                AppAccessPolicy.classify(packageName, appName);
            if (decision == AppAccessPolicy.Decision.PAYMENT_APP) {
                return AppAccessPolicy.PAYMENT_BLOCK_MESSAGE;
            }
            return appName + " isn't installed or isn't available to open.";
        }
        return openIntent(intent, "Opening " + appName);
    }

    private String launchAppByName(String appName) {
        String requested = appName.toLowerCase(Locale.ROOT).trim();
        if (AppAccessPolicy.isPaymentTarget(requested)) {
            return AppAccessPolicy.PAYMENT_BLOCK_MESSAGE;
        }
        Intent launcherIntent = new Intent(Intent.ACTION_MAIN);
        launcherIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = getPackageManager()
            .queryIntentActivities(launcherIntent, 0);
        List<ResolveInfo> exactMatches = new ArrayList<>();
        List<ResolveInfo> partialMatches = new ArrayList<>();
        Set<String> exactPackages = new HashSet<>();
        Set<String> partialPackages = new HashSet<>();
        for (ResolveInfo app : apps) {
            if (app.activityInfo == null) {
                continue;
            }
            String packageName = app.activityInfo.packageName;
            CharSequence appLabel = app.loadLabel(getPackageManager());
            String label = String.valueOf(appLabel).toLowerCase(Locale.ROOT);
            if (label.equals(requested) && exactPackages.add(packageName)) {
                exactMatches.add(app);
            } else if (label.contains(requested)
                    && partialPackages.add(packageName)) {
                partialMatches.add(app);
            }
        }
        if (exactMatches.isEmpty() && partialMatches.isEmpty()) {
            return "I couldn't find an installed app named " + appName + ".";
        }
        if (exactMatches.isEmpty()) {
            return "I found a similar app name. Please say the exact full app name.";
        }
        List<ResolveInfo> matches = exactMatches;
        if (matches.size() != 1) {
            return "I found multiple apps matching that name. Please say the "
                + "full app name you want.";
        }

        ResolveInfo match = matches.get(0);
        String packageName = match.activityInfo.packageName;
        AppAccessPolicy.Decision decision =
            AppAccessPolicy.classifyPackage(this, packageName);
        if (decision != AppAccessPolicy.Decision.ALLOWED) {
            return AppAccessPolicy.denialMessage(decision);
        }
        Intent launchIntent = new Intent(Intent.ACTION_MAIN);
        launchIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        launchIntent.setComponent(new ComponentName(
            packageName,
            match.activityInfo.name
        ));
        return openIntent(
            launchIntent,
            "Opening " + getPackageManager().getApplicationLabel(
                match.activityInfo.applicationInfo
            )
        );
    }

    private String removePhrases(String source, String... phrases) {
        String result = source;
        for (String phrase : phrases) {
            result = result.replace(phrase, " ");
        }
        return result.replaceAll("\\s+", " ").trim();
    }

    private boolean containsAny(String value, String... phrases) {
        for (String phrase : phrases) {
            if (value.contains(phrase)) {
                return true;
            }
        }
        return false;
    }

    private void requestAiResponse(int generation) {
        if (remoteAiProvider != null && hasValidatedInternet()) {
            remoteAiFailed = false;
            remoteAiResponded = false;
            modelStatusLabel.setText("Connecting");
            respondWithProvider(generation, remoteAiProvider);
        } else {
            String reason = remoteAiProvider == null
                ? remoteAiConfigurationError == null
                    ? "No HTTPS AI backend URL is configured. Build with the "
                        + "deployed backend URL. The Gemini secret stays only "
                        + "in the backend secret store."
                    : remoteAiConfigurationError
                : "Offline / Not connected";
            updateAiState();
            showResponseError(
                generation,
                reason,
                currentResponseLanguage
            );
            setAlwaysListeningEnabled(false);
        }
    }

    private boolean hasValidatedInternet() {
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        if (manager == null) {
            return false;
        }
        Network activeNetwork = manager.getActiveNetwork();
        NetworkCapabilities capabilities = activeNetwork == null
            ? null
            : manager.getNetworkCapabilities(activeNetwork);
        return capabilities != null
            && capabilities.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_INTERNET
            )
            && capabilities.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_VALIDATED
            );
    }

    private boolean isOnlineAiAvailable() {
        return remoteAiProvider != null
            && hasValidatedInternet()
            && remoteAiConfigurationError == null;
    }

    private void respondWithProvider(int generation, AiProvider provider) {
        aiProvider = provider;
        updateStatus("Processing");
        String responseLanguage = currentResponseLanguage;
        List<ConversationMessage> context = getRecentConversation();
        context.add(0, new ConversationMessage(
            "system",
            buildAssistantPrompt(responseLanguage)
        ));
        provider.respond(context, new AiProvider.Callback() {
            @Override
            public void onResponse(String response) {
                runOnUiThread(() -> {
                    if (generation != responseGeneration
                            || isFinishing() || isDestroyed()) {
                        return;
                    }
                    remoteAiResponded = true;
                    remoteAiFailed = false;
                    modelStatusLabel.setText("Online AI");
                    addMessage(response, false);
                    speakReply(response);
                });
            }

            @Override
            public void onError(String error) {
                runOnUiThread(() -> {
                    if (generation != responseGeneration
                            || isFinishing() || isDestroyed()) {
                        return;
                    }
                    remoteAiFailed = true;
                    remoteAiResponded = false;
                    updateAiState();
                    String message = localizeReply(
                        "AI connection error: " + error,
                        responseLanguage
                    );
                    addMessage(message, false);
                    speakReply(message);
                });
            }
        });
    }

    private void showResponseError(
            int generation, String error, String responseLanguage) {
        if (generation != responseGeneration || isFinishing() || isDestroyed()) {
            return;
        }
        updateStatus("Error");
        String message = localizeReply(error, responseLanguage);
        addMessage(message, false);
        speakReply(message);
    }

    private String buildAssistantPrompt(String language) {
        String languageInstruction;
        if (LANGUAGE_HINDI.equals(language)) {
            languageInstruction = "Reply in natural conversational Hindi using "
                + "Devanagari script.";
        } else if (LANGUAGE_HINGLISH.equals(language)) {
            languageInstruction = "Reply in natural conversational Hinglish, "
                + "mixing Hindi and Indian English in Roman script.";
        } else {
            languageInstruction = "Reply in natural Indian English.";
        }
        return "You are Alex, a warm, calm, friendly female personal assistant. "
                + "Use feminine grammatical forms when speaking Hindi or "
                + "Hinglish. Help with everyday questions, hotel and work "
                + "writing, calculations, planning, and learning. "
                + languageInstruction + " Use recent conversation details to "
                + "understand short follow-ups and preserve the session context. "
                + "Answer naturally without repeating the user's message. "
                + "Ask one focused clarifying question only when essential; "
                + "occasionally ask one relevant next-step question when it "
                + "would help, but do not force a question into every reply. "
                + "Never claim to "
                + "have live internet information; be transparent when a "
                + "request needs current online data. Keep spoken "
                + "responses concise. Never claim to perform phone actions "
                + "that are not present in the conversation.";
    }

    private String resolveResponseLanguage(
            String text, String detectedLanguageTag) {
        if (LANGUAGE_HINDI.equals(selectedLanguage)) {
            return LANGUAGE_HINDI;
        }
        if (LANGUAGE_ENGLISH.equals(selectedLanguage)) {
            return LANGUAGE_ENGLISH;
        }
        if (LANGUAGE_HINGLISH.equals(selectedLanguage)) {
            return LANGUAGE_HINGLISH;
        }

        boolean hasHindi = containsHindiScript(text)
            || hasLanguageWord(text, HINDI_WORDS);
        boolean hasEnglish = hasLanguageWord(text, ENGLISH_WORDS);
        if (hasHindi && hasEnglish) {
            return LANGUAGE_HINGLISH;
        }
        if (hasHindi) {
            return LANGUAGE_HINDI;
        }
        if (detectedLanguageTag != null) {
            String detectedLanguage =
                Locale.forLanguageTag(detectedLanguageTag).getLanguage();
            if ("hi".equals(detectedLanguage)) {
                return LANGUAGE_HINDI;
            }
            if ("en".equals(detectedLanguage)) {
                return LANGUAGE_ENGLISH;
            }
        }
        return LANGUAGE_ENGLISH;
    }

    private boolean hasLanguageWord(String text, Set<String> vocabulary) {
        String[] words = text.toLowerCase(Locale.ROOT)
            .split("[^\\p{L}\\p{N}]+");
        for (String word : words) {
            if (vocabulary.contains(word)) {
                return true;
            }
        }
        return false;
    }

    private boolean configureTtsLanguage(String language) {
        boolean offlineOnly = true;
        if (LANGUAGE_HINDI.equals(language)) {
            Voice hindiVoice = findPreferredTtsVoice(
                Locale.forLanguageTag("hi-IN"),
                offlineOnly
            );
            if (setTtsVoice(hindiVoice)) {
                hindiTtsWarningShown = false;
                return true;
            }

            showHindiTtsUnavailable();
            Voice fallbackVoice = findPreferredTtsVoice(
                Locale.forLanguageTag("en-IN"),
                offlineOnly
            );
            if (fallbackVoice == null) {
                fallbackVoice = findPreferredTtsVoice(Locale.US, offlineOnly);
            }
            if (setTtsVoice(fallbackVoice)) {
                return true;
            }
            if (!offlineOnly
                    && alexVoice.setLanguage(Locale.US)
                        >= TextToSpeech.LANG_AVAILABLE) {
                return true;
            }
            showTtsVoiceUnavailable();
            return false;
        }

        Voice englishVoice = findPreferredTtsVoice(
            Locale.forLanguageTag("en-IN"),
            offlineOnly
        );
        if (setTtsVoice(englishVoice)) {
            return true;
        }
        englishVoice = findPreferredTtsVoice(Locale.US, offlineOnly);
        if (setTtsVoice(englishVoice)) {
            return true;
        }
        if (!offlineOnly
                && alexVoice.setLanguage(Locale.US)
                    >= TextToSpeech.LANG_AVAILABLE) {
            return true;
        }
        showTtsVoiceUnavailable();
        return false;
    }

    private boolean hasTtsVoice(Locale locale, boolean offlineOnly) {
        return findPreferredTtsVoice(locale, offlineOnly) != null;
    }

    private Voice findPreferredTtsVoice(
            Locale requestedLocale, boolean offlineOnly) {
        if (alexVoice == null || alexVoice.getVoices() == null) {
            return null;
        }
        List<Voice> candidates = new ArrayList<>();
        for (Voice voice : alexVoice.getVoices()) {
            Locale voiceLocale = voice.getLocale();
            if (voiceLocale == null
                    || !requestedLocale.getLanguage().equals(
                        voiceLocale.getLanguage())
                    || (offlineOnly && voice.isNetworkConnectionRequired())) {
                continue;
            }
            candidates.add(voice);
        }
        if (candidates.isEmpty()) {
            return null;
        }
        Collections.sort(candidates, new Comparator<Voice>() {
            @Override
            public int compare(Voice left, Voice right) {
                int leftRegion = requestedLocale.getCountry().equalsIgnoreCase(
                    left.getLocale().getCountry()
                ) ? 1 : 0;
                int rightRegion = requestedLocale.getCountry().equalsIgnoreCase(
                    right.getLocale().getCountry()
                ) ? 1 : 0;
                if (leftRegion != rightRegion) {
                    return Integer.compare(rightRegion, leftRegion);
                }

                int leftFemaleName = hasFemaleVoiceName(left) ? 1 : 0;
                int rightFemaleName = hasFemaleVoiceName(right) ? 1 : 0;
                if (leftFemaleName != rightFemaleName) {
                    return Integer.compare(rightFemaleName, leftFemaleName);
                }

                if (left.getQuality() != right.getQuality()) {
                    return Integer.compare(right.getQuality(), left.getQuality());
                }
                if (left.isNetworkConnectionRequired()
                        != right.isNetworkConnectionRequired()) {
                    return left.isNetworkConnectionRequired() ? 1 : -1;
                }
                return Integer.compare(left.getLatency(), right.getLatency());
            }
        });
        return candidates.get(0);
    }

    private boolean hasFemaleVoiceName(Voice voice) {
        String voiceName = voice.getName();
        if (voiceName == null) {
            return false;
        }
        String name = voiceName.toLowerCase(Locale.ROOT);
        return name.contains("female")
            || name.contains("woman")
            || name.contains("feminine");
    }

    private boolean setTtsVoice(Voice voice) {
        if (voice == null
                || alexVoice.setVoice(voice) != TextToSpeech.SUCCESS) {
            return false;
        }
        updateTtsStatusLabel();
        return true;
    }

    private void updateTtsStatusLabel() {
        if (voiceStatusLabel == null) {
            return;
        }
        if (alexVoice == null || !textToSpeechInitialized) {
            voiceStatusLabel.setText("VOICE: Initializing");
            voiceStatusLabel.setContentDescription(
                "Text-to-speech voice is initializing"
            );
            return;
        }

        String engine = alexVoice.getDefaultEngine();
        String engineLabel = engine == null ? "System TTS" : engine;
        if (engine != null) {
            try {
                engineLabel = getPackageManager().getApplicationLabel(
                    getPackageManager().getApplicationInfo(engine, 0)
                ).toString();
            } catch (PackageManager.NameNotFoundException exception) {
                Log.w("MainActivity", "Could not resolve the TTS engine label.", exception);
            }
        }
        Voice voice = alexVoice.getVoice();
        String voiceName = voice == null ? "Unavailable" : voice.getName();
        String language = voice == null || voice.getLocale() == null
            ? "unknown language"
            : voice.getLocale().toLanguageTag();
        String description = "Text-to-speech engine " + engineLabel
            + ", voice " + voiceName + ", language " + language;
        voiceStatusLabel.setText(
            "VOICE: " + engineLabel + " · " + voiceName + " · " + language
        );
        voiceStatusLabel.setContentDescription(description);
        voiceStatusLabel.setOnClickListener(view -> {
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (ActivityNotFoundException exception) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        });
        Log.i("MainActivity", description);
    }

    private void showHindiTtsUnavailable() {
        if (hindiTtsWarningShown) {
            return;
        }
        hindiTtsWarningShown = true;
        Toast.makeText(
            this,
            "A Hindi voice is unavailable. Alex will try an installed English "
                + "voice; otherwise replies remain visible in chat. Install "
                + "voice data at Settings > Accessibility > Text-to-speech "
                + "output (or Settings > System > Languages & input "
                + "> Text-to-speech).",
            Toast.LENGTH_LONG
        ).show();
    }

    private void showTtsVoiceUnavailable() {
        Toast.makeText(
            this,
            "No suitable offline TTS voice is installed. Replies remain "
                + "available in chat.",
            Toast.LENGTH_LONG
        ).show();
    }

    private String localizeReply(String reply, String language) {
        if (LANGUAGE_ENGLISH.equals(language) || reply.trim().isEmpty()) {
            return reply;
        }
        if (LANGUAGE_HINDI.equals(language) && containsHindiScript(reply)) {
            return reply;
        }

        if (reply.startsWith("Opening the Clock app to set your alarm")) {
            return LANGUAGE_HINDI.equals(language)
                ? "Alarm set karne ke liye Clock app khol raha hoon."
                : "Alarm set karne ke liye Clock app open kar raha hoon.";
        }
        if (reply.startsWith("Opening Calendar to create an event")) {
            return LANGUAGE_HINDI.equals(language)
                ? "Event banane ke liye Calendar khol raha hoon."
                : "Event banane ke liye Calendar open kar raha hoon.";
        }
        if (reply.startsWith("Opening ")) {
            String target = reply.substring("Opening ".length())
                .replaceFirst("\\.$", "")
                .replaceFirst("^(your|the) ", "");
            return LANGUAGE_HINDI.equals(language)
                ? target + " खोल रहा हूँ।"
                : target + " open kar raha hoon.";
        }
        if (reply.startsWith("Flashlight is ")) {
            String state = reply.substring("Flashlight is ".length())
                .replaceFirst("\\.$", "");
            return LANGUAGE_HINDI.equals(language)
                ? "Flashlight " + (state.equals("on") ? "चालू" : "बंद")
                    + " है।"
                : "Flashlight " + (state.equals("on") ? "on" : "off") + " hai.";
        }
        if (reply.startsWith("The time is ")) {
            String time = reply.substring("The time is ".length())
                .replaceFirst("\\.$", "");
            return LANGUAGE_HINDI.equals(language)
                ? "अभी " + time + " बजे हैं।"
                : "Abhi " + time + " baj rahe hain.";
        }
        if (reply.startsWith("Today's date is ")) {
            String date = reply.substring("Today's date is ".length())
                .replaceFirst("\\.$", "");
            return LANGUAGE_HINDI.equals(language)
                ? "आज की तारीख " + date + " है।"
                : "Aaj ki tareekh " + date + " hai.";
        }
        if (reply.startsWith("Your battery is at ")) {
            String level = reply.substring("Your battery is at ".length())
                .replace(" percent.", "");
            return LANGUAGE_HINDI.equals(language)
                ? "आपके फोन की बैटरी " + level + " प्रतिशत है।"
                : "Aapke phone ki battery " + level + " percent hai.";
        }
        if (reply.startsWith("Media volume set to ")) {
            String level = reply.substring("Media volume set to ".length())
                .replace(" percent.", "");
            return LANGUAGE_HINDI.equals(language)
                ? "Media volume " + level + " प्रतिशत पर सेट है।"
                : "Media volume " + level + " percent par set hai.";
        }
        if (reply.startsWith("Media volume control is unavailable.")) {
            return LANGUAGE_HINDI.equals(language)
                ? "Media volume control उपलब्ध नहीं है।"
                : "Media volume control available nahi hai.";
        }
        if (reply.startsWith("This device is a ")) {
            String details = reply.substring("This device is a ".length())
                .replaceFirst("\\.$", "");
            return LANGUAGE_HINDI.equals(language)
                ? "यह device " + details + " है।"
                : "Yeh device " + details + " hai.";
        }
        if (reply.startsWith("Searching the web for ")) {
            String query = reply.substring("Searching the web for ".length())
                .replaceFirst("\\.$", "");
            return LANGUAGE_HINDI.equals(language)
                ? query + " के लिए web search कर रहा हूँ।"
                : query + " ke liye web search kar raha hoon.";
        }
        if (reply.startsWith("This device does not report an available flashlight.")) {
            return LANGUAGE_HINDI.equals(language)
                ? "इस device में flashlight उपलब्ध नहीं है।"
                : "Is device mein flashlight available nahi hai.";
        }
        if (reply.startsWith("I couldn't change the flashlight: ")) {
            String detail = reply.substring("I couldn't change the flashlight: ".length());
            return LANGUAGE_HINDI.equals(language)
                ? "Flashlight नहीं बदल सका: " + detail
                : "Flashlight change nahi kar saka: " + detail;
        }
        if (reply.startsWith("That alarm time doesn't look valid.")) {
            return LANGUAGE_HINDI.equals(language)
                ? "Alarm का समय सही नहीं लग रहा। कृपया फिर से बताएं।"
                : "Alarm ka time sahi nahi lag raha. Please dobara batayein.";
        }
        if (reply.startsWith("Choose a time in the Clock app")) {
            return LANGUAGE_HINDI.equals(language)
                ? "Clock app में alarm का समय चुनें।"
                : "Clock app mein alarm ka time choose karein.";
        }
        if (reply.startsWith("I couldn't catch that.")) {
            return LANGUAGE_HINDI.equals(language)
                ? "मैं आपकी बात समझ नहीं पाया। कृपया फिर से बोलें।"
                : "Samajh nahi aaya. Please dobara boliye.";
        }
        if (reply.startsWith("AI conversation is not connected yet.")) {
            return LANGUAGE_HINDI.equals(language)
                ? "AI बातचीत अभी connect नहीं है। Natural conversation के लिए "
                    + "HTTPS AI backend configure करें।"
                : "AI conversation abhi connected nahi hai. Natural chat ke liye "
                    + "HTTPS AI backend configure karein.";
        }
        if (reply.startsWith("Online AI is not configured.")) {
            return LANGUAGE_HINDI.equals(language)
                ? "Online AI configure नहीं है। HTTPS backend URL जोड़ें।"
                : "Online AI configure nahi hai. HTTPS backend URL add karein.";
        }
        if (reply.startsWith("AI connection error: ")) {
            String detail = reply.substring("AI connection error: ".length());
            return LANGUAGE_HINDI.equals(language)
                ? "AI service से जुड़ने में समस्या हुई: " + detail
                : "AI service connect nahi ho payi: " + detail;
        }
        if (reply.startsWith("Hindi speech recognition is unavailable.")) {
            return LANGUAGE_HINDI.equals(language)
                ? "Hindi voice recognition उपलब्ध नहीं है। Speech service में "
                    + "Hindi speech data install करें या दूसरी language चुनें।"
                : "Hindi voice recognition available nahi hai. Speech service "
                    + "mein Hindi data install karein ya doosri language chunein.";
        }
        if (reply.startsWith("English (India) speech recognition is unavailable.")) {
            return LANGUAGE_HINDI.equals(language)
                ? "English (India) voice recognition उपलब्ध नहीं है। Speech service "
                    + "में English speech data install करें या दूसरी language चुनें।"
                : "English (India) voice recognition available nahi hai. Speech "
                    + "service mein English data install karein ya doosri language chunein.";
        }
        if (reply.startsWith("Speech recognition is not available")) {
            return LANGUAGE_HINDI.equals(language)
                ? "इस device पर speech recognition उपलब्ध नहीं है।"
                : "Is device par speech recognition available nahi hai.";
        }
        if (reply.startsWith("Voice recognition couldn't start: ")) {
            String detail = reply.substring("Voice recognition couldn't start: ".length());
            return LANGUAGE_HINDI.equals(language)
                ? "Voice recognition शुरू नहीं हो सका: " + detail
                : "Voice recognition start nahi ho saka: " + detail;
        }
        if (reply.startsWith("Contacts permission was denied")) {
            return LANGUAGE_HINDI.equals(language)
                ? "Contacts permission नहीं मिली, इसलिए contact खोज नहीं सका।"
                : "Contacts permission nahi mili, isliye contact search nahi kar saka.";
        }
        if (reply.startsWith("Camera permission was denied")) {
            return LANGUAGE_HINDI.equals(language)
                ? "Camera permission नहीं मिली, इसलिए flashlight control नहीं कर सका।"
                : "Camera permission nahi mili, isliye flashlight control nahi kar saka.";
        }
        if (reply.startsWith("I need contacts permission")) {
            return LANGUAGE_HINDI.equals(language)
                ? "Contact खोजने के लिए Contacts permission चाहिए। कृपया अनुमति दें।"
                : "Contact search ke liye Contacts permission chahiye. Please allow karein.";
        }
        if (reply.startsWith("I couldn't find ")
                && reply.endsWith(" in your contacts.")) {
            String name = reply.substring("I couldn't find ".length(),
                reply.length() - " in your contacts.".length());
            return LANGUAGE_HINDI.equals(language)
                ? "आपके contacts में " + name + " नहीं मिला।"
                : "Aapke contacts mein " + name + " nahi mila.";
        }
        if (reply.startsWith("Who would you like me to call?")) {
            return LANGUAGE_HINDI.equals(language)
                ? "आप किसे call करना चाहते हैं?"
                : "Aap kisko call karna chahte hain?";
        }
        if (reply.startsWith("Who should I message")) {
            return LANGUAGE_HINDI.equals(language)
                ? "आप किसे message भेजना चाहते हैं और उसमें क्या लिखूँ?"
                : "Kisko message bhejna hai, aur usmein kya likhun?";
        }
        if (reply.startsWith("I found ") && reply.contains("Please confirm")) {
            return LANGUAGE_HINDI.equals(language)
                ? "Contact मिल गया। Dialer खोलने से पहले कृपया dialog में पुष्टि करें।"
                : "Contact mil gaya. Dialer kholne se pehle dialog mein confirm karein.";
        }
        if (reply.startsWith("I've prepared your message")) {
            return LANGUAGE_HINDI.equals(language)
                ? "Message तैयार है। भेजने से पहले उसे review और confirm करें।"
                : "Message ready hai. Bhejne se pehle review aur confirm karein.";
        }
        if (reply.startsWith("I found ") && reply.endsWith(
                " matching contacts. Their details are shown on screen.")) {
            String count = reply.substring("I found ".length(),
                reply.indexOf(" matching contacts"));
            return LANGUAGE_HINDI.equals(language)
                ? count + " matching contacts मिले। Details screen पर दिख रहे हैं।"
                : count + " matching contacts mile. Details screen par hain.";
        }
        if (reply.startsWith("I couldn't find an installed app named ")) {
            String app = reply.substring(
                "I couldn't find an installed app named ".length()
            ).replaceFirst("\\.$", "");
            return LANGUAGE_HINDI.equals(language)
                ? app + " नाम का installed app नहीं मिला।"
                : app + " naam ka installed app nahi mila.";
        }
        if (reply.equals("That action isn't available on this device.")) {
            return LANGUAGE_HINDI.equals(language)
                ? "यह सुविधा इस device पर उपलब्ध नहीं है।"
                : "Yeh action is device par available nahi hai.";
        }
        if (reply.startsWith("Hello! I am Alex.")) {
            return LANGUAGE_HINDI.equals(language)
                ? "नमस्ते! मैं Alex हूँ। आज मैं आपकी क्या मदद कर सकता हूँ?"
                : "Namaste! Main Alex hoon. Aaj main aapki kya help kar sakta hoon?";
        }
        if (reply.startsWith("I'm doing well, thank you for asking.")) {
            return LANGUAGE_HINDI.equals(language)
                ? "पूछने के लिए धन्यवाद, मैं ठीक हूँ। आप कैसे हैं?"
                : "Main achha hoon, poochhne ke liye thanks. Aap kaise hain?";
        }
        if (reply.startsWith("I'm Alex, your personal assistant.")) {
            return LANGUAGE_HINDI.equals(language)
                ? "मैं Alex हूँ, आपका personal assistant. मैं phone commands "
                    + "और configured AI के साथ बातचीत में मदद कर सकता हूँ।"
                : "Main Alex hoon, aapka personal assistant. Main phone commands "
                    + "aur configured AI chat mein help kar sakta hoon.";
        }
        if (reply.startsWith("Why did the phone need glasses?")) {
            return LANGUAGE_HINDI.equals(language)
                ? "फोन को चश्मे की ज़रूरत क्यों पड़ी? उसके सारे contacts खो गए थे।"
                : "Phone ko glasses ki zaroorat kyun padi? Uske saare contacts kho gaye.";
        }
        if (reply.startsWith("Sorry, I don't know this command yet.")) {
            return LANGUAGE_HINDI.equals(language)
                ? "मुझे यह command समझ नहीं आई। कृपया थोड़ा और बताएं।"
                : "Yeh command samajh nahi aayi. Thoda aur bataiye.";
        }
        return reply;
    }

    private List<ConversationMessage> getRecentConversation() {
        int first = Math.max(0, conversation.size() - MAX_CONTEXT_MESSAGES);
        return new ArrayList<>(conversation.subList(first, conversation.size()));
    }

    private void restoreChatHistory() {
        String serialized = getSharedPreferences(
            CHAT_PREFERENCES,
            MODE_PRIVATE
        ).getString(CHAT_HISTORY_KEY, null);
        if (serialized == null || serialized.trim().isEmpty()) {
            return;
        }
        try {
            JSONArray savedMessages = new JSONArray(serialized);
            ArrayList<ConversationMessage> restored = new ArrayList<>();
            int first = Math.max(0, savedMessages.length() - MAX_CONTEXT_MESSAGES);
            for (int i = first; i < savedMessages.length(); i++) {
                JSONObject savedMessage = savedMessages.getJSONObject(i);
                String role = savedMessage.optString("role");
                String content = savedMessage.optString("content").trim();
                if (("user".equals(role) || "assistant".equals(role))
                        && !content.isEmpty()) {
                    restored.add(new ConversationMessage(role, content));
                }
            }
            if (restored.isEmpty()) {
                return;
            }
            conversation.clear();
            chatContainer.removeAllViews();
            for (ConversationMessage savedMessage : restored) {
                conversation.add(savedMessage);
                chatContainer.addView(createMessageBubble(
                    savedMessage.getContent(),
                    "user".equals(savedMessage.getRole())
                ), createMessageLayoutParams(
                    "user".equals(savedMessage.getRole())
                ));
            }
            chatScrollView.post(() ->
                chatScrollView.fullScroll(View.FOCUS_DOWN));
        } catch (JSONException exception) {
            Log.w("MainActivity", "Saved conversation history is invalid.", exception);
        }
    }

    private void saveChatHistory() {
        JSONArray savedMessages = new JSONArray();
        try {
            for (ConversationMessage message : conversation) {
                JSONObject savedMessage = new JSONObject();
                savedMessage.put("role", message.getRole());
                savedMessage.put("content", message.getContent());
                savedMessages.put(savedMessage);
            }
        } catch (JSONException exception) {
            Log.w("MainActivity", "Could not serialize conversation history.", exception);
            return;
        }
        getSharedPreferences(CHAT_PREFERENCES, MODE_PRIVATE)
            .edit()
            .putString(CHAT_HISTORY_KEY, savedMessages.toString())
            .apply();
    }

    private void speakReply(String reply) {
        if (alexVoice == null || !textToSpeechInitialized) {
            updateStatus("Ready");
            scheduleNextListening();
            return;
        }
        if (!configureTtsLanguage(currentResponseLanguage)) {
            updateStatus("Error");
            scheduleNextListening();
            return;
        }
        if (WakeWordService.isRunning()) {
            WakeWordService.stop(this);
            updateWakeWordUi();
        }
        activeUtteranceId = "alex_command_" + (++speechSequence);
        activeSpeechAudioFormat = AudioFormat.ENCODING_PCM_16BIT;
        setVoiceAudioLevel(0f);
        int speechResult = alexVoice.speak(
            reply,
            TextToSpeech.QUEUE_FLUSH,
            null,
            activeUtteranceId
        );
        if (speechResult == TextToSpeech.ERROR) {
            activeUtteranceId = null;
            updateStatus("Error");
            scheduleNextListening();
        }
    }

    private void finishSpeechUtterance() {
        activeUtteranceId = null;
        setVoiceAudioLevel(0f);
        updateStatus("Ready");
        scheduleNextListening();
    }

    private void failSpeechUtterance() {
        activeUtteranceId = null;
        setVoiceAudioLevel(0f);
        updateStatus("Error");
        scheduleNextListening();
    }

    private float speechAudioLevel(byte[] audio, int audioFormat) {
        int bytesPerSample = audioFormat == AudioFormat.ENCODING_PCM_FLOAT
            ? 4
            : audioFormat == AudioFormat.ENCODING_PCM_16BIT ? 2 : 0;
        if (bytesPerSample == 0) {
            return Float.NaN;
        }
        int sampleCount = audio.length / bytesPerSample;
        if (sampleCount == 0) {
            return Float.NaN;
        }

        double sumSquares = 0d;
        for (int sampleIndex = 0; sampleIndex < sampleCount; sampleIndex++) {
            int offset = sampleIndex * bytesPerSample;
            double sample;
            if (bytesPerSample == 2) {
                short pcm = (short) ((audio[offset] & 0xFF)
                    | (audio[offset + 1] << 8));
                sample = pcm / 32768d;
            } else {
                int bits = (audio[offset] & 0xFF)
                    | ((audio[offset + 1] & 0xFF) << 8)
                    | ((audio[offset + 2] & 0xFF) << 16)
                    | (audio[offset + 3] << 24);
                sample = Float.intBitsToFloat(bits);
                if (!Double.isFinite(sample)) {
                    continue;
                }
                sample = Math.max(-1d, Math.min(1d, sample));
            }
            sumSquares += sample * sample;
        }
        return Math.min(
            1f,
            (float) (Math.sqrt(sumSquares / sampleCount) * 3d)
        );
    }

    private void scheduleNextListening() {
        if (!isAlwaysListeningEnabled() || isFinishing() || isDestroyed()) {
            return;
        }
        if (conversationListeningSuspended) {
            startWakeWordServiceIfAllowed();
            return;
        }
        if (activityVisible && listenButton != null) {
            listenButton.postDelayed(() -> {
                if (activityVisible && isAlwaysListeningEnabled()
                        && !conversationListeningSuspended
                        && !isRecognitionInProgress
                        && (activeUtteranceId == null)) {
                    startListening();
                }
            }, 350);
        } else {
            startWakeWordServiceIfAllowed();
        }
    }

    private void addMessage(String text, boolean fromUser) {
        conversation.add(new ConversationMessage(
            fromUser ? "user" : "assistant",
            text
        ));
        while (conversation.size() > MAX_CONTEXT_MESSAGES) {
            conversation.remove(0);
        }

        chatContainer.addView(
            createMessageBubble(text, fromUser),
            createMessageLayoutParams(fromUser)
        );
        saveChatHistory();
        chatScrollView.post(() -> chatScrollView.fullScroll(View.FOCUS_DOWN));
    }

    private TextView createMessageBubble(String text, boolean fromUser) {
        TextView message = new TextView(this);
        message.setText(text);
        message.setTextColor(Color.rgb(226, 236, 249));
        message.setTextSize(15);
        message.setLineSpacing(dp(3), 1f);
        message.setPadding(dp(14), dp(11), dp(14), dp(11));
        message.setMaxWidth(dp(280));
        message.setBackground(getBubbleBackground(fromUser));
        return message;
    }

    private LinearLayout.LayoutParams createMessageLayoutParams(
            boolean fromUser) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.gravity = fromUser ? Gravity.END : Gravity.START;
        params.setMargins(0, 0, 0, dp(10));
        return params;
    }

    private GradientDrawable getBubbleBackground(boolean fromUser) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(fromUser
            ? Color.rgb(12, 49, 91)
            : Color.rgb(17, 29, 45));
        background.setCornerRadius(dp(18));
        background.setStroke(
            dp(1),
            fromUser ? Color.rgb(27, 85, 145) : Color.rgb(31, 51, 72)
        );
        return background;
    }

    private void setListening(boolean listening) {
        VoiceOrbView.State state = listening
            ? VoiceOrbView.State.LISTENING
            : VoiceOrbView.State.IDLE;
        if (!listening) {
            setVoiceAudioLevel(0f);
        }
        if (soundWave != null) {
            soundWave.setState(state);
        }
        if (listenButton != null) {
            listenButton.setState(state);
        }
    }

    private void setVoiceAudioLevel(float level) {
        if (listenButton != null) {
            listenButton.setAudioLevel(level);
        }
        if (soundWave != null) {
            soundWave.setAudioLevel(level);
        }
    }

    private boolean isCurrentRecognition(int generation) {
        return generation == recognitionGeneration;
    }

    private void cancelRecognition() {
        if (recognizer != null && isRecognitionInProgress) {
            recognitionGeneration++;
            isRecognitionInProgress = false;
            recognizer.cancel();
        }
        setListening(false);
    }

    private boolean containsHindiScript(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.UnicodeBlock.of(text.charAt(i))
                    == Character.UnicodeBlock.DEVANAGARI) {
                return true;
            }
        }
        return false;
    }

    private void updateStatus(String value) {
        statusLabel.setText("Processing".equals(value)
            ? "Thinking"
            : "Ready".equals(value) ? "Idle" : value);
        VoiceOrbView.State voiceState;
        int color;
        if ("Listening".equals(value)) {
            color = Color.rgb(255, 91, 115);
            voiceState = VoiceOrbView.State.LISTENING;
        } else if ("Error".equals(value)) {
            color = Color.rgb(255, 91, 115);
            voiceState = VoiceOrbView.State.ERROR;
        } else if ("Processing".equals(value) || "Thinking".equals(value)) {
            color = Color.rgb(255, 190, 76);
            voiceState = VoiceOrbView.State.THINKING;
        } else if ("Speaking".equals(value)) {
            color = Color.rgb(51, 193, 255);
            voiceState = VoiceOrbView.State.SPEAKING;
        } else {
            color = Color.rgb(67, 218, 172);
            voiceState = VoiceOrbView.State.IDLE;
        }
        if (statusDot.getBackground() instanceof GradientDrawable) {
            ((GradientDrawable) statusDot.getBackground()).setColor(color);
        }
        if (listenButton != null) {
            listenButton.setState(voiceState);
        }
        if (soundWave != null) {
            soundWave.setState(voiceState);
        }
    }

    private void replyAndSpeak(String reply) {
        reply = localizeReply(reply, currentResponseLanguage);
        addMessage(reply, false);
        speakReply(reply);
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        boolean granted = grantResults.length > 0
            && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == CONTACTS_PERMISSION_REQUEST) {
            if (granted) {
                lookupContactAndConfirm();
            } else {
                clearPendingContactAction();
                replyAndSpeak("Contacts permission was denied. I can't look up that contact.");
            }
        } else if (requestCode == CAMERA_PERMISSION_REQUEST) {
            if (granted) {
                applyTorchState(pendingTorchState);
            } else {
                replyAndSpeak("Camera permission was denied, so I couldn't control the flashlight.");
            }
        } else if (requestCode == WAKE_WORD_RECORD_AUDIO_REQUEST) {
           if (granted) {
               requestWakeWordPermissionsAndStart();
           } else {
               setAlwaysListeningEnabled(false);
               Toast.makeText(
                   this,
                   "Microphone permission is required for wake-word detection.",
                   Toast.LENGTH_LONG
               ).show();
               updateWakeWordUi();
           }
        } else if (requestCode == WAKE_WORD_NOTIFICATION_REQUEST) {
           if (granted) {
               requestWakeWordPermissionsAndStart();
           } else {
               setAlwaysListeningEnabled(false);
               Toast.makeText(
                   this,
                   "Notifications must be enabled to show when the "
                       + "microphone is in use.",
                   Toast.LENGTH_LONG
               ).show();
               updateWakeWordUi();
           }
        } else if (requestCode == RECORD_AUDIO_REQUEST) {
            if (granted) {
                startListening();
            } else {
                replyAndSpeak("Microphone permission was denied. Voice input is unavailable.");
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityVisible = true;
        if (listenButton != null) {
            listenButton.setAnimationsEnabled(true);
        }
        if (soundWave != null) {
            soundWave.setAnimationsEnabled(true);
        }
        registerNetworkCallback();
        WakeWordService.setWakeListener(this);
        boolean alwaysListening = isAlwaysListeningEnabled();
        if (alwaysListeningSwitch.isChecked() != alwaysListening) {
            alwaysListeningSwitch.setChecked(alwaysListening);
        }
        updateWakeWordUi();
        if (pendingRecognizedCommand != null) {
            processRecognizedCommand(pendingRecognizedCommand);
        } else if (pendingWakeRecognition) {
            startPendingWakeRecognition();
        } else {
            startWakeWordServiceIfAllowed();
        }
    }

    @Override
    protected void onPause() {
        activityVisible = false;
        if (listenButton != null) {
            listenButton.setAnimationsEnabled(false);
        }
        if (soundWave != null) {
            soundWave.setAnimationsEnabled(false);
        }
        unregisterNetworkCallback();
        pendingListeningStart = false;
        if (isRecognitionInProgress) {
            cancelRecognition();
        }
        startWakeWordServiceIfAllowed();
        if (listenButton != null) {
            listenButton.postDelayed(this::startWakeWordServiceIfAllowed, 600);
        }
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String recognizedCommand = intent.getStringExtra(
            WakeWordService.EXTRA_RECOGNIZED_COMMAND
        );
        if (recognizedCommand != null && !recognizedCommand.trim().isEmpty()) {
            pendingRecognizedCommand = recognizedCommand;
            pendingRecognizedLanguage = intent.getStringExtra(
                WakeWordService.EXTRA_DETECTED_LANGUAGE
            );
            pendingAccessibilityCommand = intent.getBooleanExtra(
                WakeWordService.EXTRA_ACCESSIBILITY_COMMAND,
                false
            );
            if (activityVisible) {
                processRecognizedCommand(
                    recognizedCommand,
                    pendingAccessibilityCommand,
                    pendingRecognizedLanguage
                );
            }
        }
        if (intent.getBooleanExtra(
                WakeWordService.EXTRA_START_LISTENING,
                false
        )) {
            pendingWakeRecognition = true;
            startPendingWakeRecognition();
        }
    }

    private void startPendingWakeRecognition() {
        if (!pendingWakeRecognition || !activityVisible || listenButton == null) {
            return;
        }
        pendingWakeRecognition = false;
        conversationListeningSuspended = false;
        listenButton.postDelayed(this::startListening, 400);
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private static final class ContactMatch {
        final String name;
        final String number;

        ContactMatch(String name, String number) {
            this.name = name;
            this.number = number;
        }
    }

    @Override
    protected void onDestroy() {
        activityVisible = false;
        WakeWordService.setWakeListener(null);
        recognitionGeneration++;
        if (recognizer != null) {
            recognizer.destroy();
        }
        if (soundWave != null) {
            soundWave.setState(VoiceOrbView.State.IDLE);
        }
        if (listenButton != null) {
            listenButton.setState(VoiceOrbView.State.IDLE);
        }
        if (alexVoice != null) {
            activeUtteranceId = null;
            alexVoice.stop();
            alexVoice.shutdown();
        }
        if (remoteAiProvider != null) {
            remoteAiProvider.close();
        }
        if (wakeWordModelManager != null) {
            wakeWordModelManager.close();
        }
        super.onDestroy();
    }
}
