package dev.phrasecraft.english;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static dev.phrasecraft.english.Ui.*;

final class MatchPractice {
    private enum Phase { IDLE, SEARCHING, MATCHED }

    private record ViewState(Phase phase, String match, int topic, boolean accepted, boolean partnerAccepted,
                             boolean host) {
        static final ViewState IDLE = new ViewState(Phase.IDLE, "", 0, false, false, false);
        static final ViewState SEARCHING = new ViewState(Phase.SEARCHING, "", 0, false, false, false);

        static ViewState from(JSONObject result) throws MatchClient.ServiceError {
            switch (result.optString("state")) {
                case "idle": return IDLE;
                case "searching": return SEARCHING;
                case "matched":
                    String id = result.optString("match");
                    int topic = result.optInt("topic", -1);
                    if (!id.matches(MatchLinks.UUID_PATTERN) || topic < 0 || topic >= PeerPractice.ROUNDS.length) break;
                    return new ViewState(Phase.MATCHED, id, topic, result.optBoolean("accepted"),
                            result.optBoolean("partnerAccepted"), result.optBoolean("host"));
            }
            throw new MatchClient.ServiceError("unavailable");
        }
    }

    private static final String RULES = "Adults 18 and over only. Use the call to practice English. Treat your partner respectfully. "
            + "Harassment, sexual content, recording a partner without permission and sharing personal contact details are prohibited. "
            + "You can leave, block or report. LinguaForge sends a device-specific practice identifier to its matching service. "
            + "Jitsi handles the call. If you report someone, a moderator can see the selected reason and pseudonymous session details.";

    private final Activity activity;
    private final Ui ui;
    private final Predicate<String> openCall;
    private final SharedPreferences preferences;
    private final MatchClient client;
    private final boolean configured;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final Runnable poll = this::poll;

    private LinearLayout panel;
    private boolean visible;
    private boolean closed;
    private boolean actionPending;
    private boolean polling;
    private int generation;
    private String attempt;
    private String latest;
    private ViewState state = ViewState.IDLE;
    private String notice = "";

    MatchPractice(Activity activity, Ui ui, String origin, Predicate<String> openCall) {
        this.activity = activity;
        this.ui = ui;
        this.openCall = openCall;
        configured = !origin.isEmpty();
        client = new MatchClient(origin);
        preferences = activity.getSharedPreferences("partner_practice", Activity.MODE_PRIVATE);
        attempt = preferences.getString("attempt", "");
        latest = preferences.getString("latest_match", "");
    }

    void attach(LinearLayout content) {
        panel = ui.column();
        ui.add(content, panel, 0);
        redraw();
    }

    void resume() {
        visible = true;
        schedule(0);
    }

    void pause() {
        visible = false;
        main.removeCallbacks(poll);
    }

    void leaveScreen() {
        pause();
        panel = null;
        String previous = attempt;
        clearAttempt();
        notice = "";
        if (configured && !previous.isEmpty()) network.execute(() -> cancel(previous));
    }

    void close() {
        pause();
        panel = null;
        closed = true;
        main.removeCallbacksAndMessages(null);
        network.shutdown();
    }

    void reset() {
        leaveScreen();
        latest = "";
        preferences.edit().clear().putBoolean("reset_key", true).apply();
        network.execute(() -> {
            try {
                client.forgetIdentity();
                preferences.edit().remove("reset_key").apply();
            } catch (Exception ignored) {
                // A later opt-in retries deletion before the app requests a new identity.
            }
        });
    }

    private void redraw() {
        if (panel == null) return;
        panel.removeAllViews();
        LinearLayout card = ui.card(WHITE);
        ui.add(card, ui.display("Partner Practice", 31, INK), 0);
        ui.add(card, ui.text("Practice a short English conversation with one other learner. Both people choose whether to join.",
                16, MUTED, false), 7);
        if (!configured) {
            ui.add(card, ui.text("Random matching is currently unavailable. You can still create a Jitsi invite under Together.",
                    16, MUTED, false), 10);
            ui.add(panel, card, 0);
            return;
        }
        if (!notice.isEmpty()) {
            android.widget.TextView status = ui.status();
            ui.updateStatus(status, notice, BRAND);
            ui.add(card, status, 9);
        }
        if (state.phase == Phase.MATCHED) {
            showPair(card);
        } else if (!attempt.isEmpty()) {
            ui.add(card, ui.heading("Finding a partner…", 20, INK), 12);
            ui.add(card, ui.text("Keep this screen open. You can cancel at any time.", 15, MUTED, false), 5);
            button(card, "Cancel search", WHITE, this::leave);
        } else {
            button(card, "Find a practice partner", BRAND, this::optIn);
            button(card, "Practice rules", WHITE, () -> new AlertDialog.Builder(activity)
                    .setTitle("Practice rules").setMessage(RULES).setPositiveButton("Close", null).show());
            if (!latest.isEmpty()) button(card, "Safety options for last match", WHITE, this::safety);
        }
        ui.add(panel, card, 0);
    }

    private void showPair(LinearLayout card) {
        boolean ready = state.accepted && state.partnerAccepted;
        ui.add(card, ui.heading(ready ? "Ready to call" : "Practice partner found", 20, INK), 13);
        PeerPractice.Round topic = PeerPractice.ROUNDS[state.topic];
        ui.add(card, ui.text(topic.title(), 17, INK, true), 7);
        ui.add(card, ui.text(topic.situation(), 16, INK, false), 5);
        ui.add(card, ui.text(state.host ? topic.first() : topic.second(), 16, MUTED, false), 6);
        if (ready) {
            ui.add(card, ui.text(state.host
                    ? "Open the Jitsi call in your browser to start the room. Unmute when you’re ready."
                    : "Open the Jitsi call in your browser. If the room hasn’t started, wait for your partner to join.",
                    15, MUTED, false), 8);
            button(card, "Open practice call", BRAND, this::call);
        } else if (state.accepted) {
            ui.add(card, ui.text("Waiting for your partner to accept.", 15, MUTED, false), 8);
        } else {
            button(card, "Accept match", BRAND, () -> send("accept", field("match", state.match), false, this::update));
        }
        button(card, ready ? "End match" : "Skip match", WHITE, this::leave);
        button(card, "Block or report", WHITE, this::safety);
        if (ready) {
            ui.add(card, ui.text("To leave a call already open in your browser, hang up there too.", 14, MUTED, false), 7);
        }
    }

    private void button(LinearLayout parent, String label, int background, Runnable action) {
        android.widget.Button button = ui.button(label, background, background == BRAND ? WHITE : BRAND, action);
        button.setEnabled(!actionPending);
        ui.add(parent, button, 8);
    }

    private void optIn() {
        if (preferences.getBoolean("agreed_v1", false)) {
            join();
            return;
        }
        new AlertDialog.Builder(activity).setTitle("Before you match")
                .setMessage(RULES)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("I’m 18+ and agree", (dialog, chosen) -> {
                    preferences.edit().putBoolean("agreed_v1", true).apply();
                    join();
                }).show();
    }

    private void join() {
        attempt = UUID.randomUUID().toString();
        preferences.edit().putString("attempt", attempt).apply();
        JSONObject body = field("attempt", attempt);
        put(body, "rules", 1);
        send("join", body, false, this::update);
    }

    private void leave() {
        if (attempt.isEmpty()) return;
        send("leave", field("attempt", attempt), false, response -> {
            clearAttempt();
            notice = "You left the session.";
        });
    }

    private void call() {
        String match = state.match;
        send("call", field("match", match), false, response -> {
            String url = MatchLinks.call(response.optString("callUrl"), match);
            if (visible && (url.isEmpty() || !openCall.test(url))) {
                notice = "The practice call couldn’t open. Check that a default browser is available.";
            }
        });
    }

    private void safety() {
        String match = state.phase == Phase.MATCHED ? state.match : latest;
        if (match.isEmpty()) return;
        new AlertDialog.Builder(activity).setTitle("Safety options")
                .setItems(new String[]{"Block this learner", "Report and block"}, (dialog, chosen) -> {
                    if (chosen == 0) {
                        new AlertDialog.Builder(activity).setTitle("Block this learner?")
                                .setMessage("This ends the match and prevents this installation from being paired with yours again for 30 days.")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Block learner", (d, w) -> safetyAction("block", match, null))
                                .show();
                    } else {
                        String[] labels = {"Harassment", "Sexual content", "Suspected underage learner", "Unsafe behavior", "Other"};
                        String[] reasons = {"harassment", "sexual_content", "suspected_minor", "unsafe_behavior", "other"};
                        new AlertDialog.Builder(activity).setTitle("Select a report reason")
                                .setItems(labels, (d, reason) -> safetyAction("report", match, reasons[reason]))
                                .setNegativeButton("Cancel", null).show();
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    private void safetyAction(String operation, String match, String reason) {
        JSONObject request = field("match", match);
        if (reason != null) put(request, "reason", reason);
        send(operation, request, false, response -> {
            if (!response.optBoolean("saved")) {
                notice = "Your safety action couldn’t be saved. Please try again.";
                return;
            }
            if (state.match.equals(match)) clearAttempt();
            if (latest.equals(match)) {
                latest = "";
                preferences.edit().remove("latest_match").apply();
            }
            notice = reason == null ? "Learner blocked." : "Report sent. Learner blocked.";
        });
    }

    private void poll() {
        if (visible && !closed && !attempt.isEmpty() && !actionPending && !polling) {
            send("status", field("attempt", attempt), true, this::update);
        }
    }

    private void schedule(long delay) {
        main.removeCallbacks(poll);
        if (visible && configured && !closed && !attempt.isEmpty()) main.postDelayed(poll, delay);
    }

    private void update(JSONObject response) {
        try {
            ViewState next = ViewState.from(response);
            if (next.phase == Phase.IDLE) {
                clearAttempt();
                notice = "The search or match ended. You can try again when you’re ready.";
                return;
            }
            if (next.phase == Phase.MATCHED && !next.match.equals(latest)) {
                latest = next.match;
                preferences.edit().putString("latest_match", latest).apply();
            }
            state = next;
        } catch (MatchClient.ServiceError e) {
            notice = "The matching service returned an unexpected response.";
        }
    }

    private void send(String operation, JSONObject body, boolean background, Consumer<JSONObject> success) {
        if (closed || !configured || actionPending || (background && polling)) return;
        if (background) polling = true;
        else {
            actionPending = true;
            notice = "";
            redraw();
        }
        int requestGeneration = generation;
        network.execute(() -> {
            JSONObject result = null;
            String failure = null;
            try {
                if (preferences.getBoolean("reset_key", false)) {
                    client.forgetIdentity();
                    preferences.edit().remove("reset_key").apply();
                }
                result = client.post(operation, body);
            } catch (MatchClient.ServiceError error) {
                failure = error.code;
            } catch (Exception error) {
                failure = "unavailable";
            }
            JSONObject completed = result;
            String problem = failure;
            main.post(() -> {
                if (closed || requestGeneration != generation) return;
                if (background) polling = false;
                else actionPending = false;
                ViewState before = state;
                String oldNotice = notice;
                if (problem == null) {
                    if (!actionPending) {
                        notice = "";
                        success.accept(completed);
                    }
                } else if (!actionPending) {
                    showError(problem, background);
                }
                if (!background || !before.equals(state) || !oldNotice.equals(notice)) redraw();
                schedule(problem == null ? 3_500 : 8_000);
            });
        });
    }

    private void showError(String problem, boolean background) {
        switch (problem) {
            case "rate_limited" -> notice = "Too many requests. Wait a minute and try again.";
            case "suspended" -> {
                clearAttempt();
                notice = "Partner Practice is temporarily restricted for this installation.";
            }
            case "expired", "not_found" -> {
                if (background) clearAttempt();
                notice = "This match is no longer available.";
            }
            case "busy" -> {
                clearAttempt();
                notice = "A previous search is ending. Wait a short time and try again.";
            }
            case "waiting" -> notice = "Your partner still needs to accept.";
            default -> notice = "The matching service is unavailable. Check your connection or try again later.";
        }
    }

    private void clearAttempt() {
        generation++;
        polling = false;
        actionPending = false;
        attempt = "";
        state = ViewState.IDLE;
        preferences.edit().remove("attempt").apply();
    }

    private void cancel(String previous) {
        try {
            client.post("leave", field("attempt", previous));
        } catch (Exception ignored) {
            // If cancellation cannot reach the service, the search lease expires automatically.
        }
    }

    private static JSONObject field(String name, String value) {
        JSONObject result = new JSONObject();
        put(result, name, value);
        return result;
    }

    private static void put(JSONObject data, String name, Object value) {
        try {
            data.put(name, value);
        } catch (JSONException e) {
            throw new IllegalArgumentException("Invalid request field", e);
        }
    }
}
