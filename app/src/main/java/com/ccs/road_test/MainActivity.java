package com.ccs.road_test;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import com.ccs.road_test.data.Answer;
import com.ccs.road_test.data.PdrRepository;
import com.ccs.road_test.data.Question;
import com.ccs.road_test.data.Topic;
import com.ccs.road_test.data.TrainingCategory;
import com.ccs.road_test.data.TopicProgress;
import com.ccs.road_test.data.GuidanceRepository;
import com.ccs.road_test.data.QuestionGuidance;
import com.ccs.road_test.practice.PracticeSession;
import com.ccs.road_test.practice.ExamResult;
import com.ccs.road_test.practice.SessionStore;
import com.ccs.road_test.ui.Palette;
import com.ccs.road_test.ui.Ui;
import com.ccs.road_test.ui.ZoomImageView;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public class MainActivity extends AppCompatActivity {
    private static final int PAGE_SIZE = 40;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private PdrRepository repository;
    private SharedPreferences preferences;
    private SessionStore sessionStore;
    private GuidanceRepository guidanceRepository;
    private TrainingCategory category;
    private QuestionGuidance currentGuidance;
    private TextView examTimer;
    private final Runnable examTick = this::tickExam;
    private List<Topic> topics = new ArrayList<>();
    private Map<String, String> metadata = new HashMap<>();
    private int totalQuestions;
    private Ui ui;
    private Palette colors;
    private LinearLayout body;
    private LinearLayout results;
    private String screen = "home";
    private String questionOrigin = "home";
    private Integer topicId;
    private String query = "";
    private int loaded;
    private int generation;
    private int searchGeneration;
    private boolean destroyed;
    private boolean initialized;
    private int requestedQuestionId = -1;
    private PracticeSession session;
    private Question currentQuestion;
    private int singleSelection;
    private boolean favorite;
    private boolean questionReview;
    private AlertDialog activeExamDialog;
    private SharedPreferences.OnSharedPreferenceChangeListener sessionListener;
    private boolean answerPending;
    private Bitmap currentImage;
    private Runnable searchTask;

    @Override protected void onCreate(Bundle state) {
        preferences = getSharedPreferences("pdr_preferences", MODE_PRIVATE);
        getDelegate().setLocalNightMode(preferences.getBoolean("dark", true)
                ? androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
                : androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(state);
        sessionStore = new SessionStore(this);
        session = sessionStore.load();
        category = TrainingCategory.fromCode(preferences.getString("category", "B"));
        if (state != null) {
            screen = state.getString("screen", "home");
            questionOrigin = state.getString("origin", "home");
            int topic = state.getInt("topic", -1);
            topicId = topic < 0 ? null : topic;
            query = state.getString("query", "");
            singleSelection = state.getInt("singleSelection", 0);
            questionReview = state.getBoolean("questionReview", false);
            requestedQuestionId = state.getInt("question", -1);
        }
        sessionListener = (prefs, key) -> {
            if (!"session".equals(key) || destroyed) return;
            PracticeSession saved = sessionStore.load();
            if (session != null && saved != null && session.sessionId.equals(saved.sessionId)) {
                session = saved;
                if (initialized && "practice".equals(screen) && !answerPending && !session.finished
                        && currentQuestion != null && currentQuestion.id == session.ids.get(session.index)) renderQuestion(true);
            }
        };
        preferences.registerOnSharedPreferenceChangeListener(sessionListener);
        colors = new Palette(preferences.getBoolean("dark", true));
        ui = new Ui(this, colors);
        EdgeToEdge.enable(this);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { navigateBack(); }
        });
        buildPage(getString(R.string.app_name), false);
        ui.add(body, ui.text(getString(R.string.loading), 17, colors.muted), 24);
        String restoredScreen = screen;
        int restoredQuestion = state == null ? -1 : state.getInt("question", -1);
        submit(() -> {
            repository = new PdrRepository(getApplicationContext());
            topics = repository.getTopics();
            guidanceRepository = new GuidanceRepository(getApplicationContext());
            metadata = repository.getMetadata();
            totalQuestions = repository.getQuestionCount();
            return true;
        }, ignored -> {
            initialized = true;
            session = sessionStore.load();
            screen = restoredScreen;
            if (session != null && session.exam && !session.finished && session.isExpired(System.currentTimeMillis())) {
                finishExam("timeout");
                return;
            }
            if ("question".equals(screen) && restoredQuestion > 0) openQuestion(restoredQuestion, false);
            else refreshScreen();
            startExamTicker();
        }, () -> showLoadError());
    }

    private void refreshScreen() {
        switch (screen) {
            case "topics": showTopics(); break;
            case "browse": showBrowse(); break;
            case "favorites": showSaved(false); break;
            case "mistakes": showSaved(true); break;
            case "about": showAbout(); break;
            case "progress": showTopicProgress(); break;
            case "practice":
                if (session != null) { if (session.finished) showResult(); else openQuestion(session.ids.get(session.index), true); } else showHome();
                break;
            case "result":
                if (session != null) showResult(); else showHome();
                break;
            case "question":
                if (requestedQuestionId > 0) openQuestion(requestedQuestionId, false); else showHome();
                break;
            default: showHome();
        }
    }

    private void buildPage(String title, boolean back) {
        generation++;
        examTimer = null;
        if (searchTask != null) handler.removeCallbacks(searchTask);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(colors.background);
        LinearLayout outer = ui.column();
        int available = getResources().getDisplayMetrics().widthPixels;
        FrameLayout.LayoutParams outerParams = new FrameLayout.LayoutParams(Math.min(available, ui.dp(720)), -1, Gravity.CENTER_HORIZONTAL);
        root.addView(outer, outerParams);
        setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
        WindowCompat.getInsetsController(getWindow(), root).setAppearanceLightStatusBars(!colors.dark);
        WindowCompat.getInsetsController(getWindow(), root).setAppearanceLightNavigationBars(!colors.dark);
        LinearLayout toolbar = ui.row();
        toolbar.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(4));
        if (back) {
            Button backButton = ui.button(getString(R.string.back), false, this::navigateBack);
            toolbar.addView(backButton, new LinearLayout.LayoutParams(-2, -2));
        }
        TextView label = ui.text(title, 14, colors.muted);
        label.setId(R.id.screen_title);
        if ("practice".equals(screen) && session != null && session.exam && !session.finished) {
            label.setId(R.id.exam_timer);
            label.setText(getString(R.string.exam_header, formatTime(session.getRemainingMillis(System.currentTimeMillis()))));
            label.setTextColor(colors.accent);
            label.setTextSize(17);
            examTimer = label;
        }
        label.setPadding(ui.dp(back ? 12 : 8), 0, ui.dp(8), 0);
        toolbar.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton theme = new ImageButton(this);
        theme.setImageResource(R.drawable.ic_theme);
        theme.setImageTintList(android.content.res.ColorStateList.valueOf(colors.text));
        theme.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(colors.line), ui.shape(colors.background, colors.line, 28), null));
        theme.setContentDescription(getString(R.string.theme));
        theme.setEnabled(initialized);
        theme.setAlpha(initialized ? 1f : 0.4f);
        theme.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));
        theme.setOnClickListener(v -> {
            preferences.edit().putBoolean("dark", !colors.dark).apply();
            getDelegate().setLocalNightMode(!colors.dark
                    ? androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
                    : androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO);
        });
        toolbar.addView(theme, new LinearLayout.LayoutParams(ui.dp(52), ui.dp(52)));
        outer.addView(toolbar);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        outer.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        body = ui.column();
        body.setPadding(ui.dp(24), ui.dp(20), ui.dp(24), ui.dp(28));
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
    }

    private void showHome() {
        screen = "home";
        buildPage(getString(R.string.home_eyebrow), false);
        ui.add(body, ui.title(getString(R.string.home_title)), 14);
        ui.add(body, ui.text(getString(R.string.bank_count, categoryQuestionCount(), categoryTopicCount()), 17, colors.accent), 20);
        Button categoryButton = ui.button(getString(R.string.category_label, category.label), false, this::showCategoryPicker);
        categoryButton.setId(R.id.home_category);
        ui.add(body, categoryButton, 20);
        ui.add(body, ui.text(getString(R.string.category_scope), 13, colors.muted), 10);
        if (session != null && !session.finished) {
            String caption = session.exam ? getString(R.string.exam_continue, formatTime(session.getRemainingMillis(System.currentTimeMillis())))
                    : getString(R.string.continue_practice, session.index + 1, session.ids.size());
            ui.add(body, ui.button(caption, true, () -> openQuestion(session.ids.get(session.index), true)), 24);
        } else if (session != null) {
            ui.add(body, ui.button(getString(R.string.last_result), false, this::showResult), 24);
        }
        Button topicsButton = ui.button(getString(R.string.study_topics), session == null || session.finished, this::showTopics);
        topicsButton.setId(R.id.home_topics);
        ui.add(body, topicsButton, 20);
        ui.add(body, ui.button(getString(R.string.practice_20), false, () -> requestPractice(null, true)), 12);
        ui.add(body, ui.text(getString(R.string.practice_caption), 13, colors.muted), 10);
        Button examButton = ui.button(getString(R.string.exam_start), false, this::requestExam);
        examButton.setId(R.id.home_exam);
        examButton.setEnabled(category != TrainingCategory.ALL);
        examButton.setAlpha(examButton.isEnabled() ? 1f : .4f);
        ui.add(body, examButton, 24);
        ui.add(body, ui.text(getString(category == TrainingCategory.ALL ? R.string.category_all_note : R.string.exam_caption), 13, colors.muted), 10);
        Button dueButton = ui.button(getString(R.string.review_today, 0), false, this::requestDueReview);
        dueButton.setId(R.id.home_due);
        dueButton.setVisibility(View.GONE);
        ui.add(body, dueButton, 24);
        TextView dueCaption = ui.text(getString(R.string.review_empty), 13, colors.muted);
        ui.add(body, dueCaption, 10);
        Button searchButton = ui.button(getString(R.string.search_bank), false, () -> { topicId = null; query = ""; showBrowse(); });
        searchButton.setId(R.id.home_search);
        ui.add(body, searchButton, 20);
        LinearLayout links = ui.row();
        addEqual(links, ui.button(getString(R.string.favorites), false, () -> showSaved(false)), false);
        addEqual(links, ui.button(getString(R.string.mistakes), false, () -> showSaved(true)), true);
        ui.add(body, links, 12);
        ui.line(body, 28);
        ui.add(body, ui.text(getString(R.string.progress), 20, colors.text), 22);
        TextView statsLabel = ui.text("", 15, colors.muted);
        ui.add(body, statsLabel, 10);
        ProgressBar progress = progressBar(categoryQuestionCount(), 0);
        ui.add(body, progress, 12);
        final TrainingCategory filter = category;
        submit(() -> repository.getStats(filter), stats -> {
            statsLabel.setText(getString(R.string.progress_caption, stats.attempted, categoryQuestionCount(), stats.correct));
            progress.setProgress(stats.attempted);
            if (stats.due > 0) {
                dueButton.setText(getString(R.string.review_today, stats.due));
                dueButton.setVisibility(View.VISIBLE);
                dueCaption.setText(R.string.review_caption);
            }
        });
        Button progressButton = ui.button(getString(R.string.topic_progress_title), false, this::showTopicProgress);
        progressButton.setId(R.id.home_progress);
        ui.add(body, progressButton, 16);
        ui.add(body, ui.text(getString(R.string.progress_note), 13, colors.muted), 12);
        ui.add(body, ui.button(getString(R.string.about), false, this::showAbout), 28);
    }

    private int categoryQuestionCount() {
        int count = 0;
        for (Topic topic : topics) if (category.includesTopic(topic.id)) count += topic.count;
        return count;
    }

    private int categoryTopicCount() {
        int count = 0;
        for (Topic topic : topics) if (category.includesTopic(topic.id)) count++;
        return count;
    }

    private void showCategoryPicker() {
        TrainingCategory[] categories = TrainingCategory.values();
        String[] labels = new String[categories.length];
        int checked = 0;
        for (int i = 0; i < categories.length; i++) {
            labels[i] = categories[i].label;
            if (categories[i] == category) checked = i;
        }
        new AlertDialog.Builder(this).setTitle(R.string.choose_category).setSingleChoiceItems(labels, checked, (dialog, which) -> {
            category = categories[which];
            preferences.edit().putString("category", category.code).apply();
            topicId = null;
            query = "";
            dialog.dismiss();
            showHome();
        }).setNegativeButton(R.string.cancel, null).show();
    }

    private ProgressBar progressBar(int total, int attempted) {
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(Math.max(1, total));
        bar.setProgress(attempted);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(colors.accent));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(colors.line));
        return bar;
    }

    private void showTopics() {
        screen = "topics";
        buildPage(getString(R.string.topics), true);
        ui.add(body, ui.title(getString(R.string.study_topics)), 0);
        ui.add(body, ui.text(getString(R.string.category_label, category.label), 14, colors.muted), 10);
        final TrainingCategory filter = category;
        submit(() -> repository.getTopicProgress(filter), progress -> appendTopicProgress(progress, false));
    }

    private void showTopicProgress() {
        screen = "progress";
        buildPage(getString(R.string.topic_progress_title), true);
        ui.add(body, ui.title(getString(R.string.topic_progress_title)), 0);
        ui.add(body, ui.text(getString(R.string.category_label, category.label), 14, colors.muted), 10);
        ui.add(body, ui.text(getString(R.string.review_caption), 13, colors.muted), 14);
        final TrainingCategory filter = category;
        submit(() -> repository.getTopicProgress(filter), progress -> appendTopicProgress(progress, true));
    }

    private void appendTopicProgress(List<TopicProgress> progress, boolean weakestFirst) {
        List<TopicProgress> ordered = new ArrayList<>(progress);
        if (weakestFirst) ordered.sort((a, b) -> {
            int mistakes = Integer.compare(b.mistakes, a.mistakes);
            return mistakes != 0 ? mistakes : Integer.compare(a.topicId, b.topicId);
        });
        for (TopicProgress item : ordered) {
            String caption = getString(R.string.topic_progress_caption, item.attempted, item.total, item.correct, item.mistakes);
            if (item.due > 0) caption += "\n" + getString(R.string.topic_due_caption, item.due);
            addListRow(body, topicSection(item.topicId), topicTitle(item.topicId), caption, () -> {
                topicId = item.topicId; query = ""; showBrowse();
            });
            ui.add(body, progressBar(item.total, item.attempted), 0);
        }
    }

    private void showBrowse() {
        screen = "browse";
        buildPage(topicId == null ? getString(R.string.search_bank) : getString(R.string.topic_number, topicSection(topicId)), true);
        String title = getString(R.string.questions);
        for (Topic topic : topics) if (topicId != null && topic.id == topicId) title = topicTitle(topic.id);
        ui.add(body, ui.title(title), 0);
        if (topicId != null) ui.add(body, ui.button(getString(R.string.study_topic), true, () -> requestPractice(topicId, false)), 20);
        EditText search = new EditText(this);
        search.setId(R.id.search_input);
        search.setSingleLine(true);
        search.setTextSize(16);
        search.setTextColor(colors.text);
        search.setHintTextColor(colors.muted);
        search.setHint(R.string.search_hint);
        search.setContentDescription(getString(R.string.search_hint));
        search.setBackground(ui.shape(colors.surface, colors.line, 16));
        search.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        search.setText(query);
        ui.add(body, search, 20);
        results = ui.column();
        ui.add(body, results, 12);
        loaded = 0;
        loadSearch(true);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s.toString();
                searchGeneration++;
                if (searchTask != null) handler.removeCallbacks(searchTask);
                searchTask = () -> loadSearch(true);
                handler.postDelayed(searchTask, 250);
            }
            public void afterTextChanged(Editable text) { }
        });
    }

    private void loadSearch(boolean reset) {
        if (reset) { loaded = 0; results.removeAllViews(); }
        final int searchToken = ++searchGeneration;
        final String text = query;
        final Integer filter = topicId;
        final int offset = loaded;
        final TrainingCategory trainingCategory = category;
        submit(() -> repository.searchQuestions(text, filter, PAGE_SIZE + 1, offset, trainingCategory), questions -> {
            if (searchToken != searchGeneration) return;
            int count = Math.min(questions.size(), PAGE_SIZE);
            for (int i = 0; i < count; i++) {
                Question question = questions.get(i);
                addQuestionRow(results, question);
            }
            loaded += count;
            if (loaded == 0) ui.add(results, ui.text(getString(R.string.empty_search), 16, colors.muted), 24);
            if (questions.size() > PAGE_SIZE) {
                Button more = ui.button(getString(R.string.show_more), false, () -> {});
                more.setOnClickListener(v -> { results.removeView(more); loadSearch(false); });
                ui.add(results, more, 20);
            }
        });
    }

    private void showSaved(boolean mistakes) {
        screen = mistakes ? "mistakes" : "favorites";
        buildPage(getString(mistakes ? R.string.mistakes : R.string.favorites), true);
        ui.add(body, ui.title(getString(mistakes ? R.string.mistakes : R.string.favorites)), 0);
        submit(() -> {
            List<Integer> ids = mistakes ? repository.getMistakeIds(category) : repository.getFavoriteIds(category);
            List<Question> questions = new ArrayList<>();
            for (int id : ids) { Question question = repository.getQuestion(id); if (question != null) questions.add(question); }
            return questions;
        }, questions -> {
            if (questions.isEmpty()) {
                ui.add(body, ui.text(getString(mistakes ? R.string.empty_mistakes : R.string.empty_favorites), 17, colors.muted), 28);
                return;
            }
            List<Integer> ids = new ArrayList<>();
            for (Question question : questions) ids.add(question.id);
            ui.add(body, ui.button(getString(mistakes ? R.string.study_mistakes : R.string.study_saved), true, () -> confirmStart(ids)), 24);
            for (Question question : questions) addQuestionRow(body, question);
        });
    }

    private void addQuestionRow(LinearLayout parent, Question question) {
        addListRow(parent, topicSection(question.topicId) + "." + question.number, question.text, "", () -> {
            questionOrigin = screen;
            singleSelection = 0;
            questionReview = false;
            openQuestion(question.id, false);
        });
    }

    private void addListRow(LinearLayout parent, String number, String title, String caption, Runnable action) {
        LinearLayout row = ui.row();
        row.setGravity(Gravity.TOP);
        row.setPadding(0, ui.dp(20), 0, ui.dp(20));
        TextView index = ui.text(number, 13, colors.accent);
        index.setPadding(0, ui.dp(3), ui.dp(10), 0);
        row.addView(index, new LinearLayout.LayoutParams(ui.dp(52), -2));
        LinearLayout labels = ui.column();
        ui.add(labels, ui.text(title, 17, colors.text), 0);
        if (!caption.isEmpty()) ui.add(labels, ui.text(caption, 13, colors.muted), 7);
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        row.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(colors.line), null, ui.shape(colors.surface, colors.surface, 8)));
        row.setFocusable(true);
        row.setOnClickListener(v -> action.run());
        ui.add(parent, row, 0);
        ui.line(parent, 0);
    }

    private void requestPractice(Integer topic, boolean random) {
        submit(() -> {
            List<Integer> ids = new ArrayList<>(repository.getQuestionIds(topic, category));
            if (random) { Collections.shuffle(ids); return new ArrayList<>(ids.subList(0, Math.min(20, ids.size()))); }
            return ids;
        }, this::confirmStart);
    }

    private void confirmStart(List<Integer> ids) {
        if (ids.isEmpty()) return;
        Runnable start = () -> {
            session = new PracticeSession(ids);
            session.categoryCode = category.code;
            saveSession();
            openQuestion(session.ids.get(0), true);
        };
        if (session != null && !session.finished) {
            new AlertDialog.Builder(this).setTitle(R.string.resume_dialog_title).setMessage(R.string.resume_dialog_message)
                    .setPositiveButton(R.string.start, (dialog, which) -> start.run()).setNegativeButton(R.string.cancel, null).show();
        } else start.run();
    }

    private void openQuestion(int id, boolean practice) {
        if (practice && session != null && session.finished) { showResult(); return; }
        if (practice && session != null && session.exam && !session.finished && session.isExpired(System.currentTimeMillis())) {
            finishExam("timeout");
            return;
        }
        if (practice) questionReview = false;
        requestedQuestionId = id;
        answerPending = false;
        screen = practice ? "practice" : "question";
        currentImage = null;
        buildPage(practice ? getString(R.string.practice_position, session.index + 1, session.ids.size()) : getString(R.string.questions), true);
        TextView loading = ui.text(getString(R.string.loading), 16, colors.muted);
        ui.add(body, loading, 24);
        submit(() -> {
            Question question = repository.getQuestion(id);
            if (question == null) throw new IllegalStateException("Missing question " + id);
            boolean saved = repository.isFavorite(id);
            Bitmap bitmap = null;
            if (question.imagePath != null && !question.imagePath.isEmpty()) {
                try (InputStream stream = getAssets().open(question.imagePath)) { bitmap = BitmapFactory.decodeStream(stream); }
            }
            return new QuestionPage(question, saved, bitmap, guidanceRepository.get(question.id, question.topicId));
        }, page -> {
            currentQuestion = page.question;
            favorite = page.favorite;
            currentImage = page.image;
            currentGuidance = page.guidance;
            renderQuestion(practice);
            startExamTicker();
        });
    }

    private void renderQuestion(boolean practice) {
        body.removeAllViews();
        Question question = currentQuestion;
        int selected = practice ? session.selected[session.index] : singleSelection;
        boolean exam = practice && session.exam && !session.finished;
        boolean reveal = !exam && (selected != 0 || questionReview);
        if (exam) ui.add(body, ui.text(getString(R.string.exam_position, session.index + 1, session.ids.size(), session.answeredCount()), 14, colors.muted), 0);
        LinearLayout header = ui.row();
        TextView number = ui.text(getString(R.string.question_number, topicSection(question.topicId), question.number), 14, colors.accent);
        header.addView(number, new LinearLayout.LayoutParams(0, -2, 1));
        Button savedButton = ui.button(getString(favorite ? R.string.saved : R.string.save), false, () -> {});
        savedButton.setId(R.id.question_favorite);
        savedButton.setOnClickListener(v -> {
            savedButton.setEnabled(false);
            submit(() -> repository.toggleFavorite(question.id), saved -> {
                favorite = saved;
                savedButton.setText(favorite ? R.string.saved : R.string.save);
                savedButton.setEnabled(true);
            }, () -> { savedButton.setEnabled(true); toast(R.string.action_error); });
        });
        header.addView(savedButton);
        ui.add(body, header, 0);
        TextView questionText = ui.text(question.text, 22, colors.text);
        questionText.setId(R.id.question_text);
        questionText.setTextIsSelectable(true);
        ui.add(body, questionText, 24);
        if (currentImage != null) {
            ImageView image = new ImageView(this);
            image.setAdjustViewBounds(true);
            image.setMaxHeight(ui.dp(360));
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setImageBitmap(currentImage);
            image.setBackgroundColor(android.graphics.Color.WHITE);
            image.setContentDescription(getString(R.string.image_description));
            image.setOnClickListener(v -> showImage());
            ui.add(body, image, 20);
            ui.add(body, ui.text(getString(R.string.image_hint), 12, colors.muted), 8);
        } else if (question.imagePath != null && !question.imagePath.isEmpty()) {
            ui.add(body, ui.text(getString(R.string.image_error), 16, colors.negative), 20);
        }
        ui.add(body, ui.text(getString(answerPending ? R.string.saving_answer : R.string.choose_answer), 13, colors.muted), 24);
        int correctPosition = 0;
        for (Answer answer : question.answers) {
            if (answer.correct) correctPosition = answer.position;
            String label = answer.position + ".  " + answer.text;
            if (reveal && answer.correct) label += "\n" + getString(R.string.correct_choice);
            else if (selected == answer.position) label += "\n" + getString(R.string.your_choice);
            Button choice = ui.button(label, false, () -> selectAnswer(answer.position, practice));
            int[] answerIds = {R.id.question_answer_1, R.id.question_answer_2, R.id.question_answer_3, R.id.question_answer_4, R.id.question_answer_5};
            choice.setId(answerIds[answer.position - 1]);
            choice.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            choice.setTextSize(17);
            choice.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16));
            int border = exam ? (selected == answer.position ? colors.accent : colors.line) : reveal && answer.correct ? colors.positive : selected == answer.position ? colors.negative : colors.line;
            choice.setBackground(ui.shape(selected == answer.position ? colors.surface : colors.background, border, 16));
            choice.setClickable(!questionReview && (exam || selected == 0) && !answerPending);
            if ((reveal && answer.correct) || (selected != 0 && selected == answer.position)) choice.setTextColor(border);
            ui.add(body, choice, 12);
        }
        if (reveal) {
            boolean correct = selected == correctPosition;
            TextView feedback = ui.text(correct ? getString(R.string.correct) : getString(selected == 0 ? R.string.unanswered_correct : R.string.incorrect, correctPosition), 16,
                    correct ? colors.positive : colors.negative);
            feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            ui.add(body, feedback, 20);
        }
        if (exam && selected != 0) ui.add(body, ui.text(getString(R.string.exam_selected), 14, colors.muted), 18);
        if (reveal) appendGuidance();
        ui.add(body, ui.text(getString(R.string.source_page, question.sourcePage), 12, colors.muted), 16);
        if (practice) {
            LinearLayout navigation = ui.row();
            Button previous = ui.button(getString(R.string.previous), false, () -> {
                session.index--; saveSession(); openQuestion(session.ids.get(session.index), true);
            });
            previous.setId(R.id.question_previous);
            previous.setEnabled(session.index > 0 && !answerPending);
            previous.setAlpha(session.index > 0 ? 1f : 0.4f);
            boolean last = session.index == session.ids.size() - 1;
            Button next = ui.button(getString(last ? R.string.finish : R.string.next), true, () -> {
                if (last) { if (exam) showExamMap(); else { session.finished = true; saveSession(); showResult(); } }
                else { session.index++; saveSession(); openQuestion(session.ids.get(session.index), true); }
            });
            next.setId(R.id.question_next);
            if (exam && last) next.setText(getString(R.string.exam_question_map, session.answeredCount(), session.ids.size()));
            next.setEnabled((exam || selected != 0) && !answerPending);
            next.setAlpha(next.isEnabled() ? 1f : 0.4f);
            addEqual(navigation, previous, false);
            addEqual(navigation, next, true);
            ui.add(body, navigation, 28);
            if (exam) {
                Button skip = ui.button(getString(R.string.exam_skip), false, () -> {
                    int index = session.nextUnansweredIndex();
                    if (index >= 0) { session.index = index; saveSession(); openQuestion(session.ids.get(index), true); }
                    else showExamMap();
                });
                skip.setId(R.id.question_skip);
                ui.add(body, skip, 12);
                Button map = ui.button(getString(R.string.exam_question_map, session.answeredCount(), session.ids.size()), false, this::showExamMap);
                map.setId(R.id.question_map);
                ui.add(body, map, 12);
                Button finish = ui.button(getString(R.string.exam_finish), false, this::confirmFinishExam);
                finish.setId(R.id.question_finish);
                ui.add(body, finish, 12);
            }
        }
    }

    private void selectAnswer(int position, boolean practice) {
        if (questionReview || (practice && session.finished)) return;
        boolean exam = practice && session.exam && !session.finished;
        if (exam) {
            if (session.isExpired(System.currentTimeMillis())) { finishExam("timeout"); return; }
            int old = session.selected[session.index];
            session.selected[session.index] = position;
            if (!saveSession()) session.selected[session.index] = old;
            renderQuestion(true);
            return;
        }
        if (answerPending || (practice ? session.isAnswered() : singleSelection != 0)) return;
        final int questionId = currentQuestion.id;
        final PracticeSession answeredSession = session;
        final int answeredIndex = practice ? session.index : -1;
        answerPending = true;
        renderQuestion(practice);
        // A durable snapshot is saved on the worker even if rotation destroys this Activity.
        final PracticeSession snapshot = practice ? answeredSession.copy() : null;
        if (snapshot != null) snapshot.selected[answeredIndex] = position;
        submit(() -> {
            repository.recordAnswer(questionId, position);
            if (snapshot != null && !sessionStore.save(snapshot)) throw new java.io.IOException("Session save failed");
            return true;
        }, ignored -> {
            answerPending = false;
            if (practice && session != null && session.sessionId.equals(answeredSession.sessionId)) session = snapshot;
            else if (!practice) singleSelection = position;
            renderQuestion(practice);
        }, () -> {
            answerPending = false;
            toast(R.string.action_error);
            renderQuestion(practice);
        });
    }

    private void appendGuidance() {
        if (currentGuidance == null) return;
        LinearLayout guidance = ui.column();
        guidance.setId(R.id.question_guidance);
        guidance.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16));
        guidance.setBackground(ui.shape(colors.surface, colors.line, 16));
        boolean explained = currentGuidance.explanation != null && !currentGuidance.explanation.isEmpty();
        ui.add(guidance, ui.text(getString(explained ? R.string.guidance_title : R.string.guidance_reference), 18, colors.text), 0);
        if (explained) ui.add(guidance, ui.text(currentGuidance.explanation, 16, colors.text), 10);
        if (currentGuidance.referenceTitle != null && !currentGuidance.referenceTitle.isEmpty())
            ui.add(guidance, ui.text(currentGuidance.referenceTitle, 14, colors.accent), 12);
        if (currentGuidance.referenceText != null && !currentGuidance.referenceText.isEmpty())
            ui.add(guidance, ui.text(currentGuidance.referenceText, 14, colors.muted), 10);
        final String source = currentGuidance.referenceUrl;
        if (source != null && source.startsWith("https://"))
            ui.add(guidance, ui.button(getString(R.string.guidance_open_source), false, () -> openUrl(source)), 14);
        ui.add(body, guidance, 24);
    }

    private void requestDueReview() {
        final TrainingCategory filter = category;
        submit(() -> repository.getDueQuestionIds(filter, 40, System.currentTimeMillis()), ids -> {
            if (ids.isEmpty()) toast(R.string.review_empty); else confirmStart(ids);
        });
    }

    private void requestExam() {
        if (category == TrainingCategory.ALL) { showCategoryPicker(); return; }
        final TrainingCategory selectedCategory = category;
        submit(() -> repository.getExamQuestionIds(selectedCategory, new java.util.Random()), ids -> {
            Runnable start = () -> {
                session = PracticeSession.exam(ids, selectedCategory.code, System.currentTimeMillis());
                if (saveSession()) { openQuestion(session.ids.get(0), true); startExamTicker(); }
            };
            if (session != null && !session.finished) new AlertDialog.Builder(this)
                    .setTitle(R.string.resume_dialog_title).setMessage(R.string.resume_dialog_message)
                    .setPositiveButton(R.string.start, (dialog, which) -> start.run()).setNegativeButton(R.string.cancel, null).show();
            else new AlertDialog.Builder(this).setTitle(R.string.exam_start).setMessage(getString(R.string.exam_caption) + "\n\n" + getString(R.string.exam_distribution))
                    .setPositiveButton(R.string.start, (dialog, which) -> start.run()).setNegativeButton(R.string.cancel, null).show();
        }, () -> toast(R.string.exam_loading_error));
    }

    private void showExamMap() {
        if (session == null || !session.exam || session.finished) { if (session != null) showResult(); return; }
        final String displayedSession = session.sessionId;
        String[] labels = new String[session.ids.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = getString(R.string.exam_map_item, i + 1,
                getString(session.selected[i] == 0 ? R.string.exam_map_unanswered : R.string.exam_map_answered));
        activeExamDialog = new AlertDialog.Builder(this).setTitle(R.string.exam_map_title).setItems(labels, (dialog, which) -> {
            if (session == null || !displayedSession.equals(session.sessionId)) return;
            if (session.finished) { showResult(); return; }
            session.index = which;
            saveSession();
            openQuestion(session.ids.get(which), true);
        }).setNegativeButton(R.string.close, null).show();
    }

    private void confirmFinishExam() {
        activeExamDialog = new AlertDialog.Builder(this).setTitle(R.string.exam_finish_title)
                .setMessage(getString(R.string.exam_finish_message, session.ids.size() - session.answeredCount()))
                .setPositiveButton(R.string.exam_finish, (dialog, which) -> finishExam("submitted"))
                .setNegativeButton(R.string.cancel, null).show();
    }

    private void finishExam(String reason) {
        if (session == null || !session.exam || session.finished) return;
        session.finished = true;
        session.finishReason = session.isExpired(System.currentTimeMillis()) ? "timeout" : reason;
        saveSession();
        handler.removeCallbacks(examTick);
        if (activeExamDialog != null) { activeExamDialog.dismiss(); activeExamDialog = null; }
        showResult();
    }

    private void startExamTicker() {
        handler.removeCallbacks(examTick);
        if (!destroyed && initialized && session != null && session.exam && !session.finished) handler.post(examTick);
    }

    private void tickExam() {
        if (destroyed || !initialized || session == null || !session.exam || session.finished) return;
        long remaining = session.getRemainingMillis(System.currentTimeMillis());
        if (remaining == 0) { finishExam("timeout"); return; }
        if (examTimer != null) examTimer.setText(getString(R.string.exam_header, formatTime(remaining)));
        handler.postDelayed(examTick, 500);
    }

    private static String formatTime(long millis) {
        long seconds = (millis + 999) / 1000;
        return String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private void showResult() {
        screen = "result";
        buildPage(getString(session.exam ? R.string.exam_finish : R.string.result_title), true);
        final PracticeSession completed = session;
        submit(() -> {
            boolean recorded = true;
            if (completed.exam && !completed.progressRecorded) {
                try { repository.recordExamAnswers(completed.sessionId, completed.ids, completed.selected); }
                catch (RuntimeException error) { recorded = false; android.util.Log.e("PdrExam", "Cannot record exam progress", error); }
            }
            List<Integer> incorrect = new ArrayList<>();
            List<Question> questions = new ArrayList<>();
            int[] correctPositions = new int[completed.ids.size()];
            for (int i = 0; i < completed.ids.size(); i++) {
                Question question = repository.getQuestion(completed.ids.get(i));
                questions.add(question);
                if (question != null) for (Answer answer : question.answers)
                    if (answer.correct) correctPositions[i] = answer.position;
                if (completed.selected[i] == 0 || completed.selected[i] != correctPositions[i]) incorrect.add(completed.ids.get(i));
            }
            ExamResult result = ExamResult.evaluate(completed.selected, correctPositions, "timeout".equals(completed.finishReason));
            return new Result(result, incorrect, questions, recorded);
        }, result -> {
            if (completed.exam && result.recorded) { completed.progressRecorded = true; saveSession(); }
            int status = completed.exam ? (result.score.passed ? R.string.exam_passed : R.string.exam_failed) : R.string.result_title;
            TextView statusView = ui.title(getString(status));
            statusView.setId(R.id.result_status);
            ui.add(body, statusView, 18);
            if (completed.exam && "timeout".equals(completed.finishReason)) ui.add(body, ui.text(getString(R.string.exam_timed_out), 17, colors.negative), 18);
            TextView score = ui.text(getString(R.string.result_score, result.score.correct, completed.ids.size()), 64, colors.accent);
            score.setId(R.id.result_score);
            score.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            ui.add(body, score, 32);
            ui.add(body, ui.text(getString(R.string.result_caption), 18, colors.text), 8);
            ui.add(body, ui.text(getString(R.string.exam_error_count, result.score.mistakes, result.score.unanswered), 15, colors.muted), 12);
            if (!result.recorded) ui.add(body, ui.text(getString(R.string.exam_record_error), 15, colors.negative), 16);
            if (!result.incorrect.isEmpty()) ui.add(body, ui.button(getString(R.string.retry_mistakes), true, () -> confirmStart(result.incorrect)), 28);
            if (completed.exam) ui.add(body, ui.button(getString(R.string.exam_start), result.incorrect.isEmpty(), this::requestExam), 16);
            else ui.add(body, ui.button(getString(R.string.new_practice), result.incorrect.isEmpty(), () -> requestPractice(null, true)), 16);
            ui.add(body, ui.button(getString(R.string.go_home), false, this::showHome), 12);
            ui.line(body, 28);
            ui.add(body, ui.text(getString(R.string.review_answers), 22, colors.text), 24);
            for (int i = 0; i < completed.ids.size(); i++) {
                final Question question = result.questions.get(i);
                if (question == null) continue;
                final int chosen = completed.selected[i];
                boolean correct = false;
                for (Answer answer : question.answers) if (answer.correct && answer.position == chosen) correct = true;
                String caption = getString(chosen == 0 ? R.string.review_unanswered : correct ? R.string.review_correct : R.string.review_incorrect);
                addListRow(body, String.valueOf(i + 1), question.text, caption, () -> {
                    questionOrigin = "result";
                    singleSelection = chosen;
                    questionReview = true;
                    openQuestion(question.id, false);
                });
            }
        });
    }

    private String topicSection(int id) {
        for (Topic topic : topics) if (topic.id == id) {
            java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("^([0-9]+(?:\\.[0-9]+)?)\\.\\s").matcher(topic.title);
            if (matcher.find()) return matcher.group(1);
        }
        return String.valueOf(id);
    }

    private String topicTitle(int id) {
        for (Topic topic : topics) if (topic.id == id)
            return topic.title.replaceFirst("^[0-9]+(?:\\.[0-9]+)?\\.\\s+", "");
        return getString(R.string.questions);
    }

    private void showAbout() {
        screen = "about";
        buildPage(getString(R.string.about), true);
        ui.add(body, ui.title(getString(R.string.about)), 0);
        ui.add(body, ui.text(getString(R.string.bank_count, totalQuestions, topics.size()), 18, colors.accent), 24);
        String version = metadata.get("source_version");
        if (version != null) ui.add(body, ui.text(getString(R.string.source_version, version), 15, colors.text), 16);
        String checked = metadata.get("checked_on");
        if (checked != null) ui.add(body, ui.text(getString(R.string.checked_on, checked), 14, colors.muted), 8);
        ui.add(body, ui.text(getString(R.string.about_text), 16, colors.text), 24);
        addSourceLink(R.string.official_questions, metadata.get("questions_url"));
        addSourceLink(R.string.official_answers, metadata.get("answers_url"));
    }

    private void addSourceLink(int label, String url) {
        if (url != null && url.startsWith("https://")) ui.add(body, ui.button(getString(label), false, () -> openUrl(url)), 20);
    }

    private void openUrl(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (ActivityNotFoundException e) { toast(R.string.no_browser); }
    }

    private void showImage() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout content = ui.column();
        content.setBackgroundColor(colors.background);
        content.setPadding(ui.dp(12), ui.dp(24), ui.dp(12), ui.dp(24));
        ZoomImageView image = new ZoomImageView(this, currentImage);
        image.setContentDescription(getString(R.string.image_title));
        content.addView(image, new LinearLayout.LayoutParams(-1, 0, 1));
        ui.add(content, ui.button(getString(R.string.close), true, dialog::dismiss), 12);
        dialog.setContentView(content);
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().setLayout(-1, -1);
    }

    private void navigateBack() {
        if (!initialized) { finish(); return; }
        if (answerPending) return;
        if ("practice".equals(screen) && session != null && session.exam && !session.finished) toast(R.string.exam_saved_exit);
        switch (screen) {
            case "home": finish(); break;
            case "question": screen = questionOrigin; refreshScreen(); break;
            case "browse": if (topicId != null) showTopics(); else showHome(); break;
            default: showHome();
        }
    }

    private void showLoadError() {
        buildPage(getString(R.string.app_name), false);
        ui.add(body, ui.title(getString(R.string.error_title)), 24);
        ui.add(body, ui.text(getString(R.string.error_message), 16, colors.muted), 20);
        ui.add(body, ui.button(getString(R.string.retry), true, this::recreate), 28);
    }

    private void addEqual(LinearLayout row, View view, boolean gap) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (gap) params.leftMargin = ui.dp(12);
        row.addView(view, params);
    }
    private boolean saveSession() {
        boolean saved = session == null ? sessionStore.clear() : sessionStore.save(session);
        if (!saved) toast(R.string.action_error);
        return saved;
    }
    private void toast(int message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
    private <T> void submit(Callable<T> task, Consumer<T> success) { submit(task, success, () -> toast(R.string.action_error)); }
    private <T> void submit(Callable<T> task, Consumer<T> success, Runnable failure) {
        final int token = generation;
        worker.execute(() -> {
            try {
                T result = task.call();
                handler.post(() -> { if (!destroyed && token == generation) success.accept(result); });
            } catch (Exception error) {
                android.util.Log.e("PdrDatabase", "Database operation failed", error);
                handler.post(() -> { if (!destroyed && token == generation) failure.run(); });
            }
        });
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("screen", screen);
        out.putString("origin", questionOrigin);
        out.putInt("topic", topicId == null ? -1 : topicId);
        out.putString("query", query);
        out.putInt("question", requestedQuestionId);
        out.putInt("singleSelection", singleSelection);
        out.putBoolean("questionReview", questionReview);
        if (!answerPending) saveSession();
    }
    @Override protected void onResume() {
        super.onResume();
        startExamTicker();
    }
    @Override protected void onPause() {
        handler.removeCallbacks(examTick);
        super.onPause();
    }
    @Override protected void onDestroy() {
        destroyed = true;
        if (sessionListener != null) preferences.unregisterOnSharedPreferenceChangeListener(sessionListener);
        if (activeExamDialog != null) activeExamDialog.dismiss();
        handler.removeCallbacksAndMessages(null);
        worker.execute(() -> { if (repository != null) repository.close(); });
        worker.shutdown();
        super.onDestroy();
    }
    private static final class QuestionPage {
        final Question question; final boolean favorite; final Bitmap image; final QuestionGuidance guidance;
        QuestionPage(Question question, boolean favorite, Bitmap image, QuestionGuidance guidance) {
            this.question = question; this.favorite = favorite; this.image = image; this.guidance = guidance;
        }
    }
    private static final class Result {
        final ExamResult score; final List<Integer> incorrect; final List<Question> questions; final boolean recorded;
        Result(ExamResult score, List<Integer> incorrect, List<Question> questions, boolean recorded) {
            this.score = score; this.incorrect = incorrect; this.questions = questions; this.recorded = recorded;
        }
    }
}
