package com.ccs.road_test;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.UiController;
import androidx.test.espresso.ViewAction;
import androidx.test.espresso.NoMatchingViewException;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.ccs.road_test.data.Answer;
import com.ccs.road_test.data.PdrRepository;
import com.ccs.road_test.data.Question;
import com.ccs.road_test.data.Topic;
import com.ccs.road_test.data.TrainingCategory;
import com.ccs.road_test.practice.PracticeSession;

import org.hamcrest.Matcher;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isClickable;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isRoot;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Exercises the real Activity without answering into the user's learning progress. */
@RunWith(AndroidJUnit4.class)
public final class MainActivityFlowTest {
    private static final long UI_TIMEOUT_MILLIS = 15_000;
    private Context context;
    private SharedPreferences preferences;
    private Map<String, Object> savedPreferences;
    private ActivityScenario<MainActivity> scenario;

    @Before public void preservePreferencesAndChooseCategoryB() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        preferences = context.getSharedPreferences("pdr_preferences", Context.MODE_PRIVATE);
        savedPreferences = new HashMap<>();
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            Object value = entry.getValue();
            savedPreferences.put(entry.getKey(), value instanceof Set ? new HashSet<>((Set<?>) value) : value);
        }
        assertTrue(preferences.edit().clear().putString("category", "B").putBoolean("dark", true).commit());
    }

    @After public void restoreEveryPreference() {
        if (scenario != null) scenario.close();
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        if (preferences == null || savedPreferences == null) return;
        SharedPreferences.Editor editor = preferences.edit().clear();
        for (Map.Entry<String, Object> entry : savedPreferences.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof String) editor.putString(key, (String) value);
            else if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
            else if (value instanceof Integer) editor.putInt(key, (Integer) value);
            else if (value instanceof Long) editor.putLong(key, (Long) value);
            else if (value instanceof Float) editor.putFloat(key, (Float) value);
            else if (value instanceof Set) {
                Set<String> strings = new HashSet<>();
                for (Object item : (Set<?>) value) strings.add((String) item);
                editor.putStringSet(key, strings);
            } else throw new AssertionError("Unsupported preference value for " + key);
        }
        assertTrue("Restore user preferences", editor.commit());
    }

    @Test public void categoryBHomeAndTopicsExcludeOtherAdditionalBlocks() throws Exception {
        List<Topic> bankTopics;
        try (PdrRepository repository = new PdrRepository(context)) {
            bankTopics = repository.getTopics();
        }
        launchHome();
        onView(withText(context.getString(R.string.bank_count, 1762, 45))).check(matches(withText(containsString("1762"))));
        onView(withId(R.id.home_category)).check(matches(withText(containsString("B ·"))));
        onView(withId(R.id.home_topics)).perform(scrollTo(), click());
        String finalTitle = title(bankTopics.get(48));
        waitForView(withText(finalTitle));
        scenario.onActivity(activity -> {
            List<String> labels = textLabels(activity.getWindow().getDecorView());
            for (Topic topic : bankTopics) {
                if (TrainingCategory.B.includesTopic(topic.id)) {
                    assertTrue("Missing allowed topic " + topic.id, labels.contains(title(topic)));
                } else {
                    assertFalse("Other category topic shown: " + topic.id, labels.contains(title(topic)));
                }
            }
        });
    }

    @Test public void examChoiceHidesCorrectnessAndSurvivesRecreationWithOriginalDeadline() {
        launchHome();
        startExamFromHome();
        PracticeSession before = storedSession();
        assertTrue(before.exam);
        assertEquals("B", before.categoryCode);
        assertEquals(20, before.ids.size());
        assertEquals(0, before.answeredCount());
        long deadline = before.deadlineEpochMillis;
        String sessionId = before.sessionId;
        onView(withId(R.id.question_answer_1)).perform(scrollTo(), click());
        waitForView(withText(R.string.exam_selected));
        assertEquals(1, storedSession().selected[0]);
        assertCorrectnessHidden();

        scenario.recreate();
        waitForView(withId(R.id.question_text));
        waitForView(withText(R.string.exam_selected));
        PracticeSession restored = storedSession();
        assertEquals(sessionId, restored.sessionId);
        assertEquals(deadline, restored.deadlineEpochMillis);
        assertEquals(1, restored.selected[0]);
        assertEquals(1, restored.answeredCount());
        assertFalse(restored.finished);
        assertCorrectnessHidden();
        // Deliberately leave this answered exam unfinished: no learning progress is written.
    }

    @Test public void skippingAndQuestionMapReturnToUnansweredQuestions() {
        launchHome();
        startExamFromHome();
        PracticeSession original = storedSession();
        onView(withId(R.id.question_skip)).perform(scrollTo(), click());
        waitForSessionIndex(1);
        waitForView(withId(R.id.question_text));
        assertEquals(0, storedSession().answeredCount());
        onView(withId(R.id.question_map)).perform(scrollTo(), click());
        String first = context.getString(R.string.exam_map_item, 1, context.getString(R.string.exam_map_unanswered));
        onView(withText(first)).perform(click());
        waitForSessionIndex(0);
        waitForView(withId(R.id.question_text));
        assertEquals(original.ids, storedSession().ids);
        assertEquals(original.deadlineEpochMillis, storedSession().deadlineEpochMillis);
        assertEquals(0, storedSession().answeredCount());
        assertCorrectnessHidden();
    }

    @Test public void expiredExamOpensResultAndSkippedReviewShowsAnswerWithoutAllowingEdits() throws Exception {
        List<Integer> ids;
        Question firstQuestion;
        Integer previousAnswer;
        try (PdrRepository repository = new PdrRepository(context)) {
            ids = repository.getExamQuestionIds(TrainingCategory.B, new Random(90210));
            firstQuestion = repository.getQuestion(ids.get(0));
            previousAnswer = repository.getLatestAnswerPosition(ids.get(0));
        }
        assertNotNull(firstQuestion);
        PracticeSession expired = PracticeSession.exam(ids, "B", System.currentTimeMillis() - PracticeSession.EXAM_DURATION_MILLIS - 1000);
        assertTrue(preferences.edit().putString("session", expired.toJson()).commit());
        scenario = ActivityScenario.launch(MainActivity.class);
        waitForView(withId(R.id.result_status));
        onView(withId(R.id.result_status)).check(matches(withText(R.string.exam_failed)));
        onView(withId(R.id.result_score)).check(matches(withText(context.getString(R.string.result_score, 0, 20))));
        onView(withText(R.string.exam_timed_out)).check(matches(withText(R.string.exam_timed_out)));
        waitForView(withText(containsString(firstQuestion.text)));
        onView(withText(containsString(firstQuestion.text))).perform(scrollTo(), click());
        waitForView(withId(R.id.question_guidance));
        int correctPosition = 0;
        for (Answer answer : firstQuestion.answers) if (answer.correct) correctPosition = answer.position;
        assertTrue(correctPosition > 0);
        onView(withId(answerViewId(correctPosition))).check(matches(withText(containsString(context.getString(R.string.correct_choice)))));
        for (Answer answer : firstQuestion.answers) {
            onView(withId(answerViewId(answer.position))).check(matches(not(isClickable())));
        }
        PracticeSession completed = storedSession();
        assertTrue(completed.finished);
        assertEquals("timeout", completed.finishReason);
        assertEquals(0, completed.answeredCount());
        try (PdrRepository repository = new PdrRepository(context)) {
            assertEquals("Review must not record a fresh answer", previousAnswer,
                    repository.getLatestAnswerPosition(firstQuestion.id));
        }
    }

    private void launchHome() {
        scenario = ActivityScenario.launch(MainActivity.class);
        waitForView(withId(R.id.home_category));
    }

    private void startExamFromHome() {
        onView(withId(R.id.home_exam)).perform(scrollTo(), click());
        waitForDialogButton();
        onView(withId(android.R.id.button1)).perform(click());
        waitForView(withId(R.id.question_text));
        waitForView(withId(R.id.question_map));
    }

    private PracticeSession storedSession() {
        PracticeSession result = PracticeSession.fromJson(preferences.getString("session", ""));
        assertNotNull("Expected persisted exam session", result);
        return result;
    }

    private void assertCorrectnessHidden() {
        onView(withId(R.id.question_guidance)).check(doesNotExist());
        onView(withText(containsString(context.getString(R.string.correct_choice)))).check(doesNotExist());
        onView(withText(R.string.correct)).check(doesNotExist());
        onView(withId(R.id.exam_timer)).check(matches(withText(containsString("Іспит ·"))));
    }

    private void waitForSessionIndex(int expected) {
        onView(isRoot()).perform(waitForCondition("saved question index " + expected,
                root -> {
                    PracticeSession session = PracticeSession.fromJson(preferences.getString("session", ""));
                    return session != null && session.index == expected;
                }));
    }

    private static int answerViewId(int position) {
        int[] ids = {R.id.question_answer_1, R.id.question_answer_2, R.id.question_answer_3,
                R.id.question_answer_4, R.id.question_answer_5};
        return ids[position - 1];
    }

    private static String title(Topic topic) {
        return topic.title.replaceFirst("^[0-9]+(?:\\.[0-9]+)?\\.\\s+", "");
    }

    private static List<String> textLabels(View root) {
        List<String> labels = new ArrayList<>();
        if (root instanceof TextView) labels.add(((TextView) root).getText().toString());
        if (root instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) root;
            for (int i = 0; i < parent.getChildCount(); i++) labels.addAll(textLabels(parent.getChildAt(i)));
        }
        return labels;
    }

    private static void waitForView(Matcher<View> matcher) {
        onView(isRoot()).perform(waitForCondition("view " + matcher, root -> find(root, matcher)));
    }

    /** A dialog has a different root, so resolve that root again on each condition check. */
    private static void waitForDialogButton() {
        long deadline = SystemClock.uptimeMillis() + UI_TIMEOUT_MILLIS;
        do {
            try {
                onView(withId(android.R.id.button1)).check(matches(isDisplayed()));
                return;
            } catch (NoMatchingViewException notReady) {
                onView(isRoot()).perform(new ViewAction() {
                    @Override public Matcher<View> getConstraints() { return isRoot(); }
                    @Override public String getDescription() { return "Allow pending dialog creation"; }
                    @Override public void perform(UiController controller, View view) {
                        controller.loopMainThreadForAtLeast(25);
                    }
                });
            }
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("Timed out waiting for exam confirmation dialog");
    }

    private static boolean find(View root, Matcher<View> matcher) {
        if (matcher.matches(root)) return true;
        if (root instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) root;
            for (int i = 0; i < parent.getChildCount(); i++) if (find(parent.getChildAt(i), matcher)) return true;
        }
        return false;
    }

    private interface ViewCondition { boolean met(View root); }

    private static ViewAction waitForCondition(String description, ViewCondition condition) {
        return new ViewAction() {
            @Override public Matcher<View> getConstraints() { return isRoot(); }
            @Override public String getDescription() { return "Wait for " + description; }
            @Override public void perform(UiController controller, View root) {
                long deadline = SystemClock.uptimeMillis() + UI_TIMEOUT_MILLIS;
                do {
                    controller.loopMainThreadUntilIdle();
                    if (condition.met(root)) return;
                    controller.loopMainThreadForAtLeast(25);
                } while (SystemClock.uptimeMillis() < deadline);
                throw new AssertionError("Timed out waiting for " + description);
            }
        };
    }
}
