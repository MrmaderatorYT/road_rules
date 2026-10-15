package com.ccs.road_test.practice;

/** Pure Java evaluation of the 20-question, at-most-two-mistakes exam rules. */
public final class ExamResult {
    public static final int QUESTION_COUNT = 20;
    public static final int MAX_MISTAKES = 2;

    public final int correct;
    public final int unanswered;
    public final int mistakes;
    public final int answered;
    public final boolean deadlineExpired;
    public final boolean passed;

    private ExamResult(int count, int correct, int unanswered, boolean deadlineExpired) {
        this.correct = correct;
        this.unanswered = unanswered;
        this.mistakes = count - correct;
        this.answered = count - unanswered;
        this.deadlineExpired = deadlineExpired;
        this.passed = count == QUESTION_COUNT && unanswered == 0
                && mistakes <= MAX_MISTAKES && !deadlineExpired;
    }

    /** Unanswered questions count as mistakes and cannot produce a pass. */
    public static ExamResult evaluate(int[] selected, int[] correctPositions, boolean deadlineExpired) {
        if (selected == null || correctPositions == null || selected.length != correctPositions.length
                || selected.length == 0) throw new IllegalArgumentException("Mismatched exam answers");
        int correct = 0;
        int unanswered = 0;
        for (int i = 0; i < selected.length; i++) {
            if (selected[i] < 0 || selected[i] > 5 || correctPositions[i] < 1 || correctPositions[i] > 5) {
                throw new IllegalArgumentException("Invalid answer position");
            }
            if (selected[i] == 0) unanswered++;
            else if (selected[i] == correctPositions[i]) correct++;
        }
        return new ExamResult(selected.length, correct, unanswered, deadlineExpired);
    }
}
