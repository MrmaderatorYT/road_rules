package com.ccs.road_test.data;

/** An authored explanation or clearly labelled related official source for a topic. */
public final class QuestionGuidance {
    public final String explanation;
    public final String referenceTitle;
    public final String referenceUrl;
    public final String referenceText;

    public QuestionGuidance(String explanation, String referenceTitle,
                            String referenceUrl, String referenceText) {
        this.explanation = explanation;
        this.referenceTitle = referenceTitle;
        this.referenceUrl = referenceUrl;
        this.referenceText = referenceText;
    }
}
