package com.ccs.road_test.data;

/** Counts questions by their latest answer, with a separate count due for review. */
public final class TopicProgress {
    public final int topicId;
    public final int total;
    public final int attempted;
    public final int correct;
    public final int mistakes;
    public final int due;

    public TopicProgress(int topicId, int total, int attempted, int correct, int mistakes, int due) {
        this.topicId = topicId;
        this.total = total;
        this.attempted = attempted;
        this.correct = correct;
        this.mistakes = mistakes;
        this.due = due;
    }

    public int getTopicId() { return topicId; }
    public int getTotal() { return total; }
    public int getAttempted() { return attempted; }
    public int getCorrect() { return correct; }
    public int getMistakes() { return mistakes; }
    public int getDue() { return due; }
}
