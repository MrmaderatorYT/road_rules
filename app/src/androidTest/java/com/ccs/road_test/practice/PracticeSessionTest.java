package com.ccs.road_test.practice;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;

import static org.junit.Assert.*;

/** Exercises Android's real JSON implementation without changing preferences or user progress. */
@RunWith(AndroidJUnit4.class)
public final class PracticeSessionTest {
    @Test
    public void interruptedPracticeRestoresOrderPositionAndAnswers() {
        PracticeSession original = new PracticeSession(Arrays.asList(7003, 1002, 29001));
        original.selected[0] = 2;
        original.selected[2] = 4;
        original.index = 1;

        PracticeSession restored = PracticeSession.fromJson(original.toJson());

        assertNotNull(restored);
        assertEquals(Arrays.asList(7003, 1002, 29001), restored.ids);
        assertArrayEquals(new int[]{2, 0, 4}, restored.selected);
        assertEquals(1, restored.index);
        assertFalse(restored.finished);
        assertFalse(restored.isAnswered());
        restored.index = 0;
        assertTrue(restored.isAnswered());
        restored.index = 2;
        assertTrue(restored.isAnswered());
    }

    @Test
    public void completedPracticeStillRestoresItsResult() {
        PracticeSession original = new PracticeSession(Arrays.asList(1001, 1002));
        original.selected[0] = 1;
        original.selected[1] = 3;
        original.index = 1;
        original.finished = true;

        PracticeSession restored = PracticeSession.fromJson(original.toJson());

        assertNotNull(restored);
        assertTrue(restored.finished);
        assertEquals(1, restored.index);
        assertArrayEquals(new int[]{1, 3}, restored.selected);
        assertEquals(original.ids, restored.ids);
    }

    @Test
    public void corruptSavedSessionIsIgnoredInsteadOfCrashingStartup() {
        String[] corrupt = {
                null,
                "",
                "not json",
                "[]",
                "{}",
                "{\"ids\":[],\"selected\":[],\"index\":0}",
                "{\"ids\":[1001,1002],\"selected\":[1],\"index\":0}",
                "{\"ids\":[0],\"selected\":[1],\"index\":0}",
                "{\"ids\":[-1001],\"selected\":[1],\"index\":0}",
                "{\"ids\":[1001],\"selected\":[-1],\"index\":0}",
                "{\"ids\":[1001],\"selected\":[11],\"index\":0}",
                "{\"ids\":[1001],\"selected\":[1],\"index\":-1}",
                "{\"ids\":[1001],\"selected\":[1],\"index\":1}",
                "{\"ids\":[null],\"selected\":[1],\"index\":0}",
                "{\"ids\":[1001],\"selected\":[null],\"index\":0}",
                "{\"ids\":[1001],\"selected\":[1]}",
                "{\"ids\":[1001,1001],\"selected\":[1,0],\"index\":0}",
                "{\"ids\":[1001.5],\"selected\":[1],\"index\":0}",
                "{\"ids\":[\"1001\"],\"selected\":[1],\"index\":0}",
                "{\"ids\":[1001],\"selected\":[1.5],\"index\":0}",
                "{\"ids\":[1001],\"selected\":[1],\"index\":0,\"finished\":\"true\"}",
                "{\"ids\":[1001],\"selected\":[1],\"index\":0,\"exam\":true}",
                "{\"ids\":[1001],\"selected\":[1],\"index\":0,\"exam\":true,\"deadlineEpochMillis\":-1}",
                "{\"ids\":[1001],\"selected\":[6],\"index\":0,\"exam\":true,\"deadlineEpochMillis\":1200000}",
                "{\"ids\":[1001],\"selected\":[1],\"index\":0,\"categoryCode\":null}",
                "{\"ids\":[1001],\"selected\":[1],\"index\":0,\"sessionId\":\"same\"}",
                "{\"ids\":[1001],\"selected\":[1],\"index\":0,\"progressRecorded\":\"true\"}",
                "{\"ids\":[1001],\"selected\":[1],\"index\":0,\"version\":99}"
        };
        for (String saved : corrupt) {
            assertNull("Corrupt saved state must be rejected: " + saved,
                    PracticeSession.fromJson(saved));
        }
    }

    @Test
    public void oversizedSavedSessionIsRejected() throws Exception {
        JSONArray ids = new JSONArray();
        JSONArray selected = new JSONArray();
        for (int i = 0; i < 10001; i++) {
            ids.put(i + 1);
            selected.put(0);
        }
        String saved = new JSONObject().put("ids", ids).put("selected", selected)
                .put("index", 0).toString();
        assertNull(PracticeSession.fromJson(saved));
    }

    @Test
    public void savedSessionWithoutOptionalFinishedFieldRemainsResumable() {
        PracticeSession restored = PracticeSession.fromJson(
                "{\"ids\":[1001,1002],\"selected\":[2,0],\"index\":1}");
        assertNotNull(restored);
        assertFalse(restored.finished);
        assertFalse(restored.isAnswered());
        assertArrayEquals(new int[]{2, 0}, restored.selected);
    }

    @Test
    public void legacyAcceptedAnswerPositionRemainsRoundTrippable() {
        PracticeSession legacy = PracticeSession.fromJson(
                "{\"ids\":[1001],\"selected\":[10],\"index\":0}");

        assertNotNull(legacy);
        assertNotNull(PracticeSession.fromJson(legacy.toJson()));
        assertFalse(legacy.exam);
        assertEquals("ALL", legacy.categoryCode);
        assertEquals(0, legacy.deadlineEpochMillis);
    }

    @Test
    public void recreationRestoresOriginalExamDeadlineAndSkippedQuestions() {
        PracticeSession original = PracticeSession.exam(Arrays.asList(1001, 1002, 1003), "B", 1_800_000_000_000L);
        original.selected[1] = 3;
        original.index = 2;

        PracticeSession restored = PracticeSession.fromJson(original.toJson());

        assertNotNull(restored);
        assertTrue(restored.exam);
        assertEquals("B", restored.categoryCode);
        assertEquals(original.deadlineEpochMillis, restored.deadlineEpochMillis);
        assertEquals(original.sessionId, restored.sessionId);
        assertEquals(900_000L, restored.getRemainingMillis(1_800_000_300_000L));
        assertArrayEquals(new int[]{0, 3, 0}, restored.selected);
        assertEquals(0, restored.nextUnansweredIndex());
        assertTrue(restored.isExpired(1_800_001_200_000L));
    }

    @Test
    public void terminalExamReasonCannotBeRestoredAsEditableExam() throws Exception {
        PracticeSession original = PracticeSession.exam(Arrays.asList(1001, 1002), "B", 1000);
        original.finishReason = "timeout";
        original.finished = true;
        JSONObject interruptedSnapshot = new JSONObject(original.toJson()).put("finished", false);

        PracticeSession restored = PracticeSession.fromJson(interruptedSnapshot.toString());

        assertNotNull(restored);
        assertTrue(restored.finished);
        assertEquals("timeout", restored.finishReason);
        assertEquals(original.deadlineEpochMillis, restored.deadlineEpochMillis);
    }

    @Test
    public void completedExamProgressMarkerSurvivesProcessRecreation() {
        PracticeSession original = PracticeSession.exam(Arrays.asList(1001, 1002), "B", 1000);
        original.finished = true;
        original.finishReason = "completed";
        original.progressRecorded = true;

        PracticeSession restored = PracticeSession.fromJson(original.toJson());

        assertNotNull(restored);
        assertTrue(restored.progressRecorded);
        assertEquals(original.sessionId, restored.sessionId);
        assertTrue(restored.finished);
    }
}
