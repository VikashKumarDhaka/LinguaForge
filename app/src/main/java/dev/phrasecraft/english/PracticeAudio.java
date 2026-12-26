package dev.phrasecraft.english;

import android.app.Activity;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.speech.tts.UtteranceProgressListener;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

final class PracticeAudio {
    private final Activity activity;
    private final File directory;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private Voice offlineVoice;
    private MediaRecorder recorder;
    private MediaPlayer player;
    private File pending;
    private File destination;
    private Runnable timeout;
    private Consumer<String> recordingStatus;
    private boolean destroyed;
    private int modelRequest;

    PracticeAudio(Activity activity) {
        this.activity = activity;
        directory = new File(activity.getFilesDir(), "rehearsals");
        File[] interrupted = directory.listFiles((dir, name) -> name.startsWith("pending-"));
        if (interrupted != null) {
            for (File file : interrupted) file.delete();
        }
    }

    boolean speak(String text, float rate, Consumer<String> feedback) {
        int request = ++modelRequest;
        if (tts == null) {
            tts = new TextToSpeech(activity, status -> handler.post(() -> {
                if (destroyed || tts == null) return;
                if (status == TextToSpeech.SUCCESS) {
                    Set<Voice> voices = tts.getVoices();
                    if (voices != null) {
                        offlineVoice = voices.stream()
                                .filter(voice -> "en".equals(voice.getLocale().getLanguage()))
                                .filter(voice -> !voice.isNetworkConnectionRequired())
                                .filter(voice -> voice.getFeatures() == null
                                        || !voice.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
                                .max(Comparator.comparingInt((Voice voice) -> voice.getLocale().equals(Locale.US) ? 1 : 0)
                                        .thenComparingInt(Voice::getQuality)
                                        .thenComparing(Voice::getName))
                                .orElse(null);
                    }
                }
                if (request != modelRequest) return;
                if (offlineVoice == null) {
                    feedback.accept("Install an offline English voice in Android’s text-to-speech settings, then reopen LinguaForge. The model text is available here.");
                } else if (activity.hasWindowFocus()) {
                    speak(text, rate, feedback);
                }
            }));
            feedback.accept("Checking for an offline English voice…");
            return false;
        }
        if (offlineVoice == null) {
            feedback.accept("Audio needs an installed offline English voice. Use the model text or check Android’s text-to-speech settings.");
            return false;
        }
        stopPlayback();
        String unavailable = "The offline voice could not play. You can read the model text and try again.";
        if (tts.setVoice(offlineVoice) != TextToSpeech.SUCCESS
                || tts.setSpeechRate(rate) != TextToSpeech.SUCCESS) {
            feedback.accept(unavailable);
            return false;
        }
        String utterance = "lesson-model-" + request;
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String id) {}

            @Override
            public void onDone(String id) {
                if (utterance.equals(id)) handler.post(() -> {
                    if (request == modelRequest) feedback.accept("Model playback finished.");
                });
            }

            @Override
            @SuppressWarnings("deprecation")
            public void onError(String id) {
                if (utterance.equals(id)) handler.post(() -> {
                    if (request == modelRequest) feedback.accept(unavailable);
                });
            }
        });
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utterance) != TextToSpeech.SUCCESS) {
            feedback.accept(unavailable);
            return false;
        }
        feedback.accept("Playing the English model.");
        return true;
    }

    boolean hasRecording(String id) {
        return recordingFile(id).isFile();
    }

    boolean isRecording() {
        return recorder != null;
    }

    boolean canStore() {
        return directory.isDirectory() || directory.mkdirs();
    }

    @SuppressWarnings("deprecation")
    void start(String id, Consumer<String> status) {
        if (recorder != null) return;
        silence();
        try {
            if (!canStore()) throw new IOException("No recording directory");
            pending = File.createTempFile("pending-", ".m4a", directory);
            destination = recordingFile(id);
            recorder = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(activity) : new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioEncodingBitRate(64_000);
            recorder.setAudioSamplingRate(44_100);
            recorder.setOutputFile(pending.getAbsolutePath());
            recorder.setOnErrorListener((source, what, extra) -> {
                if (source != recorder) return;
                releaseRecording();
                status.accept("Recording stopped because the microphone became unavailable.");
            });
            recorder.prepare();
            recorder.start();
            recordingStatus = status;
            timeout = () -> finish(true);
            handler.postDelayed(timeout, 110_000);
            status.accept("Recording… Speak now. Maximum 1 minute 50 seconds.");
        } catch (IOException | RuntimeException e) {
            releaseRecording();
            status.accept("Couldn’t start recording. You can practice aloud without saving audio.");
        }
    }

    void finish(boolean notify) {
        if (recorder == null) return;
        Consumer<String> status = recordingStatus;
        String message;
        try {
            recorder.stop();
            Files.move(pending.toPath(), destination.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            message = "Recording saved on this phone.";
        } catch (IOException | RuntimeException e) {
            message = "Recording couldn’t be saved. Your previous recording is still available if you had one.";
        } finally {
            releaseRecording();
        }
        if (notify && status != null) status.accept(message);
    }

    void play(String id, Consumer<String> status) {
        if (isRecording()) return;
        silence();
        try {
            player = new MediaPlayer();
            player.setDataSource(recordingFile(id).getAbsolutePath());
            player.setOnPreparedListener(current -> {
                if (player != current) return;
                current.start();
                status.accept("Playing your recording.");
            });
            player.setOnCompletionListener(current -> {
                if (player != current) return;
                stopPlayback();
                status.accept("Recording finished.");
            });
            player.setOnErrorListener((current, what, extra) -> {
                if (player == current) {
                    stopPlayback();
                    status.accept("Couldn’t play this recording.");
                }
                return true;
            });
            player.prepareAsync();
        } catch (IOException | RuntimeException e) {
            stopPlayback();
            status.accept("Couldn’t play this recording.");
        }
    }

    boolean delete(String id) {
        silence();
        File file = recordingFile(id);
        return !file.exists() || file.delete();
    }

    boolean deleteAll() {
        finish(false);
        silence();
        File[] files = directory.listFiles();
        if (files == null) return !directory.exists();
        boolean deleted = true;
        for (File file : files) {
            if (!file.delete()) deleted = false;
        }
        return deleted;
    }

    void silence() {
        modelRequest++;
        if (tts != null) tts.stop();
        stopPlayback();
    }

    void close() {
        destroyed = true;
        finish(false);
        silence();
        if (tts != null) tts.shutdown();
        handler.removeCallbacksAndMessages(null);
    }

    private void stopPlayback() {
        if (player != null) {
            player.release();
            player = null;
        }
    }

    private File recordingFile(String id) {
        return new File(directory, id + ".m4a");
    }

    private void releaseRecording() {
        if (timeout != null) handler.removeCallbacks(timeout);
        timeout = null;
        if (recorder != null) {
            recorder.release();
            recorder = null;
        }
        if (pending != null) pending.delete();
        pending = null;
        destination = null;
        recordingStatus = null;
    }
}
