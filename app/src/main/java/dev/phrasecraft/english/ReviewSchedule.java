package dev.phrasecraft.english;

final class ReviewSchedule {
    private static final int[] INTERVALS = {1, 3, 7, 14, 30};

    enum Recall { DIFFICULT, PARTIAL, INDEPENDENT }

    record Next(int strength, long dueDay) {}

    static Next after(int previousStrength, long today, Recall recall) {
        int strength = Math.max(0, Math.min(INTERVALS.length, previousStrength));
        return switch (recall) {
            case DIFFICULT -> new Next(0, today + 1);
            case PARTIAL -> new Next(Math.max(0, strength - 1), today + 1);
            case INDEPENDENT -> new Next(Math.min(INTERVALS.length, strength + 1),
                    today + INTERVALS[Math.min(strength, INTERVALS.length - 1)]);
        };
    }

    private ReviewSchedule() {}
}
