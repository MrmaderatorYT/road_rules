package com.ccs.road_test.data;

/** An answer position is the position stored in the official question bank. */
public final class Answer {
    public final int position;
    public final String text;
    public final boolean correct;

    public Answer(int position, String text, boolean correct) {
        this.position = position;
        this.text = text;
        this.correct = correct;
    }

    public int getPosition() { return position; }
    public String getText() { return text; }
    public boolean isCorrect() { return correct; }
}
