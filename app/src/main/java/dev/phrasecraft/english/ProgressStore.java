package dev.phrasecraft.english;

import android.content.Context;
import android.content.SharedPreferences;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import dev.phrasecraft.english.Curriculum.Lesson;
import dev.phrasecraft.english.Curriculum.Track;

final class ProgressStore {
    private final SharedPreferences values;

    ProgressStore(Context context) {
        values = context.getSharedPreferences("practice", Context.MODE_PRIVATE);
    }

    boolean hasPlan() {
        return values.contains("track");
    }

    Track track() {
        return Track.parse(values.getString("track", Track.SPOKEN.key));
    }

    int duration() {
        int duration = values.getInt("duration." + track().key, 15);
        return duration == 30 || duration == 90 ? duration : 15;
    }

    void setPlan(Track track, int duration) {
        values.edit().putString("track", track.key).putInt("duration." + track.key, duration).apply();
    }

    boolean completed(Lesson lesson) {
        return values.contains(dueKey(lesson));
    }

    long due(Lesson lesson) {
        return values.getLong(dueKey(lesson), Long.MAX_VALUE);
    }

    static long today() {
        return LocalDate.now().toEpochDay();
    }

    int completedCount(Curriculum curriculum, Track track, int duration) {
        int count = 0;
        for (int day = 1; day <= duration; day++) {
            if (completed(curriculum.lesson(track, day))) count++;
        }
        return count;
    }

    void complete(Lesson lesson) {
        if (!completed(lesson)) {
            values.edit().putLong(dueKey(lesson), today() + 1).apply();
        }
    }

    void review(Lesson lesson, ReviewSchedule.Recall recall) {
        if (!completed(lesson)) return;
        long today = today();
        if (due(lesson) > today) return;
        String strengthKey = "strength." + lesson.id();
        ReviewSchedule.Next next = ReviewSchedule.after(values.getInt(strengthKey, 0), today, recall);
        values.edit().putInt(strengthKey, next.strength()).putLong(dueKey(lesson), next.dueDay()).apply();
    }

    List<Lesson> dueLessons(Curriculum curriculum) {
        List<Lesson> result = new ArrayList<>();
        long today = today();
        for (Track track : Track.values()) {
            for (Lesson lesson : curriculum.lessons(track)) {
                if (due(lesson) <= today) result.add(lesson);
            }
        }
        result.sort(Comparator.comparingLong(this::due));
        return result;
    }

    int checkpoint(Track track, int stage) {
        return values.getInt("checkpoint." + track.key + "." + stage, -1);
    }

    int checkpointAnswers(Track track, int stage) {
        return values.getInt("checkpoint.answers." + track.key + "." + stage, -1);
    }

    void saveCheckpoint(Track track, int stage, int score, int answers) {
        values.edit()
                .putInt("checkpoint." + track.key + "." + stage, score)
                .putInt("checkpoint.answers." + track.key + "." + stage, answers)
                .apply();
    }

    float speed() {
        return values.getBoolean("slower", false) ? 0.78f : 1.0f;
    }

    void setSlower(boolean slower) {
        values.edit().putBoolean("slower", slower).apply();
    }

    String link(String key) {
        return values.getString("link." + key, "");
    }

    void setLink(String key, String value) {
        values.edit().putString("link." + key, value).apply();
    }

    void clear() {
        values.edit().clear().apply();
    }

    private static String dueKey(Lesson lesson) {
        return "due." + lesson.id();
    }
}
