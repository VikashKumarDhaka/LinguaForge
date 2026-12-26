package dev.phrasecraft.english;

import android.content.res.AssetManager;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Random;

final class Curriculum {
    static final int[] DURATIONS = {15, 30, 90};

    enum Track {
        SPOKEN("spoken", "Spoken English", "Speak clearly in everyday conversations, calls and groups."),
        GRAMMAR("grammar", "Grammar", "Use English grammar to write and speak with greater precision.");

        final String key;
        final String label;
        final String description;

        Track(String key, String label, String description) {
            this.key = key;
            this.label = label;
            this.description = description;
        }

        static Track parse(String key) {
            return GRAMMAR.key.equals(key) ? GRAMMAR : SPOKEN;
        }
    }

    record Question(String prompt, String answer, String distractor1, String distractor2, String feedback) {
        List<String> choices(int seed) {
            List<String> choices = new ArrayList<>(Arrays.asList(answer, distractor1, distractor2));
            Collections.shuffle(choices, new Random(seed));
            return choices;
        }
    }

    record Lesson(Track track, int day, String title, String goal, String explanation,
                  String model, Question question, String task) {
        String id() {
            return track.key + "-" + day;
        }
    }

    private final EnumMap<Track, List<Lesson>> lessons = new EnumMap<>(Track.class);
    private final EnumMap<Track, List<Question>> checkpoints = new EnumMap<>(Track.class);

    Curriculum(AssetManager assets) throws IOException {
        for (Track track : Track.values()) {
            List<Lesson> course = new ArrayList<>();
            for (String[] fields : read(assets, track.key + ".txt", 10)) {
                Question question = new Question(fields[4], fields[5], fields[6], fields[7], fields[8]);
                course.add(new Lesson(track, course.size() + 1, fields[0], fields[1],
                        fields[2], fields[3], question, fields[9]));
            }
            if (course.size() != 90) {
                throw new IOException("Expected 90 lessons for " + track);
            }
            lessons.put(track, Collections.unmodifiableList(course));
            checkpoints.put(track, new ArrayList<>());
        }
        int[] stages = {0, 15, 30, 90};
        int row = 0;
        for (String[] fields : read(assets, "checkpoints.txt", 7)) {
            Track track = Track.parse(fields[0]);
            if (row >= 48 || !track.key.equals(fields[0]) || row / 24 != track.ordinal()
                    || !Integer.toString(stages[(row % 24) / 6]).equals(fields[1])) {
                throw new IOException("Unexpected checkpoint row " + (row + 1));
            }
            checkpoints.get(track).add(new Question(fields[2], fields[3], fields[4], fields[5], fields[6]));
            row++;
        }
        if (row != 48) {
            throw new IOException("Expected 48 checkpoint questions");
        }
    }

    Lesson lesson(Track track, int day) {
        return lessons.get(track).get(day - 1);
    }

    List<Lesson> lessons(Track track) {
        return lessons.get(track);
    }

    List<Question> checkpoint(Track track, int stage) {
        int offset = switch (stage) {
            case 15 -> 6;
            case 30 -> 12;
            case 90 -> 18;
            default -> 0;
        };
        return checkpoints.get(track).subList(offset, offset + 6);
    }

    private static List<String[]> read(AssetManager assets, String name, int columns) throws IOException {
        List<String[]> rows = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                assets.open(name), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                String[] fields = line.split("\\|", -1);
                if (fields.length != columns) {
                    throw new IOException("Invalid content in " + name + " at row " + (rows.size() + 1));
                }
                for (String field : fields) {
                    if (field.trim().isEmpty()) {
                        throw new IOException("Empty content in " + name + " at row " + (rows.size() + 1));
                    }
                }
                rows.add(fields);
            }
        }
        return rows;
    }
}
