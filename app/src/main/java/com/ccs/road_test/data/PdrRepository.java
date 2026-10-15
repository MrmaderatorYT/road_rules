package com.ccs.road_test.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

/**
 * Offline question bank and personal progress. Construct and call from a worker thread.
 * The immutable bundled bank is versioned by its SHA-256; progress lives in a separate DB.
 */
public final class PdrRepository implements AutoCloseable {
    private static final String ASSET_NAME = "pdr.db";
    private static final Object INSTALL_LOCK = new Object();
    private static final Locale UKRAINIAN = Locale.forLanguageTag("uk-UA");
    private static final String QUESTION_COLUMNS =
            "id, topic_id, number, text, image_path, source_page";

    private final SQLiteDatabase questions;
    private final ProgressHelper progress;

    public PdrRepository(Context context) throws IOException {
        this(context, "pdr_progress.db");
    }

    // Allows instrumentation tests to use isolated progress without touching user data.
    PdrRepository(Context context, String progressDatabaseName) throws IOException {
        Context appContext = context.getApplicationContext();
        File installed = installQuestionBank(appContext);
        questions = SQLiteDatabase.openDatabase(installed.getAbsolutePath(), null,
                SQLiteDatabase.OPEN_READONLY);
        progress = new ProgressHelper(appContext, progressDatabaseName);
        try {
            progress.getWritableDatabase();
        } catch (RuntimeException failure) {
            questions.close();
            progress.close();
            throw failure;
        }
    }

    public synchronized List<Topic> getTopics() {
        return getTopics(TrainingCategory.ALL);
    }

    public synchronized List<Topic> getTopics(TrainingCategory category) {
        Objects.requireNonNull(category, "category");
        List<Topic> result = new ArrayList<>();
        try (Cursor cursor = questions.rawQuery(
                "SELECT t.id, t.title, COUNT(q.id) FROM topics t "
                        + "LEFT JOIN questions q ON q.topic_id = t.id "
                        + "GROUP BY t.id, t.title ORDER BY t.id", null)) {
            while (cursor.moveToNext()) {
                if (category.includesTopic(cursor.getInt(0))) {
                    result.add(new Topic(cursor.getInt(0), cursor.getString(1), cursor.getInt(2)));
                }
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Searches question text, ignoring Ukrainian letter case and typographic apostrophes.
     * Java normalization is intentional: bundled Android SQLite NOCASE only folds ASCII.
     * Offset counts matching questions, and ordering stays stable across page requests.
     */
    public synchronized List<Question> searchQuestions(String query, Integer topicId,
                                                        int limit, int offset) {
        return searchQuestions(query, topicId, limit, offset, TrainingCategory.ALL);
    }

    public synchronized List<Question> searchQuestions(String query, Integer topicId,
                                                        int limit, int offset,
                                                        TrainingCategory category) {
        Objects.requireNonNull(category, "category");
        if (limit < 0 || offset < 0) {
            throw new IllegalArgumentException("Limit and offset must be non-negative");
        }
        if (limit == 0) return Collections.emptyList();
        String needle = normalize(query == null ? "" : query.trim());
        String where = topicId == null ? "" : " WHERE topic_id = ?";
        String[] args = topicId == null ? null : new String[]{String.valueOf(topicId)};
        String sql = "SELECT " + QUESTION_COLUMNS + " FROM questions" + where
                + " ORDER BY topic_id, number, id";
        List<Question> result = new ArrayList<>();
        int skipped = 0;
        try (Cursor cursor = questions.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                if (!category.includesTopic(cursor.getInt(1))) continue;
                if (!needle.isEmpty() && !normalize(cursor.getString(3)).contains(needle)) continue;
                if (skipped++ < offset) continue;
                result.add(readQuestion(cursor));
                if (result.size() == limit) break;
            }
        }
        return Collections.unmodifiableList(result);
    }

    public synchronized Question getQuestion(int id) {
        try (Cursor cursor = questions.rawQuery("SELECT " + QUESTION_COLUMNS
                + " FROM questions WHERE id = ?", new String[]{String.valueOf(id)})) {
            return cursor.moveToFirst() ? readQuestion(cursor) : null;
        }
    }

    public synchronized List<Integer> getQuestionIds(Integer topicId) {
        return getQuestionIds(topicId, TrainingCategory.ALL);
    }

    public synchronized List<Integer> getQuestionIds(Integer topicId, TrainingCategory category) {
        Objects.requireNonNull(category, "category");
        String where = topicId == null ? "" : " WHERE topic_id = ?";
        String[] args = topicId == null ? null : new String[]{String.valueOf(topicId)};
        List<Integer> result = new ArrayList<>();
        try (Cursor cursor = questions.rawQuery("SELECT id, topic_id FROM questions" + where
                + " ORDER BY topic_id, number, id", args)) {
            while (cursor.moveToNext()) {
                if (category.includesTopic(cursor.getInt(1))) result.add(cursor.getInt(0));
            }
        }
        return Collections.unmodifiableList(result);
    }

    /** Builds a unique 20-question training ticket in the published 10/4/4/2 proportions. */
    public synchronized List<Integer> getExamQuestionIds(TrainingCategory category, Random random) {
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(random, "random");
        if (category == TrainingCategory.ALL) {
            throw new IllegalArgumentException("Choose a licence category before starting an exam");
        }
        Map<String, List<Integer>> groups = new LinkedHashMap<>();
        groups.put("rules", new ArrayList<>());
        groups.put("safety", new ArrayList<>());
        groups.put("vehicle", new ArrayList<>());
        groups.put("first_aid", new ArrayList<>());
        try (Cursor cursor = questions.rawQuery(
                "SELECT id, topic_id FROM questions ORDER BY id", null)) {
            while (cursor.moveToNext()) {
                int topicId = cursor.getInt(1);
                if (!category.includesTopic(topicId)) continue;
                String group = TrainingCategory.examGroup(topicId);
                List<Integer> bucket = groups.get(group);
                if (bucket == null) throw new IllegalStateException("Unknown exam group: " + group);
                bucket.add(cursor.getInt(0));
            }
        }
        int[] required = {10, 4, 4, 2};
        List<Integer> result = new ArrayList<>(20);
        int index = 0;
        for (Map.Entry<String, List<Integer>> entry : groups.entrySet()) {
            List<Integer> bucket = entry.getValue();
            int needed = required[index++];
            if (bucket.size() < needed) {
                throw new IllegalStateException("Not enough questions in exam group " + entry.getKey());
            }
            Collections.shuffle(bucket, random);
            result.addAll(bucket.subList(0, needed));
        }
        Collections.shuffle(result, random);
        return Collections.unmodifiableList(result);
    }

    public synchronized Map<String, String> getMetadata() {
        Map<String, String> result = new LinkedHashMap<>();
        try (Cursor cursor = questions.rawQuery("SELECT key, value FROM metadata ORDER BY key", null)) {
            while (cursor.moveToNext()) result.put(cursor.getString(0), cursor.getString(1));
        }
        return Collections.unmodifiableMap(result);
    }

    public synchronized int getQuestionCount() {
        return count(questions, "SELECT COUNT(*) FROM questions");
    }

    public synchronized List<Integer> getFavoriteIds() {
        return getFavoriteIds(TrainingCategory.ALL);
    }

    public synchronized List<Integer> getFavoriteIds(TrainingCategory category) {
        return availableIds(readIds(progress.getReadableDatabase(),
                "SELECT question_id FROM favorites ORDER BY saved_at DESC, question_id", null), category);
    }

    public synchronized boolean isFavorite(int questionId) {
        try (Cursor cursor = progress.getReadableDatabase().rawQuery(
                "SELECT 1 FROM favorites WHERE question_id = ?",
                new String[]{String.valueOf(questionId)})) {
            return cursor.moveToFirst();
        }
    }

    /** Returns the new favorite state. */
    public synchronized boolean toggleFavorite(int questionId) {
        requireQuestion(questionId);
        SQLiteDatabase db = progress.getWritableDatabase();
        db.beginTransaction();
        try {
            boolean favorite = !isFavorite(questionId);
            if (favorite) {
                ContentValues values = new ContentValues();
                values.put("question_id", questionId);
                values.put("saved_at", System.currentTimeMillis());
                db.insertOrThrow("favorites", null, values);
            } else {
                db.delete("favorites", "question_id = ?", new String[]{String.valueOf(questionId)});
            }
            db.setTransactionSuccessful();
            return favorite;
        } finally {
            db.endTransaction();
        }
    }

    /** Stores the latest answer for a question and returns whether it was correct. */
    public synchronized boolean recordAnswer(int questionId, int answerPosition) {
        return recordAnswer(questionId, answerPosition, System.currentTimeMillis());
    }

    // A clock parameter keeps review scheduling and database tests deterministic.
    synchronized boolean recordAnswer(int questionId, int answerPosition, long now) {
        boolean correct;
        try (Cursor cursor = questions.rawQuery(
                "SELECT is_correct FROM answers WHERE question_id = ? AND position = ?",
                new String[]{String.valueOf(questionId), String.valueOf(answerPosition)})) {
            if (!cursor.moveToFirst()) {
                throw new IllegalArgumentException("Unknown question or answer position");
            }
            correct = cursor.getInt(0) == 1;
        }
        SQLiteDatabase db = progress.getWritableDatabase();
        db.beginTransaction();
        try {
            int priorStreak = 0;
            int wrongCount = 0;
            try (Cursor cursor = db.rawQuery(
                    "SELECT correct_streak, wrong_count FROM attempts WHERE question_id = ?",
                    new String[]{String.valueOf(questionId)})) {
                if (cursor.moveToFirst()) {
                    priorStreak = cursor.getInt(0);
                    wrongCount = cursor.getInt(1);
                }
            }
            ReviewSchedule.Result schedule = ReviewSchedule.plan(correct, priorStreak, now);
            ContentValues values = new ContentValues();
            values.put("question_id", questionId);
            values.put("answer_position", answerPosition);
            values.put("is_correct", correct ? 1 : 0);
            values.put("answered_at", now);
            values.put("correct_streak", schedule.streak);
            values.put("wrong_count", correct ? wrongCount : Math.min((long) wrongCount + 1, Integer.MAX_VALUE));
            values.put("review_due_at", schedule.dueAt);
            long rowId = db.insertWithOnConflict("attempts", null, values, SQLiteDatabase.CONFLICT_REPLACE);
            if (rowId == -1) throw new SQLiteException("Cannot save answer progress");
            db.setTransactionSuccessful();
            return correct;
        } finally {
            db.endTransaction();
        }
    }

    /** Returns the most recently stored choice, or null for an unanswered question. */
    public synchronized Integer getLatestAnswerPosition(int questionId) {
        try (Cursor cursor = progress.getReadableDatabase().rawQuery(
                "SELECT answer_position FROM attempts WHERE question_id = ?",
                new String[]{String.valueOf(questionId)})) {
            return cursor.moveToFirst() ? cursor.getInt(0) : null;
        }
    }

    /** Atomically stores a completed exam once, including after process-death recovery. */
    public synchronized boolean recordExamAnswers(String sessionId, List<Integer> questionIds,
                                                   int[] selected) {
        if (sessionId == null || sessionId.trim().isEmpty()) {
            throw new IllegalArgumentException("Exam session ID is required");
        }
        Objects.requireNonNull(questionIds, "questionIds");
        Objects.requireNonNull(selected, "selected");
        if (questionIds.size() != selected.length || questionIds.isEmpty()
                || new HashSet<>(questionIds).size() != questionIds.size()) {
            throw new IllegalArgumentException("Exam questions and choices must match and be unique");
        }
        SQLiteDatabase db = progress.getWritableDatabase();
        db.beginTransaction();
        try {
            try (Cursor cursor = db.rawQuery("SELECT 1 FROM completed_sessions WHERE session_id = ?",
                    new String[]{sessionId})) {
                if (cursor.moveToFirst()) {
                    db.setTransactionSuccessful();
                    return false;
                }
            }
            // Validate even unanswered IDs, so malformed restored sessions never leave a marker.
            for (int i = 0; i < selected.length; i++) {
                Integer id = questionIds.get(i);
                if (id == null) throw new IllegalArgumentException("Question ID is required");
                requireQuestion(id);
                if (selected[i] != 0) {
                    try (Cursor cursor = questions.rawQuery(
                            "SELECT 1 FROM answers WHERE question_id = ? AND position = ?",
                            new String[]{String.valueOf(id), String.valueOf(selected[i])})) {
                        if (!cursor.moveToFirst()) throw new IllegalArgumentException("Unknown answer position");
                    }
                }
            }
            long now = System.currentTimeMillis();
            for (int i = 0; i < selected.length; i++) {
                if (selected[i] != 0) recordAnswer(questionIds.get(i), selected[i], now);
            }
            ContentValues marker = new ContentValues();
            marker.put("session_id", sessionId);
            marker.put("recorded_at", now);
            db.insertOrThrow("completed_sessions", null, marker);
            db.setTransactionSuccessful();
            return true;
        } finally {
            db.endTransaction();
        }
    }

    public synchronized List<Integer> getMistakeIds() {
        return getMistakeIds(TrainingCategory.ALL);
    }

    public synchronized List<Integer> getMistakeIds(TrainingCategory category) {
        return availableIds(readIds(progress.getReadableDatabase(),
                "SELECT question_id FROM attempts WHERE is_correct = 0 "
                        + "ORDER BY answered_at DESC, question_id", null), category);
    }

    /** Only answered questions are scheduled; new questions remain available in topic training. */
    public synchronized List<Integer> getDueQuestionIds(TrainingCategory category, int limit, long now) {
        Objects.requireNonNull(category, "category");
        if (limit < 0) throw new IllegalArgumentException("Limit must be non-negative");
        if (limit == 0) return Collections.emptyList();
        List<Integer> due = availableIds(readIds(progress.getReadableDatabase(),
                "SELECT question_id FROM attempts WHERE review_due_at <= ? "
                        + "ORDER BY review_due_at, wrong_count DESC, question_id",
                new String[]{String.valueOf(now)}), category);
        return Collections.unmodifiableList(new ArrayList<>(due.subList(0, Math.min(limit, due.size()))));
    }

    public synchronized int getDueCount(TrainingCategory category, long now) {
        return getDueQuestionIds(category, Integer.MAX_VALUE, now).size();
    }

    public synchronized List<TopicProgress> getTopicProgress(TrainingCategory category) {
        Objects.requireNonNull(category, "category");
        Map<Integer, Integer> questionTopics = questionTopics(category);
        Map<Integer, int[]> totals = new LinkedHashMap<>();
        for (Topic topic : getTopics(category)) totals.put(topic.id, new int[]{topic.count, 0, 0, 0, 0});
        long now = System.currentTimeMillis();
        try (Cursor cursor = progress.getReadableDatabase().rawQuery(
                "SELECT question_id, is_correct, review_due_at FROM attempts", null)) {
            while (cursor.moveToNext()) {
                Integer topicId = questionTopics.get(cursor.getInt(0));
                if (topicId == null) continue;
                int[] counts = totals.get(topicId);
                counts[1]++;
                if (cursor.getInt(1) == 1) counts[2]++;
                else counts[3]++;
                if (cursor.getLong(2) <= now) counts[4]++;
            }
        }
        List<TopicProgress> result = new ArrayList<>();
        for (Map.Entry<Integer, int[]> entry : totals.entrySet()) {
            int[] counts = entry.getValue();
            result.add(new TopicProgress(entry.getKey(), counts[0], counts[1], counts[2], counts[3], counts[4]));
        }
        return Collections.unmodifiableList(result);
    }

    public synchronized Stats getStats() {
        return getStats(TrainingCategory.ALL);
    }

    public synchronized Stats getStats(TrainingCategory category) {
        int attempted = 0;
        int correct = 0;
        Set<Integer> available = new HashSet<>(getQuestionIds(null, category));
        try (Cursor cursor = progress.getReadableDatabase().rawQuery(
                "SELECT question_id, is_correct FROM attempts", null)) {
            while (cursor.moveToNext()) {
                if (available.contains(cursor.getInt(0))) {
                    attempted++;
                    if (cursor.getInt(1) == 1) correct++;
                }
            }
        }
        return new Stats(attempted, correct, getFavoriteIds(category).size(), attempted - correct,
                getDueCount(category, System.currentTimeMillis()));
    }

    @Override
    public synchronized void close() {
        progress.close();
        questions.close();
    }

    public static final class Stats {
        public final int attempted;
        public final int correct;
        public final int favorites;
        public final int mistakes;
        public final int due;

        public Stats(int attempted, int correct, int favorites, int mistakes) {
            this(attempted, correct, favorites, mistakes, 0);
        }

        public Stats(int attempted, int correct, int favorites, int mistakes, int due) {
            this.attempted = attempted;
            this.correct = correct;
            this.favorites = favorites;
            this.mistakes = mistakes;
            this.due = due;
        }

        public int getAttempted() { return attempted; }
        public int getCorrect() { return correct; }
        public int getFavorites() { return favorites; }
        public int getMistakes() { return mistakes; }
        public int getDue() { return due; }
    }

    private Question readQuestion(Cursor cursor) {
        int id = cursor.getInt(0);
        List<Answer> answers = new ArrayList<>();
        try (Cursor answerCursor = questions.rawQuery(
                "SELECT position, text, is_correct FROM answers WHERE question_id = ? ORDER BY position",
                new String[]{String.valueOf(id)})) {
            while (answerCursor.moveToNext()) {
                answers.add(new Answer(answerCursor.getInt(0), answerCursor.getString(1),
                        answerCursor.getInt(2) == 1));
            }
        }
        return new Question(id, cursor.getInt(1), cursor.getInt(2), cursor.getString(3),
                cursor.isNull(4) ? null : cursor.getString(4), cursor.getInt(5), answers);
    }

    private void requireQuestion(int questionId) {
        try (Cursor cursor = questions.rawQuery("SELECT 1 FROM questions WHERE id = ?",
                new String[]{String.valueOf(questionId)})) {
            if (!cursor.moveToFirst()) throw new IllegalArgumentException("Unknown question ID");
        }
    }

    private List<Integer> availableIds(List<Integer> ids, TrainingCategory category) {
        Set<Integer> available = new HashSet<>(getQuestionIds(null, category));
        List<Integer> result = new ArrayList<>();
        for (Integer id : ids) if (available.contains(id)) result.add(id);
        return Collections.unmodifiableList(result);
    }

    private Map<Integer, Integer> questionTopics(TrainingCategory category) {
        Map<Integer, Integer> result = new LinkedHashMap<>();
        try (Cursor cursor = questions.rawQuery("SELECT id, topic_id FROM questions", null)) {
            while (cursor.moveToNext()) {
                int topicId = cursor.getInt(1);
                if (category.includesTopic(topicId)) result.put(cursor.getInt(0), topicId);
            }
        }
        return result;
    }

    private static List<Integer> readIds(SQLiteDatabase db, String sql, String[] args) {
        List<Integer> result = new ArrayList<>();
        try (Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) result.add(cursor.getInt(0));
        }
        return Collections.unmodifiableList(result);
    }

    private static int count(SQLiteDatabase db, String sql) {
        try (Cursor cursor = db.rawQuery(sql, null)) {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        }
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).toLowerCase(UKRAINIAN)
                .replace('\u2019', '\'').replace('\u2018', '\'').replace('\u02bc', '\'');
    }

    private static File installQuestionBank(Context context) throws IOException {
        synchronized (INSTALL_LOCK) {
            File directory = new File(context.getNoBackupFilesDir(), "question_banks");
            if (!directory.isDirectory() && !directory.mkdirs()) {
                throw new IOException("Cannot create question database directory");
            }
            String hash = assetSha256(context);
            File installed = new File(directory, "pdr-" + hash + ".db");
            if (installed.isFile() && validQuestionBank(installed)) return installed;
            if (installed.exists() && !installed.delete()) {
                throw new IOException("Cannot replace damaged question database");
            }
            File temporary = File.createTempFile("pdr-install-", ".tmp", directory);
            try {
                try (InputStream input = context.getAssets().open(ASSET_NAME);
                     FileOutputStream output = new FileOutputStream(temporary)) {
                    byte[] buffer = new byte[32768];
                    int read;
                    while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
                    output.getFD().sync();
                }
                if (!validQuestionBank(temporary)) {
                    throw new IOException("Bundled question database failed integrity validation");
                }
                if (!temporary.renameTo(installed)) {
                    throw new IOException("Cannot install question database atomically");
                }
            } finally {
                if (temporary.exists()) temporary.delete();
            }
            return installed;
        }
    }

    private static String assetSha256(Context context) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = context.getAssets().open(ASSET_NAME)) {
                byte[] buffer = new byte[32768];
                int read;
                while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
            }
            StringBuilder hex = new StringBuilder(64);
            for (byte value : digest.digest()) {
                hex.append(Character.forDigit((value >>> 4) & 15, 16));
                hex.append(Character.forDigit(value & 15, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IOException("SHA-256 is unavailable", impossible);
        }
    }

    private static boolean validQuestionBank(File file) {
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null,
                SQLiteDatabase.OPEN_READONLY)) {
            try (Cursor check = db.rawQuery("PRAGMA quick_check", null)) {
                if (!check.moveToFirst() || !"ok".equals(check.getString(0))) return false;
            }
            return count(db, "SELECT COUNT(*) FROM questions") > 0;
        } catch (RuntimeException failure) {
            return false;
        }
    }

    private static final class ProgressHelper extends SQLiteOpenHelper {
        ProgressHelper(Context context, String name) {
            super(context, name, null, 2);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE favorites (question_id INTEGER PRIMARY KEY, saved_at INTEGER NOT NULL)");
            db.execSQL("CREATE TABLE attempts (question_id INTEGER PRIMARY KEY, "
                    + "answer_position INTEGER NOT NULL, is_correct INTEGER NOT NULL CHECK(is_correct IN (0, 1)), "
                    + "answered_at INTEGER NOT NULL, wrong_count INTEGER NOT NULL DEFAULT 0, "
                    + "correct_streak INTEGER NOT NULL DEFAULT 0, review_due_at INTEGER NOT NULL DEFAULT 0)");
            db.execSQL("CREATE INDEX attempts_review_due ON attempts(review_due_at)");
            createCompletedSessions(db);
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            if (oldVersion < 2) {
                db.execSQL("ALTER TABLE attempts ADD COLUMN wrong_count INTEGER NOT NULL DEFAULT 0");
                db.execSQL("ALTER TABLE attempts ADD COLUMN correct_streak INTEGER NOT NULL DEFAULT 0");
                db.execSQL("ALTER TABLE attempts ADD COLUMN review_due_at INTEGER NOT NULL DEFAULT 0");
                db.execSQL("UPDATE attempts SET wrong_count = CASE WHEN is_correct = 0 THEN 1 ELSE 0 END, "
                        + "correct_streak = CASE WHEN is_correct = 1 THEN 1 ELSE 0 END, "
                        + "review_due_at = CASE WHEN is_correct = 1 THEN answered_at + "
                        + ReviewSchedule.DAY_MILLIS + " ELSE 0 END");
                db.execSQL("CREATE INDEX attempts_review_due ON attempts(review_due_at)");
                createCompletedSessions(db);
            }
        }

        private static void createCompletedSessions(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE completed_sessions (session_id TEXT PRIMARY KEY NOT NULL, "
                    + "recorded_at INTEGER NOT NULL)");
        }
    }
}
