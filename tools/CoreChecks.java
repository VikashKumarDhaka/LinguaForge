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
        String matchId = "00000000-0000-4000-8000-000000000000";
        String callPath = "/vpaas-magic-cookie-0123456789abcdef0123456789abcdef/linguaforge-" + matchId;
        String signedCall = "https://8x8.vc" + callPath + "?jwt=header.body.signature";
        String resolved = MatchLinks.call(signedCall, matchId);
        require(resolved.startsWith(signedCall + "#") && resolved.contains("startWithAudioMuted=true")
                && resolved.contains("startWithVideoMuted=true"), "Scoped browser call defaults");
        for (String input : new String[]{signedCall.replace("8x8.vc", "8x8.vc.example.org"),
                signedCall.replace("https:", "http:"), signedCall + "&redirect=example.org",
                signedCall + "#option=true", "https://8x8.vc" + callPath,
                signedCall.replace("8x8.vc", "8x8.vc:9443")}) {
            require(MatchLinks.call(input, matchId).isEmpty(), "Match calls require the expected provider and token shape");
        }
        require(MatchLinks.call(signedCall, "00000000-0000-4000-8000-000000000001").isEmpty(),
                "The room must match this learner’s accepted session");
        System.out.println("Core checks passed for review scheduling, peer invites and scoped partner calls.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
