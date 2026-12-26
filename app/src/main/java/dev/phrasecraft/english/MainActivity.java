package dev.phrasecraft.english;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.SystemClock;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

import dev.phrasecraft.english.Curriculum.Lesson;
import dev.phrasecraft.english.Curriculum.Question;
import dev.phrasecraft.english.Curriculum.Track;

import static dev.phrasecraft.english.Ui.*;

public final class MainActivity extends Activity {
    private enum Screen { PLAN, TODAY, COURSE, LESSON, REVIEW, TOGETHER, MATCH, CHECKPOINT, RESULT, SETTINGS }

    private static final int MICROPHONE = 41;
    private static final int LESSONS_PER_SECTION = 15;
    private static final int CHECKPOINT_ITEMS = 6;
    private static final int ROUND_SECONDS = 120;

    private ProgressStore progress;
    private PracticeAudio audio;
    private Curriculum curriculum;
    private Ui ui;
    private LinearLayout content;
    private ScrollView scroll;
    private Screen screen;
    private Screen returnFromLesson = Screen.TODAY;
    private Screen returnFromPlan = Screen.TODAY;
    private Track planTrack;
    private int duration;
    private int page;
    private int lessonDay = 1;
    private int lessonStep;
    private int answerChoice = -1;
    private boolean checked;
    private boolean transcript;
    private String lessonDraft = "";
    private EditText draftEditor;
    private TextView audioStatus;
    private Button recordButton;
    private Button playbackButton;
    private Button deleteRecordingButton;
    private boolean microphoneRequested;
    private boolean reviewRevealed;
    private int reviewCount;
    private int checkpointStage;
    private int checkpointIndex;
    private int[] checkpointAnswers = new int[CHECKPOINT_ITEMS];
    private int roundIndex;
    private long roundEnd;
    private CountDownTimer timer;
    private TextView timerText;
    private Button timerAction;
    private MatchPractice partnerPractice;
    private boolean started;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new Ui(this);
        progress = new ProgressStore(this);
        audio = new PracticeAudio(this);
        partnerPractice = new MatchPractice(this, ui, BuildConfig.MATCH_ORIGIN, this::openPartnerCall);
        try {
            curriculum = new Curriculum(getAssets());
        } catch (IOException e) {
            setContentView(ui.text("LinguaForge couldn’t open its lessons. Reinstall the APK from the release you downloaded.",
                    18, INK, false));
            return;
        }
        screen = progress.hasPlan() ? Screen.TODAY : Screen.PLAN;
        planTrack = progress.track();
        duration = progress.duration();
        if (state != null) restore(state);
        else Arrays.fill(checkpointAnswers, -1);
        render(0);
    }

    private void restore(Bundle state) {
        screen = Screen.valueOf(state.getString("screen", screen.name()));
        returnFromLesson = Screen.valueOf(state.getString("lessonBack", Screen.TODAY.name()));
        returnFromPlan = Screen.valueOf(state.getString("planBack", Screen.TODAY.name()));
        planTrack = Track.parse(state.getString("planTrack"));
        duration = state.getInt("duration", 15);
        page = state.getInt("page");
        lessonDay = state.getInt("lessonDay", 1);
        lessonStep = state.getInt("lessonStep");
        answerChoice = state.getInt("answerChoice", -1);
        checked = state.getBoolean("checked");
        transcript = state.getBoolean("transcript");
        lessonDraft = state.getString("lessonDraft", "");
        reviewRevealed = state.getBoolean("reviewRevealed");
        reviewCount = state.getInt("reviewCount");
        checkpointStage = state.getInt("checkpointStage");
        checkpointIndex = state.getInt("checkpointIndex");
        int[] restoredAnswers = state.getIntArray("checkpointAnswers");
        if (restoredAnswers != null) checkpointAnswers = restoredAnswers;
        roundIndex = state.getInt("roundIndex");
        roundEnd = state.getLong("roundEnd");
        microphoneRequested = state.getBoolean("microphoneRequested");
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (screen == null) return;
        rememberDraft();
        state.putString("screen", screen.name());
        state.putString("lessonBack", returnFromLesson.name());
        state.putString("planBack", returnFromPlan.name());
        state.putString("planTrack", planTrack.key);
        state.putInt("duration", duration);
        state.putInt("page", page);
        state.putInt("lessonDay", lessonDay);
        state.putInt("lessonStep", lessonStep);
        state.putInt("answerChoice", answerChoice);
        state.putBoolean("checked", checked);
        state.putBoolean("transcript", transcript);
        state.putString("lessonDraft", lessonDraft);
        state.putBoolean("reviewRevealed", reviewRevealed);
        state.putInt("reviewCount", reviewCount);
        state.putInt("checkpointStage", checkpointStage);
        state.putInt("checkpointIndex", checkpointIndex);
        state.putIntArray("checkpointAnswers", checkpointAnswers);
        state.putInt("roundIndex", roundIndex);
        state.putLong("roundEnd", roundEnd);
        state.putBoolean("microphoneRequested", microphoneRequested);
    }

    @SuppressWarnings("deprecation")
    private void render(int position) {
        rememberDraft();
        draftEditor = null;
        audioStatus = null;
        stopTimerView();

        LinearLayout root = ui.column();
        root.setBackgroundColor(PAPER);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
        } else {
            View decor = getWindow().getDecorView();
            decor.setSystemUiVisibility(decor.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        renderHeader(root);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        LinearLayout holder = ui.column();
        holder.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        content = ui.column();
        ui.padding(content, 20, 16);
        int width = getResources().getDisplayMetrics().widthPixels;
        holder.addView(content, new LinearLayout.LayoutParams(Math.min(width, ui.dp(640)), WRAP));
        scroll.addView(holder);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        switch (screen) {
            case PLAN -> plan();
            case TODAY -> today();
            case COURSE -> course();
            case LESSON -> lesson();
            case REVIEW -> review();
            case TOGETHER -> together();
            case MATCH -> {
                partnerPractice.attach(content);
                if (started) partnerPractice.resume();
            }
            case CHECKPOINT -> checkpoint();
            case RESULT -> result();
            case SETTINGS -> settings();
        }
        LinearLayout navigation = isTab(screen) ? renderNavigation(root) : null;
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                // Cold starts can render before the window has an insets controller.
                WindowInsetsController controller = view.getWindowInsetsController();
                if (controller != null) {
                    int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    controller.setSystemBarsAppearance(lightBars, lightBars);
                }
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
                if (navigation != null) {
                    navigation.setVisibility(insets.isVisible(WindowInsets.Type.ime()) ? View.GONE : View.VISIBLE);
                }
                return WindowInsets.CONSUMED;
            });
            root.requestApplyInsets();
        }
        if (position > 0) scroll.post(() -> scroll.scrollTo(0, position));
    }

    private void renderHeader(LinearLayout root) {
        LinearLayout bar = ui.row();
        ui.padding(bar, 16, 4);
        if (isTab(screen) || screen == Screen.PLAN && !progress.hasPlan()) {
            bar.addView(ui.mark(), new LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)));
            TextView wordmark = ui.heading(getString(R.string.app_name), 22, INK);
            wordmark.setPadding(ui.dp(10), 0, 0, 0);
            bar.addView(wordmark, new LinearLayout.LayoutParams(0, WRAP, 1f));
            if (progress.hasPlan()) {
                bar.addView(ui.button("Settings", PAPER, BRAND, () -> open(Screen.SETTINGS)));
            }
        } else {
            bar.addView(ui.button("‹  Back", PAPER, BRAND, this::handleBack));
            TextView label = ui.text(switch (screen) {
                case PLAN -> "Course setup";
                case LESSON -> "Day " + lessonDay + " · " + progress.track().label;
                case CHECKPOINT, RESULT -> progress.track().label;
                case SETTINGS -> "App settings";
                default -> "";
            }, 14, MUTED, true);
            label.setGravity(Gravity.END);
            bar.addView(label, new LinearLayout.LayoutParams(0, WRAP, 1f));
        }
        ui.add(root, bar, 0);
    }

    private LinearLayout renderNavigation(LinearLayout root) {
        LinearLayout bar = ui.row();
        bar.setBackgroundColor(WHITE);
        ui.padding(bar, 8, 5);
        Screen[] routes = {Screen.TODAY, Screen.COURSE, Screen.REVIEW, Screen.TOGETHER};
        String[] labels = {"Today", "Course", "Review", "Together"};
        for (int i = 0; i < routes.length; i++) {
            Screen route = routes[i];
            boolean current = screen == route;
            Button button = ui.button(labels[i], current ? LILAC : PAPER, current ? BRAND : INK, () -> {
                if (route != screen) open(route);
            });
            button.setSelected(current);
            ui.weight(bar, button, i == 0 ? 0 : 5);
        }
        ui.add(root, bar, 0);
        return bar;
    }

    private static boolean isTab(Screen screen) {
        return screen == Screen.TODAY || screen == Screen.COURSE || screen == Screen.REVIEW || screen == Screen.TOGETHER;
    }

    private void open(Screen next) {
        if (screen == Screen.MATCH && next != Screen.MATCH) partnerPractice.leaveScreen();
        rememberDraft();
        audio.finish(false);
        audio.silence();
        hideKeyboard();
        screen = next;
        if (next == Screen.REVIEW) {
            reviewCount = 0;
            reviewRevealed = false;
        }
        render(0);
    }

    private void hideKeyboard() {
        View focused = getCurrentFocus();
        if (focused != null) {
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(focused.getWindowToken(), 0);
            focused.clearFocus();
        }
    }

    private void plan() {
        title(progress.hasPlan() ? "Choose your course" : "Make English yours",
                "Choose a focus and a pace. You can switch tracks or extend a course any time.");
        ui.add(content, ui.heading("What do you want to practice?", 19, INK), 22);
        for (Track track : Track.values()) {
            boolean selected = track == planTrack;
            LinearLayout card = ui.card(selected ? LILAC : WHITE);
            Button select = ui.button(track.label, selected ? BRAND : PAPER, selected ? WHITE : INK, () -> {
                planTrack = track;
                render(scroll.getScrollY());
            });
            select.setSelected(selected);
            ui.add(card, select, 0);
            ui.add(card, ui.text(track.description, 15, MUTED, false), 7);
            ui.add(content, card, 9);
        }
        ui.add(content, ui.heading("How many days?", 19, INK), 23);
        LinearLayout choices = ui.row();
        for (int length : Curriculum.DURATIONS) {
            boolean selected = duration == length;
            Button button = ui.button(length + " days", selected ? BRAND : WHITE, selected ? WHITE : INK, () -> {
                duration = length;
                render(scroll.getScrollY());
            });
            button.setSelected(selected);
            ui.weight(choices, button, length == 15 ? 0 : 7);
        }
        ui.add(content, choices, 9);
        ui.add(content, ui.text(planDescription(planTrack, duration), 15, MUTED, false), 8);
        ui.add(content, ui.button(progress.hasPlan() ? "Save course" : "Start my course", BRAND, WHITE, () -> {
            progress.setPlan(planTrack, duration);
            page = 0;
            open(Screen.TODAY);
        }), 21);
    }

    private String planDescription(Track track, int days) {
        if (track == Track.SPOKEN) {
            return switch (days) {
                case 15 -> "Everyday essentials. Introduce yourself, ask for help and confirm important details.";
                case 30 -> "Everyday conversations. Add plans, calls, stories, opinions and follow-up questions.";
                default -> "Extended practice. Add workplace conversations, pronunciation, discussions and presentations.";
            };
        }
        return switch (days) {
            case 15 -> "Core grammar. Build everyday statements, questions, negatives and time phrases.";
            case 30 -> "Connected English. Add tense contrasts, comparisons, modals and clauses.";
            default -> "Extended grammar. Add reporting, aspect, complex clauses, register and editing.";
        };
    }

    private void changePlan(Screen from) {
        planTrack = progress.track();
        duration = progress.duration();
        returnFromPlan = from;
        open(Screen.PLAN);
    }

    private void today() {
        Track track = progress.track();
        int length = progress.duration();
        int done = progress.completedCount(curriculum, track, length);
        int next = 1;
        while (next <= length && progress.completed(curriculum.lesson(track, next))) next++;

        LinearLayout hero = ui.column();
        hero.setBackground(ui.heroBackground());
        ui.padding(hero, 21, 20);
        ui.add(hero, ui.text(track.label + "  ·  " + length + " days", 15, LILAC_TEXT, true), 0);
        ui.add(hero, ui.display(next > length ? "Course complete" : "Ready to practice?", 35, WHITE), 8);
        ui.add(hero, ui.text(done + " of " + length + " lessons complete", 16, LILAC_TEXT, false), 12);
        ui.progress(hero, done, length, true, done + " of " + length + " lessons complete");
        if (next <= length) {
            Lesson lesson = curriculum.lesson(track, next);
            ui.add(hero, ui.text("Day " + next + "  ·  " + lesson.title(), 16, WHITE, true), 17);
            ui.add(hero, ui.button(done == 0 ? "Start lesson" : "Continue course", GREEN, GREEN_INK,
                    () -> openLesson(lesson.day(), Screen.TODAY)), 10);
        } else {
            ui.add(hero, ui.button("View course", GREEN, GREEN_INK, () -> open(Screen.COURSE)), 15);
        }
        ui.add(content, hero, 0);

        int due = progress.dueLessons(curriculum).size();
        LinearLayout recall = ui.card(WHITE);
        ui.add(recall, ui.heading("Review", 20, INK), 0);
        ui.add(recall, ui.text(due == 0 ? "No cards due. Finish a lesson to schedule practice."
                : due == 1 ? "1 card is ready to recall." : due + " cards are ready to recall.", 16, MUTED, false), 5);
        ui.add(recall, ui.button("Open review", LILAC, BRAND, () -> open(Screen.REVIEW)), 9);
        ui.add(content, recall, 14);

        LinearLayout checks = ui.card(WHITE);
        ui.add(checks, ui.heading("Check your learning", 20, INK), 0);
        ui.add(checks, ui.text("Six questions in each check. Try the baseline early and return to the course checkpoint after practice.", 15, MUTED, false), 5);
        checkpointButton(checks, 0);
        checkpointButton(checks, length);
        ui.add(content, checks, 14);
        ui.add(content, ui.button("Change course", PAPER, BRAND, () -> changePlan(Screen.TODAY)), 12);
    }

    private void course() {
        Track track = progress.track();
        int length = progress.duration();
        int sections = length / LESSONS_PER_SECTION;
        page = Math.max(0, Math.min(page, sections - 1));
        title(track.label, planDescription(track, length));

        LinearLayout summary = ui.card(LILAC);
        int completed = progress.completedCount(curriculum, track, length);
        ui.add(summary, ui.heading(length + "-day course", 19, BRAND), 0);
        ui.add(summary, ui.text(completed + " of " + length + " lessons complete", 16, INK, false), 5);
        ui.progress(summary, completed, length, false, completed + " lessons complete out of " + length);
        ui.add(summary, ui.button("Change course", WHITE, BRAND, () -> changePlan(Screen.COURSE)), 12);
        ui.add(content, summary, 14);

        int first = page * LESSONS_PER_SECTION + 1;
        int last = Math.min(length, first + LESSONS_PER_SECTION - 1);
        LinearLayout pagination = ui.row();
        if (page > 0) {
            ui.weight(pagination, ui.button("‹ Previous", WHITE, BRAND, () -> {
                page--;
                render(0);
            }), 0);
        }
        TextView range = ui.text("Days " + first + "–" + last, 16, INK, true);
        range.setGravity(Gravity.CENTER);
        ui.weight(pagination, range, 4);
        if (page + 1 < sections) {
            ui.weight(pagination, ui.button("Next ›", WHITE, BRAND, () -> {
                page++;
                render(0);
            }), 4);
        }
        ui.add(content, pagination, 18);
        for (int day = first; day <= last; day++) {
            Lesson lesson = curriculum.lesson(track, day);
            boolean completedDay = progress.completed(lesson);
            String label = "Day " + day + " · " + lesson.title() + (completedDay ? "\nCompleted" : "");
            Button button = ui.button(label, completedDay ? GREEN : WHITE, completedDay ? GREEN_INK : INK,
                    () -> openLesson(lesson.day(), Screen.COURSE));
            button.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            ui.padding(button, 15, 12);
            ui.add(content, button, 7);
        }

        LinearLayout checks = ui.card(WHITE);
        ui.add(checks, ui.heading("Course checkpoints", 20, INK), 0);
        checkpointButton(checks, 0);
        for (int milestone : Curriculum.DURATIONS) {
            if (milestone <= length) checkpointButton(checks, milestone);
        }
        ui.add(content, checks, 19);
    }

    private void checkpointButton(LinearLayout parent, int stage) {
        int existingScore = progress.checkpoint(progress.track(), stage);
        String label = checkpointName(stage);
        if (existingScore >= 0) label += " · " + existingScore + "/" + CHECKPOINT_ITEMS;
        ui.add(parent, ui.button(label, WHITE, BRAND, () -> {
            checkpointStage = stage;
            if (existingScore >= 0) open(Screen.RESULT);
            else startCheckpoint();
        }), 8);
    }

    private String checkpointName(int stage) {
        return stage == 0 ? "Baseline check" : "Day " + stage + " checkpoint";
    }

    private void startCheckpoint() {
        checkpointIndex = 0;
        Arrays.fill(checkpointAnswers, -1);
        open(Screen.CHECKPOINT);
    }

    private void checkpoint() {
        title(checkpointName(checkpointStage), "Question " + (checkpointIndex + 1) + " of " + CHECKPOINT_ITEMS);
        ui.progress(content, checkpointIndex + 1, CHECKPOINT_ITEMS, false,
                "Question " + (checkpointIndex + 1) + " of " + CHECKPOINT_ITEMS);
        Question question = curriculum.checkpoint(progress.track(), checkpointStage).get(checkpointIndex);
        LinearLayout card = ui.card(WHITE);
        ui.add(card, ui.heading(question.prompt(), 21, INK), 0);
        Button next = ui.button(checkpointIndex == CHECKPOINT_ITEMS - 1 ? "See results" : "Next question",
                BRAND, WHITE, this::advanceCheckpoint);
        next.setEnabled(checkpointAnswers[checkpointIndex] >= 0);
        next.setAlpha(next.isEnabled() ? 1f : 0.55f);
        RadioGroup group = choices(question.choices(checkpointSeed(checkpointIndex)), checkpointAnswers[checkpointIndex],
                true, selected -> {
                    checkpointAnswers[checkpointIndex] = selected;
                    next.setEnabled(true);
                    next.setAlpha(1f);
                });
        ui.add(card, group, 10);
        ui.add(content, card, 15);
        ui.add(content, next, 14);
        if (checkpointIndex > 0) ui.add(content, ui.button("Previous question", PAPER, BRAND, () -> {
            checkpointIndex--;
            render(0);
        }), 7);
    }

    private void advanceCheckpoint() {
        if (checkpointAnswers[checkpointIndex] < 0) return;
        if (checkpointIndex + 1 < CHECKPOINT_ITEMS) {
            checkpointIndex++;
            render(0);
            return;
        }
        List<Question> items = curriculum.checkpoint(progress.track(), checkpointStage);
        int encoded = 0;
        int place = 1;
        int score = 0;
        for (int i = 0; i < CHECKPOINT_ITEMS; i++) {
            Question question = items.get(i);
            int choice = checkpointAnswers[i];
            encoded += choice * place;
            place *= 3;
            if (question.answer().equals(question.choices(checkpointSeed(i)).get(choice))) score++;
        }
        progress.saveCheckpoint(progress.track(), checkpointStage, score, encoded);
        open(Screen.RESULT);
    }

    private int checkpointSeed(int index) {
        return 97 * (1 + progress.track().ordinal()) + 181 * checkpointStage + 29 * index;
    }

    private void result() {
        int score = progress.checkpoint(progress.track(), checkpointStage);
        title(checkpointName(checkpointStage), "Your latest result");
        LinearLayout summary = ui.card(LILAC);
        ui.add(summary, ui.display(Math.max(0, score) + " / " + CHECKPOINT_ITEMS, 36, BRAND), 0);
        ui.add(summary, ui.text("These items check recognition in short examples. Try the course tasks to practice producing your own English.",
                15, INK, false), 7);
        ui.add(content, summary, 14);
        ui.add(content, ui.button("Back to course", BRAND, WHITE, () -> open(Screen.COURSE)), 13);
        ui.add(content, ui.button("Retake check", WHITE, BRAND, this::startCheckpoint), 7);
        int answers = progress.checkpointAnswers(progress.track(), checkpointStage);
        if (answers < 0) return;
        List<Question> items = curriculum.checkpoint(progress.track(), checkpointStage);
        ui.add(content, ui.heading("Answer review", 20, INK), 22);
        for (int i = 0; i < CHECKPOINT_ITEMS; i++) {
            Question question = items.get(i);
            String chosen = question.choices(checkpointSeed(i)).get(answers % 3);
            answers /= 3;
            boolean correct = question.answer().equals(chosen);
            LinearLayout card = ui.card(WHITE);
            ui.add(card, ui.heading(question.prompt(), 17, INK), 0);
            ui.add(card, ui.text("Your answer · " + chosen, 15, correct ? GREEN_INK : ERROR, true), 6);
            if (!correct) ui.add(card, ui.text("Best answer · " + question.answer(), 15, GREEN_INK, true), 5);
            ui.add(card, ui.text(question.feedback(), 15, MUTED, false), 5);
            ui.add(content, card, 8);
        }
    }

    private void openLesson(int day, Screen from) {
        lessonDay = day;
        lessonStep = 0;
        answerChoice = -1;
        checked = false;
        transcript = false;
        lessonDraft = "";
        draftEditor = null;
        returnFromLesson = from;
        open(Screen.LESSON);
    }

    private void lesson() {
        Lesson lesson = curriculum.lesson(progress.track(), lessonDay);
        String phase = switch (lessonStep) {
            case 0 -> "Learn";
            case 1 -> "Check";
            case 2 -> "Apply";
            default -> "Complete";
        };
        title(lesson.title(), phase + "  ·  " + Math.min(lessonStep + 1, 3) + " of 3");
        ui.progress(content, Math.min(lessonStep + 1, 3), 3, false, phase);
        switch (lessonStep) {
            case 0 -> learn(lesson);
            case 1 -> checkLesson(lesson);
            case 2 -> applyLesson(lesson);
            default -> completedLesson(lesson);
        }
    }

    private void learn(Lesson lesson) {
        LinearLayout goal = ui.card(LILAC);
        ui.add(goal, ui.heading(lesson.goal(), 19, BRAND), 0);
        ui.add(goal, ui.text(lesson.explanation(), 16, INK, false), 8);
        ui.add(content, goal, 16);

        LinearLayout model = ui.card(WHITE);
        boolean spoken = lesson.track() == Track.SPOKEN;
        ui.add(model, ui.heading(spoken ? "Listen for the speaker’s goal" : "Worked example", 19, INK), 0);
        TextView script = ui.text(lesson.model(), 19, INK, false);
        script.setVisibility(!spoken || transcript ? View.VISIBLE : View.GONE);
        ui.add(model, script, 8);
        TextView status = ui.status();
        ui.add(model, ui.button("Play model", LILAC, BRAND,
                () -> audio.speak(lesson.model(), progress.speed(), message -> ui.updateStatus(status, message, MUTED))), 10);
        if (spoken && !transcript) {
            Button reveal = ui.button("Show transcript", WHITE, BRAND, () -> {});
            reveal.setOnClickListener(view -> {
                transcript = true;
                script.setVisibility(View.VISIBLE);
                reveal.setVisibility(View.GONE);
                script.announceForAccessibility(lesson.model());
            });
            ui.add(model, reveal, 6);
        }
        ui.add(model, status, 3);
        ui.add(content, model, 12);
        ui.add(content, ui.button("Check understanding", BRAND, WHITE, () -> lessonStep(1)), 16);
    }

    private void checkLesson(Lesson lesson) {
        Question question = lesson.question();
        List<String> options = question.choices(lesson.day() * 57 + lesson.track().ordinal() * 37);
        LinearLayout card = ui.card(WHITE);
        ui.add(card, ui.heading(question.prompt(), 20, INK), 0);
        TextView status = ui.status();
        Button check = ui.button("Check answer", BRAND, WHITE, () -> {
            if (answerChoice < 0) {
                ui.updateStatus(status, "Choose an answer first.", ERROR);
                return;
            }
            checked = true;
            render(scroll.getScrollY());
        });
        ui.add(card, choices(options, answerChoice, !checked, selected -> {
            answerChoice = selected;
            ui.updateStatus(status, "", MUTED);
        }), 9);
        ui.add(card, status, 2);
        if (checked) {
            boolean correct = question.answer().equals(options.get(answerChoice));
            ui.add(card, ui.text(correct ? "Correct" : "Best answer · " + question.answer(),
                    17, correct ? GREEN_INK : ERROR, true), 10);
            ui.add(card, ui.text(question.feedback(), 16, INK, false), 6);
        }
        ui.add(content, card, 15);
        if (checked) {
            ui.add(content, ui.button("Try the real-world task", BRAND, WHITE, () -> lessonStep(2)), 13);
            if (!question.answer().equals(options.get(answerChoice))) {
                ui.add(content, ui.button("Try question again", WHITE, BRAND, () -> {
                    checked = false;
                    answerChoice = -1;
                    render(0);
                }), 7);
            }
        } else {
            ui.add(content, check, 13);
        }
        ui.add(content, ui.button("Back to model", PAPER, BRAND, () -> lessonStep(0)), 7);
    }

    private void applyLesson(Lesson lesson) {
        LinearLayout task = ui.card(WHITE);
        ui.add(task, ui.heading("Try it in your own words", 20, INK), 0);
        ui.add(task, ui.text(lesson.task(), 17, INK, false), 9);
        boolean spoken = lesson.track() == Track.SPOKEN;
        if (spoken) {
            ui.add(task, ui.text("Speak aloud or make a private recording. Replay once and check whether you met the task goal.",
                    15, MUTED, false), 8);
            addRecorder(task, lesson);
        } else {
            ui.add(task, ui.text("Write here or on paper. Check your sentence against the example and the goal.",
                    15, MUTED, false), 8);
            draftEditor = ui.input("Optional draft", false);
            draftEditor.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4000)});
            draftEditor.setText(lessonDraft);
            ui.add(task, draftEditor, 9);
            ui.add(task, ui.text("Drafts are temporary. Keep a copy elsewhere if you want to save your writing.",
                    14, MUTED, false), 6);
        }
        ui.add(content, task, 16);

        LinearLayout compare = ui.card(LILAC);
        ui.add(compare, ui.heading("Self-check", 19, BRAND), 0);
        ui.add(compare, ui.text(lesson.goal(), 16, INK, true), 6);
        ui.add(compare, ui.text(lesson.model(), 16, INK, false), 6);
        ui.add(compare, ui.text(spoken ? "Replay or repeat your own version and improve one detail."
                : "Revise one detail and read the result aloud. Does it still say what you intend?", 15, MUTED, false), 6);
        ui.add(content, compare, 12);
        ui.add(content, ui.button("I tried it · Complete lesson", BRAND, WHITE, () -> {
            progress.complete(lesson);
            lessonStep(3);
        }), 15);
        ui.add(content, ui.button("Back to question", PAPER, BRAND, () -> lessonStep(1)), 7);
    }

    private void completedLesson(Lesson lesson) {
        LinearLayout done = ui.card(GREEN);
        ui.add(done, ui.heading("Lesson complete", 22, GREEN_INK), 0);
        ui.add(done, ui.text("This lesson is in your review queue. Come back when its card is due to recall the model from memory.",
                16, GREEN_INK, false), 7);
        ui.add(content, done, 15);
        ui.add(content, ui.button("Back to course", BRAND, WHITE, () -> {
            page = (lessonDay - 1) / LESSONS_PER_SECTION;
            open(Screen.COURSE);
        }), 13);
        if (lesson.day() < progress.duration()) {
            ui.add(content, ui.button("Next lesson", WHITE, BRAND, () -> openLesson(lesson.day() + 1, Screen.COURSE)), 7);
        }
        if (lesson.day() == 15 || lesson.day() == 30 || lesson.day() == 90) {
            checkpointButton(content, lesson.day());
        }
    }

    private void lessonStep(int step) {
        audio.finish(false);
        audio.silence();
        hideKeyboard();
        lessonStep = step;
        render(0);
    }

    private void rememberDraft() {
        if (draftEditor != null) lessonDraft = draftEditor.getText().toString();
    }

    private RadioGroup choices(List<String> options, int selected, boolean enabled, IntConsumer onSelect) {
        RadioGroup group = new RadioGroup(this);
        group.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < options.size(); i++) {
            final int index = i;
            RadioButton button = new RadioButton(this);
            button.setId(View.generateViewId());
            button.setText(options.get(i));
            button.setTextSize(16);
            button.setTextColor(INK);
            button.setMinimumHeight(ui.dp(49));
            button.setPadding(ui.dp(6), ui.dp(6), ui.dp(4), ui.dp(6));
            button.setEnabled(enabled);
            group.addView(button, new RadioGroup.LayoutParams(MATCH, WRAP));
            if (i == selected) group.check(button.getId());
            button.setOnClickListener(view -> onSelect.accept(index));
        }
        return group;
    }

    private void addRecorder(LinearLayout parent, Lesson lesson) {
        audioStatus = ui.status();
        recordButton = ui.button("Record my voice", LILAC, BRAND, () -> {
            if (audio.isRecording()) {
                audio.finish(true);
            } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                audio.start(lesson.id(), message -> updateRecorder(lesson, message));
            } else {
                microphoneRequested = true;
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MICROPHONE);
            }
        });
        playbackButton = ui.button("Play my recording", WHITE, BRAND,
                () -> audio.play(lesson.id(), message -> updateRecorder(lesson, message)));
        deleteRecordingButton = ui.button("Delete recording", WHITE, ERROR, () ->
                new AlertDialog.Builder(this).setTitle("Delete this recording?")
                        .setMessage("This removes the saved audio for this lesson from your phone.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete", (dialog, which) ->
                                updateRecorder(lesson, audio.delete(lesson.id()) ? "Recording deleted." : "Couldn’t delete the recording."))
                        .show());
        ui.add(parent, recordButton, 9);
        ui.add(parent, playbackButton, 6);
        ui.add(parent, deleteRecordingButton, 6);
        ui.add(parent, audioStatus, 4);
        updateRecorder(lesson, "");
    }

    private void updateRecorder(Lesson lesson, String message) {
        if (audioStatus == null || screen != Screen.LESSON || lessonStep != 2
                || lesson.day() != lessonDay || lesson.track() != progress.track()) return;
        boolean active = audio.isRecording();
        boolean saved = audio.hasRecording(lesson.id());
        recordButton.setText(active ? "Stop and save" : saved ? "Replace recording" : "Record my voice");
        playbackButton.setVisibility(!active && saved ? View.VISIBLE : View.GONE);
        deleteRecordingButton.setVisibility(!active && saved ? View.VISIBLE : View.GONE);
        if (message != null) {
            ui.updateStatus(audioStatus, message, MUTED);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != MICROPHONE || !microphoneRequested) return;
        microphoneRequested = false;
        if (curriculum == null || screen != Screen.LESSON || lessonStep != 2) return;
        Lesson lesson = curriculum.lesson(progress.track(), lessonDay);
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            audio.start(lesson.id(), message -> updateRecorder(lesson, message));
        } else {
            updateRecorder(lesson, "Microphone access is off. You can practice aloud or enable access in Android settings.");
        }
    }

    private void review() {
        List<Lesson> due = progress.dueLessons(curriculum);
        title("Review", due.size() == 1 ? "1 card due" : due.size() + " cards due");
        if (due.isEmpty()) {
            LinearLayout empty = ui.card(GREEN);
            ui.add(empty, ui.heading(reviewCount > 0 ? "Review complete" : "You’re caught up", 21, GREEN_INK), 0);
            ui.add(empty, ui.text(reviewCount > 0
                    ? "Cards you practiced today are scheduled for a later day."
                    : "A finished lesson becomes available for review the next day.", 16, GREEN_INK, false), 7);
            ui.add(content, empty, 15);
            ui.add(content, ui.button("Go to course", BRAND, WHITE, () -> open(Screen.COURSE)), 12);
            Lesson upcoming = nextDue();
            if (upcoming != null) {
                ui.add(content, ui.text("Next scheduled review · " +
                        java.time.LocalDate.ofEpochDay(progress.due(upcoming))
                                .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)),
                        15, MUTED, false), 12);
            }
            return;
        }
        Lesson current = due.get(0);
        LinearLayout card = ui.card(WHITE);
        ui.add(card, ui.text(current.track().label + " · Day " + current.day(), 14, BRAND, true), 0);
        ui.add(card, ui.heading(current.title(), 22, INK), 7);
        ui.add(card, ui.text("Recall a phrase or rule that would help you do this task. Say or write it before you reveal the model.",
                15, MUTED, false), 7);
        ui.add(card, ui.text(current.task(), 18, INK, true), 11);
        if (reviewRevealed) {
            ui.add(card, ui.text(current.explanation(), 16, INK, false), 11);
            ui.add(card, ui.text(current.model(), 17, BRAND, true), 8);
            ui.add(card, ui.text("How much could you recall before revealing it?", 16, INK, false), 12);
            LinearLayout choices = getResources().getConfiguration().screenWidthDp < 430 ? ui.column() : ui.row();
            Button difficult = ui.button("Difficult", WHITE, ERROR, () -> rate(current, ReviewSchedule.Recall.DIFFICULT));
            Button partial = ui.button("Partly recalled", LILAC, BRAND, () -> rate(current, ReviewSchedule.Recall.PARTIAL));
            Button independent = ui.button("Recalled", GREEN, GREEN_INK, () -> rate(current, ReviewSchedule.Recall.INDEPENDENT));
            if (choices.getOrientation() == LinearLayout.VERTICAL) {
                ui.add(choices, difficult, 0);
                ui.add(choices, partial, 5);
                ui.add(choices, independent, 5);
            } else {
                ui.weight(choices, difficult, 0);
                ui.weight(choices, partial, 5);
                ui.weight(choices, independent, 5);
            }
            ui.add(card, choices, 8);
        } else {
            ui.add(card, ui.button("Reveal model", BRAND, WHITE, () -> {
                reviewRevealed = true;
                render(scroll.getScrollY());
            }), 14);
        }
        ui.add(content, card, 15);
    }

    private Lesson nextDue() {
        Lesson next = null;
        for (Track track : Track.values()) {
            for (Lesson lesson : curriculum.lessons(track)) {
                if (progress.completed(lesson) && (next == null || progress.due(lesson) < progress.due(next))) next = lesson;
            }
        }
        return next;
    }

    private void rate(Lesson lesson, ReviewSchedule.Recall recall) {
        progress.review(lesson, recall);
        reviewCount++;
        reviewRevealed = false;
        render(0);
    }

    private void together() {
        title("Practice together", "Find a conversation partner or invite people you know. Use the discussion guide in a call, a group chat or in person.");
        LinearLayout call = ui.card(WHITE);
        ui.add(call, ui.heading("Invite calls and live chat", 20, INK), 0);
        ui.add(call, ui.text("Open a Jitsi call for two people or a group. Jitsi may ask the host to sign in. Enable its lobby and invite only people you know.",
                15, MUTED, false), 6);
        String callLink = progress.link("call");
        if (callLink.isEmpty()) {
            ui.add(call, ui.button("Create call invite", BRAND, WHITE, () -> {
                progress.setLink("call", PeerPractice.createCall());
                render(scroll.getScrollY());
            }), 10);
        } else {
            ui.add(call, ui.button("Open Jitsi call", BRAND, WHITE, () -> openLink(callLink)), 10);
            ui.add(call, ui.button("Share call invite", LILAC, BRAND, () -> share(
                    "Join me for an English practice call on Jitsi.\n" + callLink + "\n\nDiscussion: " + round().title())), 6);
            ui.add(call, ui.button("Forget this call link", WHITE, BRAND, () -> {
                progress.setLink("call", "");
                render(scroll.getScrollY());
            }), 6);
        }
        ui.add(call, ui.button("Save a Jitsi invite", WHITE, BRAND, () -> linkDialog(true)), 6);
        ui.add(content, call, 15);

        LinearLayout matching = ui.card(GREEN);
        ui.add(matching, ui.heading("Partner Practice", 20, GREEN_INK), 0);
        ui.add(matching, ui.text("Find one other learner for a guided English conversation.", 15, GREEN_INK, false), 6);
        ui.add(matching, ui.button("Find a partner", BRAND, WHITE, () -> open(Screen.MATCH)), 9);
        ui.add(content, matching, 12);

        LinearLayout messages = ui.card(WHITE);
        ui.add(messages, ui.heading("Messages and group discussions", 20, INK), 0);
        ui.add(messages, ui.text("Share a prompt in your usual messaging app, or save an invite from a private Matrix room and open it in your Matrix client.",
                15, MUTED, false), 6);
        ui.add(messages, ui.button("Share a discussion prompt", LILAC, BRAND, () -> share(promptForShare())), 9);
        String matrixLink = progress.link("matrix");
        if (!matrixLink.isEmpty()) {
            ui.add(messages, ui.button("Open Matrix room", BRAND, WHITE, () -> openLink(matrixLink)), 6);
            ui.add(messages, ui.button("Forget Matrix room", WHITE, BRAND, () -> {
                progress.setLink("matrix", "");
                render(scroll.getScrollY());
            }), 6);
        }
        ui.add(messages, ui.button(matrixLink.isEmpty() ? "Save a Matrix room invite" : "Replace Matrix invite",
                WHITE, BRAND, () -> linkDialog(false)), 6);
        ui.add(content, messages, 12);

        LinearLayout guide = ui.card(GREEN);
        ui.add(guide, ui.heading("Discussion guide", 20, GREEN_INK), 0);
        PeerPractice.Round round = round();
        ui.add(guide, ui.heading(round.title(), 19, INK), 9);
        ui.add(guide, ui.text(round.situation(), 16, INK, false), 5);
        ui.add(guide, ui.text("Speaker A · " + round.first(), 16, INK, false), 8);
        ui.add(guide, ui.text("Speaker B · " + round.second(), 16, INK, false), 6);
        ui.add(guide, ui.text("Together · " + round.group(), 16, INK, false), 6);
        ui.add(guide, ui.text("Feedback · " + round.feedback(), 15, GREEN_INK, false), 8);
        timerText = ui.heading("", 25, GREEN_INK);
        ui.add(guide, timerText, 11);
        timerAction = ui.button("", WHITE, GREEN_INK, this::toggleTimer);
        ui.add(guide, timerAction, 5);
        ui.add(guide, ui.button("Next discussion", GREEN, GREEN_INK, () -> {
            roundIndex = (roundIndex + 1) % PeerPractice.ROUNDS.length;
            roundEnd = 0;
            render(scroll.getScrollY());
        }), 4);
        ui.add(content, guide, 12);
        refreshTimer();
    }

    private PeerPractice.Round round() {
        return PeerPractice.ROUNDS[roundIndex];
    }

    private String promptForShare() {
        PeerPractice.Round round = round();
        return "English practice · " + round.title() + "\n" + round.situation() + "\n\nSpeaker A: " + round.first()
                + "\nSpeaker B: " + round.second() + "\nTogether: " + round.group() + "\nFeedback: " + round.feedback();
    }

    private void linkDialog(boolean conversation) {
        String key = conversation ? "call" : "matrix";
        LinearLayout fieldArea = ui.column();
        ui.padding(fieldArea, 19, 6);
        EditText field = ui.input(conversation ? "https://meet.jit.si/RoomName" : "https://matrix.to/#/#room:example.org", true);
        field.setText(progress.link(key));
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2048)});
        ui.add(fieldArea, field, 0);
        TextView status = ui.status();
        ui.add(fieldArea, status, 7);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(conversation ? "Save Jitsi call invite" : "Save Matrix room invite")
                .setMessage(conversation ? "Paste a meet.jit.si room link from someone you know."
                        : "Paste a matrix.to invite for a private room. Your Matrix app handles account and room access.")
                .setView(fieldArea).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String link = PeerPractice.normalize(field.getText().toString(), conversation);
            if (link.isEmpty()) {
                ui.updateStatus(status, conversation ? "Enter an HTTPS meet.jit.si room link."
                        : "Enter an HTTPS matrix.to room invite.", ERROR);
                return;
            }
            progress.setLink(key, link);
            dialog.dismiss();
            render(scroll.getScrollY());
        }));
        dialog.show();
    }

    private void openLink(String value) {
        boolean call = !PeerPractice.normalize(value, true).isEmpty();
        boolean matrix = !PeerPractice.normalize(value, false).isEmpty();
        if (!call && !matrix) return;
        String service = call ? "Jitsi" : "Matrix";
        new AlertDialog.Builder(this).setTitle("Open " + service + "?")
                .setMessage("This opens " + service + " outside LinguaForge. The provider handles the room and its privacy settings.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open", (dialog, which) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(value)));
                    } catch (ActivityNotFoundException | SecurityException e) {
                        notice("Can’t open room", "This phone has no available app for the invite. Share the link to another device or install a compatible app.");
                    }
                }).show();
    }

    private boolean openPartnerCall(String url) {
        // Resolve the default browser with a credential-free HTTPS URL.
        Intent probe = new Intent(Intent.ACTION_VIEW, Uri.parse("https://browser-selection.invalid/"));
        probe.addCategory(Intent.CATEGORY_BROWSABLE);
        ResolveInfo browser = getPackageManager().resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY | PackageManager.GET_RESOLVED_FILTER);
        if (browser == null || browser.activityInfo == null || browser.filter == null || browser.filter.countDataAuthorities() != 0
                || "android".equals(browser.activityInfo.packageName)) return false;
        try {
            Intent call = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(browser.activityInfo.packageName);
            call.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(call);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    private void share(String text) {
        Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(share, "Share practice"));
        } catch (ActivityNotFoundException e) {
            notice("Sharing unavailable", "There is no compatible sharing app on this device.");
        }
    }

    private void toggleTimer() {
        if (roundEnd > SystemClock.elapsedRealtime()) {
            roundEnd = 0;
        } else {
            roundEnd = SystemClock.elapsedRealtime() + ROUND_SECONDS * 1000L;
        }
        refreshTimer();
    }

    private void refreshTimer() {
        stopTimerView();
        long millis = roundEnd - SystemClock.elapsedRealtime();
        if (millis <= 0) {
            timerText.setText(roundEnd == 0 ? "2:00" : "Time’s up");
            timerAction.setText(R.string.start_timer);
            return;
        }
        timerAction.setText(R.string.reset_timer);
        setTimerText(millis);
        timer = new CountDownTimer(millis, 250L) {
            @Override
            public void onTick(long remaining) {
                setTimerText(remaining);
            }

            @Override
            public void onFinish() {
                refreshTimer();
                timerText.announceForAccessibility("Discussion time is up.");
            }
        }.start();
    }

    private void setTimerText(long millis) {
        int seconds = (int) ((millis + 999) / 1000);
        String text = String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
        if (!text.contentEquals(timerText.getText())) timerText.setText(text);
    }

    private void stopTimerView() {
        if (timer != null) {
            timer.cancel();
            timer = null;
        }
    }

    private void settings() {
        title("Settings", "Manage your course, audio and data on this phone.");
        LinearLayout playback = ui.card(WHITE);
        ui.add(playback, ui.heading("Model playback", 20, INK), 0);
        ui.add(playback, ui.text("Audio uses an installed offline English voice. You can read every model without audio.",
                15, MUTED, false), 6);
        boolean slower = progress.speed() < 1f;
        ui.add(playback, ui.button(slower ? "Speed · Slower" : "Speed · Normal", LILAC, BRAND, () -> {
            progress.setSlower(!slower);
            render(scroll.getScrollY());
        }), 9);
        ui.add(content, playback, 15);

        LinearLayout privacy = ui.card(WHITE);
        ui.add(privacy, ui.heading("On this phone", 20, INK), 0);
        ui.add(privacy, ui.text("LinguaForge has no account. Progress, saved invites and recordings stay in its local storage. Calls, messages and external sharing are handled by the app you open.",
                15, MUTED, false), 6);
        ui.add(privacy, ui.button("Delete all recordings", WHITE, ERROR, () -> new AlertDialog.Builder(this)
                .setTitle("Delete all recordings?").setMessage("All your saved practice audio will be removed from this phone.")
                .setNegativeButton("Cancel", null).setPositiveButton("Delete", (dialog, which) ->
                        notice("Recordings", audio.deleteAll() ? "Saved recordings were deleted." : "Some recordings couldn’t be deleted."))
                .show()), 10);
        ui.add(privacy, ui.button("Reset learning data", WHITE, ERROR, () -> new AlertDialog.Builder(this)
                .setTitle("Reset all LinguaForge data?")
                .setMessage("This removes course progress, saved invites, recordings and local Partner Practice data from this phone.")
                .setNegativeButton("Cancel", null).setPositiveButton("Reset", (dialog, which) -> {
                    if (!audio.deleteAll()) {
                        notice("Couldn’t reset", "Some recordings could not be deleted. Your learning progress is still available.");
                        return;
                    }
                    partnerPractice.reset();
                    progress.clear();
                    planTrack = Track.SPOKEN;
                    duration = 15;
                    page = 0;
                    roundEnd = 0;
                    open(Screen.PLAN);
                }).show()), 6);
        ui.add(content, privacy, 12);
        ui.add(content, ui.button("Change course", PAPER, BRAND, () -> changePlan(Screen.SETTINGS)), 11);
    }

    private void notice(String title, String message) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("OK", null).show();
    }

    private void title(String heading, String description) {
        ui.add(content, ui.display(heading, 35, INK), 0);
        ui.add(content, ui.text(description, 16, MUTED, false), 6);
    }

    @Override
    public void onBackPressed() {
        if (curriculum == null) super.onBackPressed();
        else handleBack();
    }

    private void handleBack() {
        switch (screen) {
            case LESSON -> {
                if (lessonStep > 0 && lessonStep < 3) lessonStep(lessonStep - 1);
                else open(returnFromLesson);
            }
            case CHECKPOINT -> new AlertDialog.Builder(this).setTitle("Leave this checkpoint?")
                    .setMessage("Answers in this attempt are saved only after you submit the last question.")
                    .setNegativeButton("Keep going", null)
                    .setPositiveButton("Leave", (dialog, which) -> open(Screen.COURSE)).show();
            case PLAN -> {
                if (progress.hasPlan()) open(returnFromPlan);
                else super.onBackPressed();
            }
            case TODAY -> super.onBackPressed();
            case RESULT -> open(Screen.COURSE);
            case MATCH -> open(Screen.TOGETHER);
            default -> open(Screen.TODAY);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        if (screen == Screen.MATCH) partnerPractice.resume();
        if (screen == Screen.TOGETHER && timerText != null) refreshTimer();
        if (screen == Screen.TODAY || screen == Screen.REVIEW) {
            render(scroll == null ? 0 : scroll.getScrollY());
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        started = false;
        partnerPractice.pause();
        audio.finish(true);
        audio.silence();
        stopTimerView();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (curriculum == null || screen == null) return;
        if (screen == Screen.LESSON && lessonStep == 2 && audioStatus != null) {
            // Permission callbacks can run just before onResume. Keep the message visible.
            updateRecorder(curriculum.lesson(progress.track(), lessonDay), null);
        }
    }

    @Override
    protected void onDestroy() {
        stopTimerView();
        audio.close();
        partnerPractice.close();
        super.onDestroy();
    }
}
