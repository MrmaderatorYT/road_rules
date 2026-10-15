package com.ccs.road_test.data;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Map;
import java.util.HashMap;
import java.util.Random;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class PdrRepositoryTest {
    private Context context;
    private String progressName;
    private PdrRepository repository;

    @Before
    public void openIsolatedProgress() throws Exception {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        progressName = "pdr_test_" + java.util.UUID.randomUUID() + ".db";
        repository = new PdrRepository(context, progressName);
    }

    @After
    public void removeOnlyTestProgress() {
        if (repository != null) repository.close();
        context.deleteDatabase(progressName);
    }

    @Test
    public void everyQuestionHasValidChoicesAndAvailableIllustration() throws Exception {
        List<Integer> ids = repository.getQuestionIds(null);
        assertFalse("The bundled database must contain questions", ids.isEmpty());
        assertEquals(ids.size(), new HashSet<>(ids).size());
        assertEquals(ids.size(), repository.getQuestionCount());
        Set<Integer> topicIds = new HashSet<>();
        int topicTotal = 0;
        for (Topic topic : repository.getTopics()) {
            topicIds.add(topic.id);
            assertFalse(topic.title.trim().isEmpty());
            assertEquals(topic.count, repository.getQuestionIds(topic.id).size());
            topicTotal += topic.count;
        }
        assertEquals(ids.size(), topicTotal);
        for (int id : ids) {
            Question question = repository.getQuestion(id);
            assertNotNull(question);
            assertTrue("Unknown topic for " + id, topicIds.contains(question.topicId));
            assertFalse("Missing question text: " + id, question.text.trim().isEmpty());
            assertTrue("Missing choices: " + id, question.answers.size() >= 2);
            assertTrue("Missing source page: " + id, question.sourcePage > 0);
            Set<Integer> positions = new HashSet<>();
            int correct = 0;
            for (Answer answer : question.answers) {
                assertTrue("Duplicate answer position: " + id, positions.add(answer.position));
                assertFalse("Empty answer: " + id, answer.text.trim().isEmpty());
                if (answer.correct) correct++;
            }
            assertEquals("Question must have exactly one correct choice: " + id, 1, correct);
            if (question.imagePath != null) {
                try (InputStream image = context.getAssets().open(question.imagePath)) {
                    assertTrue("Empty illustration: " + id, image.read() >= 0);
                }
            }
        }
        assertFalse(repository.getMetadata().isEmpty());
    }

    @Test
    public void ukrainianSearchIsCaseInsensitiveAndPaginated() {
        String query = "водій";
        List<Question> lowercase = repository.searchQuestions(query, null, 100000, 0);
        List<Question> uppercase = repository.searchQuestions(query.toUpperCase(Locale.forLanguageTag("uk")),
                null, 100000, 0);
        assertFalse("Expected Ukrainian question text to match", lowercase.isEmpty());
        assertEquals(ids(lowercase), ids(uppercase));
        int pageSize = Math.min(3, lowercase.size());
        assertEquals(ids(lowercase.subList(0, pageSize)),
                ids(repository.searchQuestions(query, null, pageSize, 0)));
        assertTrue(repository.searchQuestions(query, null, 3, lowercase.size()).isEmpty());
        if (lowercase.size() > pageSize) {
            assertEquals(lowercase.get(pageSize).id,
                    repository.searchQuestions(query, null, 1, pageSize).get(0).id);
        }
        Topic topic = repository.getTopics().get(0);
        for (Question question : repository.searchQuestions("", topic.id, 100000, 0)) {
            assertEquals(topic.id, question.topicId);
        }
    }

    @Test
    public void latestAnswerUpdatesMistakesAndSurvivesReopen() throws Exception {
        Question question = repository.getQuestion(repository.getQuestionIds(null).get(0));
        Answer wrong = null;
        Answer right = null;
        for (Answer answer : question.answers) {
            if (answer.correct) right = answer;
            else wrong = answer;
        }
        assertNotNull(wrong);
        assertNotNull(right);
        assertFalse(repository.recordAnswer(question.id, wrong.position));
        assertEquals(1, repository.getStats().attempted);
        assertEquals(0, repository.getStats().correct);
        assertEquals(1, repository.getStats().mistakes);
        assertEquals(java.util.Collections.singletonList(question.id), repository.getMistakeIds());
        assertTrue(repository.toggleFavorite(question.id));
        assertTrue(repository.isFavorite(question.id));

        repository.close();
        repository = new PdrRepository(context, progressName);
        assertTrue(repository.isFavorite(question.id));
        assertEquals(1, repository.getStats().mistakes);
        assertTrue(repository.recordAnswer(question.id, right.position));
        assertEquals(1, repository.getStats().attempted);
        assertEquals(1, repository.getStats().correct);
        assertEquals(0, repository.getStats().mistakes);
        assertEquals(1, repository.getStats().favorites);
        assertTrue(repository.getMistakeIds().isEmpty());
        assertFalse(repository.toggleFavorite(question.id));
        assertEquals(0, repository.getStats().favorites);
    }

    @Test
    public void invalidAnswerDoesNotWriteProgress() {
        Question question = repository.getQuestion(repository.getQuestionIds(null).get(0));
        try {
            repository.recordAnswer(question.id, -1);
            fail("Unknown answer position must be rejected");
        } catch (IllegalArgumentException expected) {
            assertEquals(0, repository.getStats().attempted);
        }
        try {
            repository.toggleFavorite(-1);
            fail("Unknown question must be rejected");
        } catch (IllegalArgumentException expected) {
            assertEquals(0, repository.getStats().favorites);
        }
    }

    @Test
    public void rejectedInsertIsReportedAsFailure() {
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(
                context.getDatabasePath(progressName).getAbsolutePath(), null,
                SQLiteDatabase.OPEN_READWRITE)) {
            db.execSQL("CREATE TRIGGER reject_attempt BEFORE INSERT ON attempts "
                    + "BEGIN SELECT RAISE(IGNORE); END");
        }
        Question question = repository.getQuestion(repository.getQuestionIds(null).get(0));
        try {
            repository.recordAnswer(question.id, question.answers.get(0).position);
            fail("An unwritten answer must never be reported as saved");
        } catch (SQLiteException expected) {
            assertEquals(0, repository.getStats().attempted);
        }
    }

    @Test
    public void categoryFiltersSearchTopicsFavoritesMistakesAndStatistics() {
        int commonId = repository.getQuestionIds(1).get(0);
        int bikeId = repository.getQuestionIds(42).get(0);
        int carId = repository.getQuestionIds(46).get(0);
        repository.recordAnswer(commonId, wrongPosition(commonId));
        repository.recordAnswer(bikeId, wrongPosition(bikeId));
        repository.recordAnswer(carId, correctPosition(carId));
        repository.toggleFavorite(bikeId);
        repository.toggleFavorite(carId);
        Set<Integer> carQuestions = new HashSet<>(repository.getQuestionIds(null, TrainingCategory.B));
        assertTrue(carQuestions.contains(commonId));
        assertTrue(carQuestions.contains(carId));
        assertFalse(carQuestions.contains(bikeId));
        assertTrue(repository.getQuestionIds(42, TrainingCategory.B).isEmpty());
        assertTrue(repository.searchQuestions("", 42, 20, 0, TrainingCategory.B).isEmpty());
        for (Question question : repository.searchQuestions("", null, 100000, 0, TrainingCategory.B)) {
            assertTrue(TrainingCategory.B.includesTopic(question.topicId));
        }
        for (Topic topic : repository.getTopics(TrainingCategory.B)) {
            assertTrue(TrainingCategory.B.includesTopic(topic.id));
        }
        assertEquals(java.util.Collections.singletonList(carId), repository.getFavoriteIds(TrainingCategory.B));
        assertEquals(java.util.Collections.singletonList(commonId), repository.getMistakeIds(TrainingCategory.B));
        PdrRepository.Stats stats = repository.getStats(TrainingCategory.B);
        assertEquals(2, stats.attempted);
        assertEquals(1, stats.correct);
        assertEquals(1, stats.mistakes);
        assertEquals(1, stats.favorites);
        int attempted = 0;
        int correct = 0;
        int mistakes = 0;
        int total = 0;
        for (TopicProgress topic : repository.getTopicProgress(TrainingCategory.B)) {
            attempted += topic.attempted;
            correct += topic.correct;
            mistakes += topic.mistakes;
            total += topic.total;
            assertTrue(TrainingCategory.B.includesTopic(topic.topicId));
        }
        assertEquals(2, attempted);
        assertEquals(1, correct);
        assertEquals(1, mistakes);
        assertEquals(carQuestions.size(), total);
    }

    @Test
    public void reviewsTrackDueBoundariesFailuresAndCorrectStreaks() {
        int id = repository.getQuestionIds(46).get(0);
        int excludedId = repository.getQuestionIds(42).get(0);
        long now = 1000L;
        assertNull(repository.getLatestAnswerPosition(id));
        assertTrue(repository.getDueQuestionIds(TrainingCategory.B, 20, Long.MAX_VALUE).isEmpty());
        repository.recordAnswer(id, wrongPosition(id), now);
        repository.recordAnswer(excludedId, wrongPosition(excludedId), now);
        long firstDue = now + 10L * ReviewSchedule.MINUTE_MILLIS;
        assertEquals(0, repository.getDueCount(TrainingCategory.B, firstDue - 1));
        assertEquals(1, repository.getDueCount(TrainingCategory.B, firstDue));
        assertEquals(java.util.Collections.singletonList(id),
                repository.getDueQuestionIds(TrainingCategory.B, 1, firstDue));
        assertTrue(repository.getDueQuestionIds(TrainingCategory.B, 0, firstDue).isEmpty());
        assertEquals(Integer.valueOf(wrongPosition(id)), repository.getLatestAnswerPosition(id));
        repository.recordAnswer(id, correctPosition(id), firstDue);
        assertEquals(0, repository.getDueCount(TrainingCategory.B, firstDue));
        assertEquals(1, repository.getDueCount(TrainingCategory.B, firstDue + ReviewSchedule.DAY_MILLIS));
        repository.recordAnswer(id, correctPosition(id), firstDue + 1);
        try (SQLiteDatabase db = openProgress(); Cursor cursor = db.rawQuery(
                "SELECT wrong_count, correct_streak, review_due_at FROM attempts WHERE question_id = ?",
                new String[]{String.valueOf(id)})) {
            assertTrue(cursor.moveToFirst());
            assertEquals(1, cursor.getInt(0));
            assertEquals(2, cursor.getInt(1));
            assertEquals(firstDue + 1 + 3L * ReviewSchedule.DAY_MILLIS, cursor.getLong(2));
        }
        repository.recordAnswer(id, wrongPosition(id), firstDue + 2);
        try (SQLiteDatabase db = openProgress(); Cursor cursor = db.rawQuery(
                "SELECT wrong_count, correct_streak FROM attempts WHERE question_id = ?",
                new String[]{String.valueOf(id)})) {
            assertTrue(cursor.moveToFirst());
            assertEquals(2, cursor.getInt(0));
            assertEquals(0, cursor.getInt(1));
        }
        int dueTotal = 0;
        for (TopicProgress topic : repository.getTopicProgress(TrainingCategory.B)) dueTotal += topic.due;
        assertEquals(1, dueTotal);
    }

    @Test
    public void legacyProgressMigrationPreservesAnswersAndFavorites() throws Exception {
        int wrongId = repository.getQuestionIds(1).get(0);
        int correctId = repository.getQuestionIds(1).get(1);
        int wrongChoice = wrongPosition(wrongId);
        int correctChoice = correctPosition(correctId);
        repository.close();
        repository = null;
        context.deleteDatabase(progressName);
        long answered = 123_456L;
        try (SQLiteDatabase legacy = context.openOrCreateDatabase(progressName, Context.MODE_PRIVATE, null)) {
            legacy.execSQL("CREATE TABLE favorites (question_id INTEGER PRIMARY KEY, saved_at INTEGER NOT NULL)");
            legacy.execSQL("CREATE TABLE attempts (question_id INTEGER PRIMARY KEY, "
                    + "answer_position INTEGER NOT NULL, is_correct INTEGER NOT NULL CHECK(is_correct IN (0, 1)), "
                    + "answered_at INTEGER NOT NULL)");
            legacy.execSQL("INSERT INTO attempts VALUES (?, ?, 0, ?)", new Object[]{wrongId, wrongChoice, answered});
            legacy.execSQL("INSERT INTO attempts VALUES (?, ?, 1, ?)", new Object[]{correctId, correctChoice, answered});
            legacy.execSQL("INSERT INTO favorites VALUES (?, ?)", new Object[]{wrongId, answered});
            legacy.setVersion(1);
        }
        repository = new PdrRepository(context, progressName);
        assertTrue(repository.isFavorite(wrongId));
        assertEquals(Integer.valueOf(wrongChoice), repository.getLatestAnswerPosition(wrongId));
        assertEquals(Integer.valueOf(correctChoice), repository.getLatestAnswerPosition(correctId));
        assertEquals(2, repository.getStats().attempted);
        assertEquals(1, repository.getStats().mistakes);
        assertEquals(java.util.Collections.singletonList(wrongId),
                repository.getDueQuestionIds(TrainingCategory.ALL, 20, answered));
        assertEquals(2, repository.getDueCount(TrainingCategory.ALL, answered + ReviewSchedule.DAY_MILLIS));
        try (SQLiteDatabase db = openProgress(); Cursor cursor = db.rawQuery(
                "SELECT correct_streak, wrong_count FROM attempts WHERE question_id = ?",
                new String[]{String.valueOf(wrongId)})) {
            assertEquals(2, db.getVersion());
            assertTrue(cursor.moveToFirst());
            assertEquals(0, cursor.getInt(0));
            assertEquals(1, cursor.getInt(1));
        }
        repository.close();
        repository = new PdrRepository(context, progressName);
        assertEquals(2, repository.getStats().attempted);
        assertTrue(repository.isFavorite(wrongId));
    }

    @Test
    public void everyCategoryExamHasUniqueQuestionsInRequiredProportions() {
        for (TrainingCategory category : TrainingCategory.values()) {
            if (category == TrainingCategory.ALL) continue;
            List<Integer> ticket = repository.getExamQuestionIds(category, new Random(12345));
            assertEquals(20, ticket.size());
            assertEquals(20, new HashSet<>(ticket).size());
            Map<String, Integer> groups = new HashMap<>();
            for (int id : ticket) {
                Question question = repository.getQuestion(id);
                assertTrue(category.includesTopic(question.topicId));
                String group = TrainingCategory.examGroup(question.topicId);
                groups.put(group, groups.getOrDefault(group, 0) + 1);
            }
            assertEquals(Integer.valueOf(10), groups.get("rules"));
            assertEquals(Integer.valueOf(4), groups.get("safety"));
            assertEquals(Integer.valueOf(4), groups.get("vehicle"));
            assertEquals(Integer.valueOf(2), groups.get("first_aid"));
            assertEquals(ticket, repository.getExamQuestionIds(category, new Random(12345)));
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void examRequiresSpecificCategory() {
        repository.getExamQuestionIds(TrainingCategory.ALL, new Random(1));
    }

    @Test
    public void completedExamIsRecordedOnlyOnceAcrossReopen() throws Exception {
        List<Integer> ids = repository.getQuestionIds(1).subList(0, 3);
        int[] selected = {wrongPosition(ids.get(0)), correctPosition(ids.get(1)), 0};
        assertTrue(repository.recordExamAnswers("finished-exam", ids, selected));
        assertEquals(2, repository.getStats().attempted);
        assertEquals(1, repository.getStats().mistakes);
        assertNull(repository.getLatestAnswerPosition(ids.get(2)));
        repository.close();
        repository = new PdrRepository(context, progressName);
        assertFalse(repository.recordExamAnswers("finished-exam", ids, selected));
        try (SQLiteDatabase db = openProgress(); Cursor cursor = db.rawQuery(
                "SELECT wrong_count FROM attempts WHERE question_id = ?",
                new String[]{String.valueOf(ids.get(0))})) {
            assertTrue(cursor.moveToFirst());
            assertEquals(1, cursor.getInt(0));
        }
    }

    @Test
    public void examFailureRollsBackEarlierAnswersAndCanBeRetried() {
        List<Integer> ids = repository.getQuestionIds(1).subList(0, 2);
        int[] selected = {wrongPosition(ids.get(0)), wrongPosition(ids.get(1))};
        try (SQLiteDatabase db = openProgress()) {
            db.execSQL("CREATE TRIGGER reject_second BEFORE INSERT ON attempts WHEN NEW.question_id = "
                    + ids.get(1) + " BEGIN SELECT RAISE(IGNORE); END");
        }
        try {
            repository.recordExamAnswers("retry-exam", ids, selected);
            fail("Rejected batch must report failure");
        } catch (SQLiteException expected) {
            assertEquals(0, repository.getStats().attempted);
        }
        try (SQLiteDatabase db = openProgress()) {
            db.execSQL("DROP TRIGGER reject_second");
        }
        assertTrue(repository.recordExamAnswers("retry-exam", ids, selected));
        assertEquals(2, repository.getStats().attempted);
    }

    private int wrongPosition(int questionId) {
        for (Answer answer : repository.getQuestion(questionId).answers) if (!answer.correct) return answer.position;
        throw new AssertionError("Missing incorrect answer");
    }

    private int correctPosition(int questionId) {
        for (Answer answer : repository.getQuestion(questionId).answers) if (answer.correct) return answer.position;
        throw new AssertionError("Missing correct answer");
    }

    private SQLiteDatabase openProgress() {
        return SQLiteDatabase.openDatabase(context.getDatabasePath(progressName).getAbsolutePath(),
                null, SQLiteDatabase.OPEN_READWRITE);
    }

    private static List<Integer> ids(List<Question> questions) {
        List<Integer> result = new ArrayList<>();
        for (Question question : questions) result.add(question.id);
        return result;
    }
}
