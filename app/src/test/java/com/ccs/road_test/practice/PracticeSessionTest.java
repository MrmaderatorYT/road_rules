package com.ccs.road_test.practice;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

public final class PracticeSessionTest {
    @Test
    public void examUsesAbsoluteDeadlineAndExpiresAtExactBoundary() {
        long start = 1_800_000_000_000L;
        PracticeSession exam = PracticeSession.exam(Arrays.asList(1001, 1002), "B", start);

        assertEquals(start + 1_200_000L, exam.deadlineEpochMillis);
        assertEquals(1_200_000L, exam.getRemainingMillis(start));
        assertEquals(1, exam.getRemainingMillis(exam.deadlineEpochMillis - 1));
        assertFalse(exam.isExpired(exam.deadlineEpochMillis - 1));
        assertTrue(exam.isExpired(exam.deadlineEpochMillis));
        assertEquals(0, exam.getRemainingMillis(exam.deadlineEpochMillis + 10_000));
    }

    @Test
    public void practiceNeverExpires() {
        PracticeSession practice = new PracticeSession(Arrays.asList(1001, 1002));

        assertFalse(practice.exam);
        assertEquals("ALL", practice.categoryCode);
        assertEquals(0, practice.getRemainingMillis(Long.MAX_VALUE));
        assertFalse(practice.isExpired(Long.MAX_VALUE));
    }

    @Test
    public void skipFindsUnansweredQuestionsAcrossEndOfList() {
        PracticeSession exam = PracticeSession.exam(Arrays.asList(1001, 1002, 1003, 1004), "B", 1000);
        exam.selected[1] = 2;
        exam.selected[2] = 1;
        exam.index = 2;

        assertEquals(3, exam.nextUnansweredIndex());
        exam.index = 3;
        exam.selected[3] = 3;
        assertEquals(0, exam.nextUnansweredIndex());
        assertEquals(3, exam.answeredCount());
        exam.selected[0] = 2;
        assertEquals(-1, exam.nextUnansweredIndex());
        assertEquals(4, exam.answeredCount());
    }

    @Test
    public void skipKeepsOnlyRemainingUnansweredQuestionAvailable() {
        PracticeSession exam = PracticeSession.exam(Arrays.asList(1001, 1002), "B", 1000);
        exam.selected[1] = 2;
        assertEquals(0, exam.nextUnansweredIndex());
    }

    @Test
    public void snapshotDoesNotShareMutableAnswersAndPreservesDeadline() {
        PracticeSession exam = PracticeSession.exam(Arrays.asList(1001, 1002), "B", 1000);
        exam.selected[0] = 2;
        exam.index = 1;
        PracticeSession snapshot = exam.copy();
        snapshot.selected[0] = 3;
        snapshot.finished = true;
        snapshot.finishReason = "completed";

        assertEquals(2, exam.selected[0]);
        assertFalse(exam.finished);
        assertEquals("", exam.finishReason);
        assertEquals(exam.deadlineEpochMillis, snapshot.deadlineEpochMillis);
        assertEquals(exam.categoryCode, snapshot.categoryCode);
        assertEquals(exam.sessionId, snapshot.sessionId);
        assertEquals(exam.progressRecorded, snapshot.progressRecorded);
        assertTrue(snapshot.exam);
        assertEquals(1, snapshot.index);
    }

    @Test(expected = IllegalArgumentException.class)
    public void duplicatedQuestionIdsAreRejected() {
        new PracticeSession(Arrays.asList(1001, 1001));
    }

    @Test(expected = IllegalArgumentException.class)
    public void overflowingExamDeadlineIsRejected() {
        PracticeSession.exam(Arrays.asList(1001), "B", Long.MAX_VALUE);
    }
}
