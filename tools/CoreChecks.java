package dev.phrasecraft.english;

public final class CoreChecks {
    public static void main(String[] args) {
        var recall = ReviewSchedule.Recall.INDEPENDENT;
        long day = 20_000;
        int strength = 0;
        for (int interval : new int[]{1, 3, 7, 14, 30, 30}) {
            var schedule = ReviewSchedule.after(strength, day, recall);
            require(schedule.dueDay() == day + interval, "Review interval");
            strength = schedule.strength();
            day = schedule.dueDay();
        }
        require(strength == 5, "Review strength is capped");
        require(ReviewSchedule.after(strength, day, ReviewSchedule.Recall.DIFFICULT)
                .equals(new ReviewSchedule.Next(0, day + 1)), "Difficult review");
        require(ReviewSchedule.after(strength, day, ReviewSchedule.Recall.PARTIAL)
                .equals(new ReviewSchedule.Next(4, day + 1)), "Partial review");

        String call = PeerPractice.createCall();
        require(PeerPractice.normalize(call, true).equals(call), "Generated call is accepted");
        require(!PeerPractice.createCall().equals(call), "Call invites have distinct room names");
        require(PeerPractice.normalize("https://matrix.to/#/#english:matrix.org", false)
                .equals("https://matrix.to/#/%23english:matrix.org"), "Matrix alias");
        require(!PeerPractice.normalize("https://matrix.to/#/%21abc:matrix.org?via=matrix.org", false)
                .isEmpty(), "Matrix room ID");
        for (String input : new String[]{"", "http://meet.jit.si/Example", "https://example.org/Example",
                "https://meet.jit.si/", "https://meet.jit.si/Example/another",
                "https://meet.jit.si/Example?option=value", "https://meet.jit.si:8443/Example"}) {
            require(PeerPractice.normalize(input, true).isEmpty(), "Call input constraints");
        }
        require(PeerPractice.normalize("https://matrix.to/#/@example:matrix.org", false).isEmpty(),
                "Matrix rooms only");
        System.out.println("Core checks passed for review scheduling and peer invites.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
