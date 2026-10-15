package com.ccs.road_test.practice;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Question order and answers survive rotations and process death. */
public final class PracticeSession {
    public static final long EXAM_DURATION_MILLIS = 20L * 60L * 1000L;
    private static final int MAX_QUESTIONS = 10000;
    private static final int JSON_VERSION = 2;

    public final List<Integer> ids;
    public final int[] selected;
    public int index;
    public boolean finished;
    public boolean exam;
    public String categoryCode = "ALL";
    public long deadlineEpochMillis;
    public String finishReason = "";
    public String sessionId = UUID.randomUUID().toString();
    public boolean progressRecorded;

    public PracticeSession(List<Integer> ids) {
        if (ids == null || ids.isEmpty() || ids.size() > MAX_QUESTIONS) {
            throw new IllegalArgumentException("Invalid practice session size");
        }
        Set<Integer> unique = new HashSet<>();
        for (Integer id : ids) {
            if (id == null || id <= 0 || !unique.add(id)) {
                throw new IllegalArgumentException("Question ids must be positive and unique");
            }
        }
        this.ids = Collections.unmodifiableList(new ArrayList<>(ids));
        selected = new int[ids.size()];
    }

    /** The deadline is established once and persisted across rotation and process death. */
    public static PracticeSession exam(List<Integer> ids, String categoryCode, long now) {
        if (!validCategory(categoryCode) || now < 0 || now > Long.MAX_VALUE - EXAM_DURATION_MILLIS) {
            throw new IllegalArgumentException("Invalid exam configuration");
        }
        PracticeSession session = new PracticeSession(ids);
        session.exam = true;
        session.categoryCode = categoryCode;
        session.deadlineEpochMillis = now + EXAM_DURATION_MILLIS;
        return session;
    }

    public boolean isAnswered() { return selected[index] != 0; }

    /** Independent snapshot for a durable background save before updating the visible session. */
    public PracticeSession copy() {
        PracticeSession snapshot = new PracticeSession(ids);
        System.arraycopy(selected, 0, snapshot.selected, 0, selected.length);
        snapshot.index = index;
        snapshot.finished = finished;
        snapshot.exam = exam;
        snapshot.categoryCode = categoryCode;
        snapshot.deadlineEpochMillis = deadlineEpochMillis;
        snapshot.finishReason = finishReason;
        snapshot.sessionId = sessionId;
        snapshot.progressRecorded = progressRecorded;
        return snapshot;
    }

    public long getRemainingMillis(long now) {
        if (!exam || deadlineEpochMillis <= now) return 0;
        long remaining = deadlineEpochMillis - now;
        return remaining < 0 ? Long.MAX_VALUE : remaining;
    }

    public boolean isExpired(long now) {
        return exam && getRemainingMillis(now) == 0;
    }

    public int answeredCount() {
        int count = 0;
        for (int answer : selected) if (answer != 0) count++;
        return count;
    }

    /** Finds the next unanswered question, wrapping to earlier skipped questions. */
    public int nextUnansweredIndex() {
        for (int offset = 1; offset <= selected.length; offset++) {
            int candidate = (index + offset) % selected.length;
            if (selected[candidate] == 0) return candidate;
        }
        return -1;
    }

    public String toJson() {
        try {
            JSONObject json = new JSONObject();
            JSONArray questions = new JSONArray();
            JSONArray answers = new JSONArray();
            for (int id : ids) questions.put(id);
            for (int answer : selected) answers.put(answer);
            return json.put("version", JSON_VERSION).put("ids", questions).put("selected", answers)
                    .put("index", index).put("finished", finished).put("exam", exam)
                    .put("categoryCode", categoryCode).put("deadlineEpochMillis", deadlineEpochMillis)
                    .put("finishReason", finishReason).put("sessionId", sessionId)
                    .put("progressRecorded", progressRecorded).toString();
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }
    public static PracticeSession fromJson(String value) {
        if (value == null || value.isEmpty()) return null;
        try {
            JSONObject json = new JSONObject(value);
            int version = json.has("version") ? integer(json.get("version")) : 1;
            if (version < 1 || version > JSON_VERSION) return null;
            JSONArray ids = json.getJSONArray("ids");
            JSONArray answers = json.getJSONArray("selected");
            if (ids.length() == 0 || ids.length() != answers.length() || ids.length() > MAX_QUESTIONS) return null;
            List<Integer> list = new ArrayList<>();
            for (int i = 0; i < ids.length(); i++) {
                int id = integer(ids.get(i));
                if (id <= 0) return null;
                list.add(id);
            }
            PracticeSession session = new PracticeSession(list);
            for (int i = 0; i < answers.length(); i++) {
                int answer = integer(answers.get(i));
                // Version 1 accepted up to ten choices; retain valid legacy saved sessions.
                if (answer < 0 || answer > 10) return null;
                session.selected[i] = answer;
            }
            session.index = integer(json.get("index"));
            if (session.index < 0 || session.index >= list.size()) return null;
            session.finished = json.has("finished") && bool(json.get("finished"));
            session.exam = json.has("exam") && bool(json.get("exam"));
            if (json.has("categoryCode")) {
                Object category = json.get("categoryCode");
                if (!(category instanceof String) || !validCategory((String) category)) return null;
                session.categoryCode = (String) category;
            }
            if (json.has("deadlineEpochMillis")) {
                session.deadlineEpochMillis = longInteger(json.get("deadlineEpochMillis"));
                if (session.deadlineEpochMillis < 0) return null;
            }
            if (json.has("finishReason")) {
                Object reason = json.get("finishReason");
                if (!(reason instanceof String)) return null;
                session.finishReason = (String) reason;
                if (!session.finishReason.matches("[a-z_]{0,32}")) return null;
            }
            if (json.has("sessionId")) {
                Object id = json.get("sessionId");
                if (!(id instanceof String)) return null;
                String sessionId = (String) id;
                if (!sessionId.matches("[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}")) return null;
                session.sessionId = sessionId;
            }
            session.progressRecorded = json.has("progressRecorded") && bool(json.get("progressRecorded"));
            if (session.exam) {
                if (session.deadlineEpochMillis <= 0) return null;
                for (int answer : session.selected) if (answer > 5) return null;
            } else if (session.deadlineEpochMillis != 0) return null;
            // A saved terminal reason is authoritative, even if an interrupted writer left
            // the finished flag false. Completed exams must never become editable again.
            if (!session.finishReason.isEmpty() || session.progressRecorded) session.finished = true;
            return session;
        } catch (JSONException | IllegalArgumentException e) { return null; }
    }

    private static boolean validCategory(String value) {
        return value != null && value.matches("[A-Z0-9]{1,8}");
    }

    private static int integer(Object value) throws JSONException {
        long result = longInteger(value);
        if (result < Integer.MIN_VALUE || result > Integer.MAX_VALUE) throw new JSONException("Integer out of range");
        return (int) result;
    }

    private static long longInteger(Object value) throws JSONException {
        if (!(value instanceof Integer) && !(value instanceof Long)) throw new JSONException("Expected integer");
        return ((Number) value).longValue();
    }

    private static boolean bool(Object value) throws JSONException {
        if (!(value instanceof Boolean)) throw new JSONException("Expected boolean");
        return (Boolean) value;
    }
}
