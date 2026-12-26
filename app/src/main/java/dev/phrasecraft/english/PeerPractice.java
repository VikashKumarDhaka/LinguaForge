package dev.phrasecraft.english;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.UUID;

final class PeerPractice {
    record Round(String title, String situation, String first, String second, String group, String feedback) {}

    static final Round[] ROUNDS = {
        new Round("Plan a day out",
                "Your group has one free afternoon and a limited budget. Choose one plan everyone can join.",
                "Offer a place, an approximate cost and a reason.",
                "Ask about timing or access, then suggest an alternative.",
                "Agree on one option. Name the meeting place, time and person who will confirm it.",
                "Did each person get a turn? Was the final plan specific enough to act on?"),
        new Round("Resolve a booking mix-up",
                "Two confirmations show different times. Keep the date, resolve the time and agree on a next step.",
                "Explain the booking you expected and name the conflicting detail.",
                "Ask for a reference or repeat the time in a second way.",
                "Choose what to verify. Assign a person to follow up and state a deadline.",
                "Listen for one polite clarification and a clear closing summary."),
        new Round("Make a group decision",
                "Choose an indoor or outdoor location for an event. Rain is possible and one guest needs step-free access.",
                "Propose a venue and explain how it handles one of the constraints.",
                "Paraphrase that concern and explain a trade-off.",
                "Invite one contribution from each person, then state the decision and what is still open.",
                "Name a helpful phrase you heard. Ask for one improvement before repeating the exchange."),
        new Round("Explain a useful process",
                "Help a newcomer borrow an item from an imaginary club. There are three steps and a return deadline.",
                "Describe the steps slowly and state the deadline.",
                "Repeat the rule in your own words and ask one question.",
                "Check the repeated plan for missing details. Add one short example.",
                "Could the newcomer follow the instructions without guessing a step?")
    };

    static String createCall() {
        return "https://meet.jit.si/LinguaForge-" + UUID.randomUUID();
    }

    static String normalize(String input, boolean conversation) {
        if (input == null || input.length() > 2048) return "";
        try {
            String candidate = input.trim();
            if (!conversation) {
                int alias = candidate.indexOf("#/#");
                if (alias >= 0) {
                    candidate = candidate.substring(0, alias + 2) + "%23" + candidate.substring(alias + 3);
                }
            }
            URI uri = new URI(candidate);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || uri.getPort() != -1) return "";
            String host = uri.getHost();
            if (conversation && "meet.jit.si".equalsIgnoreCase(host)
                    && uri.getRawPath().matches("/[a-zA-Z0-9_-]{3,125}")
                    && uri.getRawQuery() == null && uri.getRawFragment() == null) {
                return uri.toASCIIString();
            }
            if (!conversation && "matrix.to".equalsIgnoreCase(host)
                    && (uri.getRawPath().equals("/") || uri.getRawPath().isEmpty())
                    && uri.getRawQuery() == null && isMatrixRoom(uri.getRawFragment())) {
                return uri.toASCIIString();
            }
        } catch (URISyntaxException e) {
            return "";
        }
        return "";
    }

    private static boolean isMatrixRoom(String fragment) {
        if (fragment == null) return false;
        // Matrix room IDs and aliases start with ! and #. Matrix.to can percent-encode them.
        return fragment.matches("/(?:[!#]|%21|%23)[^/?\\s]+(?:\\?via=[^#\\s]+)?");
    }

    private PeerPractice() {}
}
