package com.ccs.road_test.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class Question {
    public final int id;
    public final int topicId;
    public final int number;
    public final String text;
    public final String imagePath;
    public final int sourcePage;
    public final List<Answer> answers;

    public Question(int id, int topicId, int number, String text, String imagePath,
                    int sourcePage, List<Answer> answers) {
        this.id = id;
        this.topicId = topicId;
        this.number = number;
        this.text = text;
        this.imagePath = imagePath;
        this.sourcePage = sourcePage;
        this.answers = Collections.unmodifiableList(new ArrayList<>(answers));
    }

    public int getId() { return id; }
    public int getTopicId() { return topicId; }
    public int getNumber() { return number; }
    public String getText() { return text; }
    public String getImagePath() { return imagePath; }
    public int getSourcePage() { return sourcePage; }
    public List<Answer> getAnswers() { return answers; }
}
