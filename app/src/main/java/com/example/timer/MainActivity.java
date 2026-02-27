package com.example.timer;

import android.app.AlertDialog;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.os.Vibrator;
import android.text.InputType;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    // Durations (ms)
    private long WORK_DURATION = 25 * 60 * 1000;
    private long SHORT_REST_DURATION = 5 * 60 * 1000;
    private long LONG_REST_DURATION = 15 * 60 * 1000; // after 4 work sessions

    // Sound choice: 0=notification, 1=alarm, 2=ringtone
    private int soundType = 0;

    // UI elements
    private TextView timerText, sessionTypeText, sessionsText;
    private Button startPauseButton, resetButton, nextButton, prevButton, settingsButton, logsButton, plusButton, minusButton;
    private LinearLayout mainLayout;

    // Timer state
    private long currentTime = WORK_DURATION;
    private boolean isWorkSession = true;
    private boolean isPaused = true;
    private int sessionsCompleted = 0;           // total work sessions completed
    private int workSessionsSinceLongBreak = 0;   // count in current cycle (0-4)

    private CountDownTimer timer;
    private Vibrator vibrator;

    // Audio control (YOUR FIX)
    private AudioManager audioManager;
    private AudioFocusRequest audioFocusRequest;
    private MediaPlayer currentPlayer;
    private final Handler audioHandler = new Handler(Looper.getMainLooper());
    private Runnable audioStopRunnable;

    // Gesture detector
    private GestureDetector gestureDetector;
    private boolean hasSwiped = false;

    // Preferences
    private SharedPreferences prefs;
    private static final String PREFS_NAME = "PomodoroPrefs";
    private static final String KEY_WORK_MIN = "work_min";
    private static final String KEY_SHORT_REST_MIN = "short_rest_min";
    private static final String KEY_LONG_REST_MIN = "long_rest_min";
    private static final String KEY_SOUND_TYPE = "sound_type";

    // Logging
    private static final String LOG_FILE = "pomodoro_log.txt";

    // Notification channel
    private static final String CHANNEL_ID = "pomodoro_channel";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // Load preferences
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        loadDurations();
        soundType = prefs.getInt(KEY_SOUND_TYPE, 0);

        // Audio manager
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);

        // Link UI
        mainLayout = findViewById(R.id.mainLayout);
        timerText = findViewById(R.id.timerText);
        sessionTypeText = findViewById(R.id.sessionTypeText);
        sessionsText = findViewById(R.id.sessionsText);
        startPauseButton = findViewById(R.id.startPauseBtn);
        resetButton = findViewById(R.id.resetBtn);
        nextButton = findViewById(R.id.nextBtn);
        prevButton = findViewById(R.id.prevBtn);
        settingsButton = findViewById(R.id.settingsBtn);
        logsButton = findViewById(R.id.logsBtn);
        plusButton = findViewById(R.id.plusBtn);
        minusButton = findViewById(R.id.minusBtn);

        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);

        // Restore state
        if (savedInstanceState != null) {
            currentTime = savedInstanceState.getLong("currentTime", WORK_DURATION);
            isWorkSession = savedInstanceState.getBoolean("isWorkSession", true);
            isPaused = savedInstanceState.getBoolean("isPaused", true);
            sessionsCompleted = savedInstanceState.getInt("sessionsCompleted", 0);
            workSessionsSinceLongBreak = savedInstanceState.getInt("workSessionsSinceLongBreak", 0);
        }

        // Notification channel
        createNotificationChannel();

        // Request notification permission for Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1001);
            }
        }

        updateDisplay();

        // Gesture detector for swipes
        gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true; // Still need this so the detector stays active
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (e1 == null || e2 == null) return false;

                float diffX = e2.getX() - e1.getX();
                float diffY = e2.getY() - e1.getY();

                // Check Horizontal
                if (Math.abs(diffX) > Math.abs(diffY)) {
                    if (Math.abs(diffX) > 100 && Math.abs(velocityX) > 100) {
                        if (diffX > 0) previousSession(); else nextSession();
                        hasSwiped = true;
                        return true;
                    }
                } 
                // Check Vertical (Your requested placeholders)
                else {
                    if (Math.abs(diffY) > 100 && Math.abs(velocityY) > 100) {
                        if (diffY > 0) {
                            Toast.makeText(MainActivity.this, "Swiped Down", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(MainActivity.this, "Swiped Up", Toast.LENGTH_SHORT).show();
                        }
                        hasSwiped = true;
                        return true;
                    }
                }
                return false;
            }
        });

        // Button listeners
        startPauseButton.setOnClickListener(v -> {
            if (isPaused) {
                startTimer(currentTime);
                logEvent("Timer started");
            } else {
                pauseTimer();
                logEvent("Timer paused");
            }
        });

        resetButton.setOnClickListener(v -> {
            resetCurrent();
            logEvent("Session reset");
        });

        nextButton.setOnClickListener(v -> {
            nextSession();
            logEvent("Manual next session (button)");
        });

        prevButton.setOnClickListener(v -> {
            previousSession();
            logEvent("Manual previous session (button)");
        });

        settingsButton.setOnClickListener(v -> showSettingsDialog());
        logsButton.setOnClickListener(v -> showLogsDialog());

        plusButton.setOnClickListener(v -> adjustTime(+60));   // +1 minute
        minusButton.setOnClickListener(v -> adjustTime(-60));  // -1 minute

        timerText.setOnClickListener(v -> showSetTimeDialog());
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        // Reset flag at the start of a new touch sequence
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            hasSwiped = false;
        }

        // Let the detector process the event (this might set hasSwiped to true)
        gestureDetector.onTouchEvent(ev);

        // If a swipe was detected during this touch sequence:
        if (hasSwiped) {
            // Important: If we detected a swipe, we might want to tell the 
            // UI to 'Cancel' any current button presses
            ev.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(ev);
            return true; 
        }

        // Otherwise, let the buttons work normally
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putLong("currentTime", currentTime);
        outState.putBoolean("isWorkSession", isWorkSession);
        outState.putBoolean("isPaused", isPaused);
        outState.putInt("sessionsCompleted", sessionsCompleted);
        outState.putInt("workSessionsSinceLongBreak", workSessionsSinceLongBreak);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopAndReleasePlayer();
        abandonAudioFocus();
    }

    // --- YOUR IMPROVED AUDIO METHODS ---
    private void stopAndReleasePlayer() {
        stopAndReleasePlayer(this.currentPlayer);
    }

    private void stopAndReleasePlayer(MediaPlayer mp) {
        if (audioStopRunnable != null) {
            audioHandler.removeCallbacks(audioStopRunnable);
            audioStopRunnable = null;
        }

        if (mp != null) {
            try {
                if (mp.isPlaying()) {
                    mp.stop();
                }
            } catch (Exception e) {
                // Ignore
            }
            mp.release();

            if (mp == currentPlayer) {
                currentPlayer = null;
            }
        }
    }

    private void triggerSoundPlayback() {
        // 1. Interrupt any currently playing sound (global reference)
        stopAndReleasePlayer();

        // 2. Request audio focus
        if (!requestAudioFocus()) {
            return; // Exit if we can't get focus
        }

        try {
            Uri soundUri = getSelectedSoundUri(); // Helper method below
            if (soundUri != null) {
                // Assign to the global currentPlayer so stopAndReleasePlayer() can find it
                currentPlayer = MediaPlayer.create(this, soundUri);
                
                if (currentPlayer != null) {
                    currentPlayer.setLooping(false);

                    // Define the cleanup logic
                    audioStopRunnable = () -> {
                        stopAndReleasePlayer(); // Cleans up currentPlayer
                        abandonAudioFocus();
                    };

                    // Natural Completion
                    currentPlayer.setOnCompletionListener(mp -> {
                        if (audioStopRunnable != null) {
                            audioStopRunnable.run();
                        }
                    });

                    // Emergency Timeout (2 seconds)
                    audioHandler.postDelayed(audioStopRunnable, 2000);

                    currentPlayer.start();
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            abandonAudioFocus();
        }
    }

    // Helper to clean up that repetitive switch statement
    private Uri getSelectedSoundUri() {
        switch (soundType) {
            case 1: return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            case 2: return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            default: return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        }
    }

    private void playSoundAndNotify(String message) {
        // Start the audio playback using our new shared function
        triggerSoundPlayback();

        // Handle Vibration
        if (vibrator != null && vibrator.hasVibrator()) {
            vibrator.vibrate(500);
        }

        // Show notification and Toast
        showNotification(message);
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void showNotification(String message) {
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, intent, 
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm) // Relevant Clock Icon
                .setContentTitle("Pomodoro Timer")
                .setContentText(message)
                .setPriority(NotificationCompat.PRIORITY_LOW) // Matches the silent importance
                .setContentIntent(pendingIntent)
                .setAutoCancel(true);
                // No .setSound() here: let triggerSoundPlayback() handle the audio!

        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(1, builder.build());
        }
    }

    private boolean requestAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            audioFocusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(audioFocusChangeListener)
                    .build();
            int result = audioManager.requestAudioFocus(audioFocusRequest);
            return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } else {
            int result = audioManager.requestAudioFocus(audioFocusChangeListener,
                    AudioManager.STREAM_NOTIFICATION,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
            return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        }
    }

    private void abandonAudioFocus() {
        if (audioManager == null) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (audioFocusRequest != null) {
                audioManager.abandonAudioFocusRequest(audioFocusRequest);
                audioFocusRequest = null;
            }
        } else {
            audioManager.abandonAudioFocus(audioFocusChangeListener);
        }
    }

    private final AudioManager.OnAudioFocusChangeListener audioFocusChangeListener = focusChange -> {
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS ||
            focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            stopAndReleasePlayer(); // Stop if someone else takes over the speakers
        }
    };

    // --- TIMER LOGIC ---
    private void startTimer(long millisInFuture) {
        if (timer != null) timer.cancel();
        timer = new CountDownTimer(millisInFuture, 1000) {
            @Override
            public void onTick(long millisUntilFinished) {
                currentTime = millisUntilFinished;
                updateDisplay();
            }

            @Override
            public void onFinish() {
                if (isWorkSession) {
                    // Work completed
                    isWorkSession = false;
                    sessionsCompleted++;
                    workSessionsSinceLongBreak++;
                    logEvent("Work session completed. Total work sessions: " + sessionsCompleted);

                    // Long break only after 4 work sessions (and not the first)
                    if (workSessionsSinceLongBreak % 4 == 0 && workSessionsSinceLongBreak > 0) {
                        currentTime = LONG_REST_DURATION;
                        playSoundAndNotify("Long break! Take a longer rest.");
                        logEvent("Long break started.");
                    } else {
                        currentTime = SHORT_REST_DURATION;
                        playSoundAndNotify("Work finished! Time for a short break.");
                        logEvent("Short break started.");
                    }
                } else {
                    // Rest completed
                    isWorkSession = true;
                    currentTime = WORK_DURATION;
                    playSoundAndNotify("Break finished! Back to work.");
                    logEvent("Break finished, work started.");
                }
                updateDisplay();

                if (!isPaused) {
                    startTimer(currentTime);
                }
            }
        }.start();
        isPaused = false;
        updateDisplay();
    }

    private void pauseTimer() {
        if (timer != null) {
            timer.cancel();
            timer = null;
        }
        isPaused = true;
        updateDisplay();
    }

    private void resetCurrent() {
        pauseTimer();
        if (isWorkSession) {
            currentTime = WORK_DURATION;
        } else {
            if (workSessionsSinceLongBreak % 4 == 0 && workSessionsSinceLongBreak > 0) {
                currentTime = LONG_REST_DURATION;
            } else {
                currentTime = SHORT_REST_DURATION;
            }
        }
        updateDisplay();
    }

    // Updated nextSession with counter increment when skipping work
    private void nextSession() {
        pauseTimer();
        if (isWorkSession) {
            // Skip work session – count it as completed
            sessionsCompleted++;
            workSessionsSinceLongBreak++;
            isWorkSession = false;
            if (workSessionsSinceLongBreak % 4 == 0 && workSessionsSinceLongBreak > 0) {
                currentTime = LONG_REST_DURATION;
            } else {
                currentTime = SHORT_REST_DURATION;
            }
            logEvent("Next session (work skipped) – sessions now " + sessionsCompleted);
        } else {
            // Skip rest – go to work without changing counters
            isWorkSession = true;
            currentTime = WORK_DURATION;
            logEvent("Next session (rest skipped)");
        }
        updateDisplay();
    }

    // Updated previousSession with counter decrement when going back from work
    private void previousSession() {
        pauseTimer();
        if (!isWorkSession) {
            // Currently in rest – go back to work
            isWorkSession = true;
            currentTime = WORK_DURATION;
            logEvent("Previous session (rest undone)");
        } else if (sessionsCompleted > 0) {
            // Currently in work and there are completed sessions – undo one work session
            sessionsCompleted--;
            workSessionsSinceLongBreak--;
            isWorkSession = false;
            // Determine rest type based on new workSessionsSinceLongBreak
            if (workSessionsSinceLongBreak % 4 == 0 && workSessionsSinceLongBreak > 0) {
                currentTime = LONG_REST_DURATION;
            } else {
                currentTime = SHORT_REST_DURATION;
            }
            logEvent("Previous session (work undone) – sessions now " + sessionsCompleted);
        } else {
            // No completed sessions to undo – do nothing
            Toast.makeText(this, "No previous session", Toast.LENGTH_SHORT).show();
        }
        updateDisplay();
    }

    private void adjustTime(int deltaSeconds) {
        long newTime = currentTime + deltaSeconds * 1000L;
        if (newTime < 1000) newTime = 1000;
        if (newTime > 99 * 60 * 1000) newTime = 99 * 60 * 1000;
        currentTime = newTime;
        logEvent("Time adjusted by " + deltaSeconds + " seconds to " + (currentTime/1000) + "s");
        updateDisplay();
    }

    private void showSetTimeDialog() {
        boolean wasRunning = !isPaused;
        if (wasRunning) {
            pauseTimer();
            logEvent("Timer auto-paused for time setting");
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Set Timer");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(50, 20, 50, 20);

        final EditText input = new EditText(this);
        input.setHint("Enter minutes (or mm:ss)");
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        layout.addView(input);

        builder.setView(layout);
        builder.setPositiveButton("Set", (dialog, which) -> {
            String text = input.getText().toString().trim();
            try {
                if (text.contains(":")) {
                    String[] parts = text.split(":");
                    if (parts.length == 2) {
                        int mins = Integer.parseInt(parts[0]);
                        int secs = Integer.parseInt(parts[1]);
                        if (secs >= 60) secs = 59;
                        currentTime = (mins * 60 + secs) * 1000L;
                    } else {
                        Toast.makeText(this, "Invalid format. Use mm or mm:ss", Toast.LENGTH_SHORT).show();
                        return;
                    }
                } else {
                    int mins = Integer.parseInt(text);
                    currentTime = mins * 60 * 1000L;
                }
                if (currentTime < 1000) currentTime = 1000;
                if (currentTime > 99 * 60 * 1000) currentTime = 99 * 60 * 1000;
                logEvent("Timer manually set to " + (currentTime/1000) + "s");
                updateDisplay();
            } catch (NumberFormatException e) {
                Toast.makeText(this, "Invalid number", Toast.LENGTH_SHORT).show();
            }
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    private void updateDisplay() {
        long totalSeconds = currentTime / 1000;
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        timerText.setText(String.format(Locale.US, "%02d:%02d", minutes, seconds));
        sessionTypeText.setText(isWorkSession ? "WORK" :
                (workSessionsSinceLongBreak % 4 == 0 && workSessionsSinceLongBreak > 0 ? "LONG REST" : "SHORT REST"));
        sessionsText.setText("Sessions: " + sessionsCompleted);
        startPauseButton.setText(isPaused ? "START" : "PAUSE");
    }

    private void loadDurations() {
        int workMin = prefs.getInt(KEY_WORK_MIN, 25);
        int shortRestMin = prefs.getInt(KEY_SHORT_REST_MIN, 5);
        int longRestMin = prefs.getInt(KEY_LONG_REST_MIN, 15);
        WORK_DURATION = workMin * 60 * 1000L;
        SHORT_REST_DURATION = shortRestMin * 60 * 1000L;
        LONG_REST_DURATION = longRestMin * 60 * 1000L;
    }

    private void saveDurations(int workMin, int shortRestMin, int longRestMin) {
        prefs.edit()
                .putInt(KEY_WORK_MIN, workMin)
                .putInt(KEY_SHORT_REST_MIN, shortRestMin)
                .putInt(KEY_LONG_REST_MIN, longRestMin)
                .apply();
        WORK_DURATION = workMin * 60 * 1000L;
        SHORT_REST_DURATION = shortRestMin * 60 * 1000L;
        LONG_REST_DURATION = longRestMin * 60 * 1000L;
    }

    private void saveSoundType(int type) {
        soundType = type;
        prefs.edit().putInt(KEY_SOUND_TYPE, type).apply();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Pomodoro Timer Alerts",
                    // IMPORTANCE_LOW ensures the notification is silent
                    NotificationManager.IMPORTANCE_LOW 
            );
            channel.setDescription("Silent notifications for session completion");
            channel.setSound(null, null); // Double-check it has no sound attached
            
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private void logEvent(String event) {
        try {
            FileOutputStream fos = openFileOutput(LOG_FILE, MODE_APPEND);
            OutputStreamWriter writer = new OutputStreamWriter(fos);
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
            String timestamp = sdf.format(new Date());
            writer.append(timestamp).append(" - ").append(event).append("\n");
            writer.close();
            fos.close();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void showSettingsDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(50, 20, 50, 20);

        final EditText workInput = new EditText(this);
        workInput.setHint("Work minutes");
        workInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        workInput.setText(String.valueOf(prefs.getInt(KEY_WORK_MIN, 25)));
        layout.addView(workInput);

        final EditText shortRestInput = new EditText(this);
        shortRestInput.setHint("Short break minutes");
        shortRestInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        shortRestInput.setText(String.valueOf(prefs.getInt(KEY_SHORT_REST_MIN, 5)));
        layout.addView(shortRestInput);

        final EditText longRestInput = new EditText(this);
        longRestInput.setHint("Long break minutes");
        longRestInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        longRestInput.setText(String.valueOf(prefs.getInt(KEY_LONG_REST_MIN, 15)));
        layout.addView(longRestInput);

        final String[] soundOptions = {"Notification", "Alarm", "Ringtone"};
        int currentSound = prefs.getInt(KEY_SOUND_TYPE, 0);
        final TextView soundLabel = new TextView(this);
        soundLabel.setText("Sound: " + soundOptions[currentSound]);
        soundLabel.setPadding(0, 20, 0, 10);
        layout.addView(soundLabel);

        Button soundButton = new Button(this);
        soundButton.setText("Change Sound");
        soundButton.setOnClickListener(v -> {
            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            builder.setTitle("Choose Sound");
            builder.setItems(soundOptions, (dialog, which) -> {
                soundLabel.setText("Sound: " + soundOptions[which]);
                saveSoundType(which);
            });
            builder.show();
        });
        layout.addView(soundButton);

        Button testSoundButton = new Button(this);
        testSoundButton.setText("Test Sound");
        testSoundButton.setOnClickListener(v -> {
            Toast.makeText(this, "Testing sound...", Toast.LENGTH_SHORT).show();
            triggerSoundPlayback(); 
        });
        layout.addView(testSoundButton);

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Settings");
        builder.setView(layout);
        builder.setPositiveButton("Save", (dialog, which) -> {
            try {
                int workMin = Integer.parseInt(workInput.getText().toString());
                int shortRestMin = Integer.parseInt(shortRestInput.getText().toString());
                int longRestMin = Integer.parseInt(longRestInput.getText().toString());
                if (workMin < 1 || shortRestMin < 1 || longRestMin < 1) {
                    Toast.makeText(this, "Minutes must be at least 1", Toast.LENGTH_SHORT).show();
                    return;
                }
                saveDurations(workMin, shortRestMin, longRestMin);
                resetCurrent();
                logEvent("Settings changed: work=" + workMin + ", short=" + shortRestMin + ", long=" + longRestMin + ", sound=" + soundOptions[soundType]);
                Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show();
            } catch (NumberFormatException e) {
                Toast.makeText(this, "Invalid number", Toast.LENGTH_SHORT).show();
            }
        });
        builder.setNegativeButton("Cancel", null);
        builder.show();
    }

    private void showLogsDialog() {
        StringBuilder logs = new StringBuilder();
        try {
            FileInputStream fis = openFileInput(LOG_FILE);
            BufferedReader reader = new BufferedReader(new InputStreamReader(fis));
            String line;
            while ((line = reader.readLine()) != null) {
                logs.append(line).append("\n");
            }
            reader.close();
            fis.close();
        } catch (Exception e) {
            logs.append("No logs yet.");
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Session Logs");

        TextView textView = new TextView(this);
        textView.setText(logs.toString());
        textView.setTextSize(12);
        textView.setPadding(50, 20, 50, 20);

        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(textView);

        builder.setView(scrollView);
        builder.setPositiveButton("Close", null);
        builder.show();
    }
}
