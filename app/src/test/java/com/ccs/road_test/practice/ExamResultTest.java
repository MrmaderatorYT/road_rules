package com.ccs.road_test.practice;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

public final class ExamResultTest {
    private int[] allCorrect() {
        int[] values = new int[20];
        Arrays.fill(values, 1);
        return values;
    }

    @Test
    public void exactlyTwoMistakesPass() {
        int[] selected = allCorrect();
        selected[3] = 2;
        selected[9] = 3;

        ExamResult result = ExamResult.evaluate(selected, allCorrect(), false);

        assertEquals(18, result.correct);
        assertEquals(2, result.mistakes);
        assertEquals(20, result.answered);
        assertEquals(0, result.unanswered);
        assertTrue(result.passed);
    }

    @Test
    public void threeMistakesFail() {
        int[] selected = allCorrect();
        selected[0] = selected[1] = selected[2] = 2;

        ExamResult result = ExamResult.evaluate(selected, allCorrect(), false);

        assertEquals(17, result.correct);
        assertEquals(3, result.mistakes);
        assertFalse(result.passed);
    }

    @Test
    public void oneUnansweredQuestionCannotPassEvenWithNineteenCorrect() {
        int[] selected = allCorrect();
        selected[4] = 0;

        ExamResult result = ExamResult.evaluate(selected, allCorrect(), false);

        assertEquals(19, result.correct);
        assertEquals(19, result.answered);
        assertEquals(1, result.unanswered);
        assertEquals(1, result.mistakes);
        assertFalse(result.passed);
    }

    @Test
    public void timeoutDoesNotProducePass() {
        ExamResult result = ExamResult.evaluate(allCorrect(), allCorrect(), true);
        assertTrue(result.deadlineExpired);
        assertFalse(result.passed);
    }

    @Test
    public void shorterPracticeCannotBePresentedAsPassedExam() {
        ExamResult result = ExamResult.evaluate(new int[]{1, 2}, new int[]{1, 2}, false);
        assertEquals(2, result.correct);
        assertFalse(result.passed);
    }

    @Test(expected = IllegalArgumentException.class)
    public void mismatchedAnswerKeysAreRejected() {
        ExamResult.evaluate(new int[]{1, 2}, new int[]{1}, false);
    }

    @Test(expected = IllegalArgumentException.class)
    public void invalidCorrectPositionCannotCreateFalsePass() {
        ExamResult.evaluate(new int[]{0}, new int[]{0}, false);
    }
}
