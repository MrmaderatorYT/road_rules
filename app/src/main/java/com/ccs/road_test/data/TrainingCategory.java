package com.ccs.road_test.data;

import java.util.Locale;

/** Training filter based on the category headings in the published HSC question bank. */
public enum TrainingCategory {
    ALL("ALL", "Усі категорії", 42, 65),
    A1("A1", "A1 · Мопеди", 42, 45),
    A("A", "A · Мотоцикли", 42, 45),
    B1("B1", "B1 · Квадро- і трицикли", 46, 49),
    B("B", "B · Легкові автомобілі", 46, 49),
    C1("C1", "C1 · Вантажівки до 7,5 т", 50, 53),
    C("C", "C · Вантажні автомобілі", 50, 53),
    D1("D1", "D1 · Автобуси до 16 пасажирів", 54, 57),
    D("D", "D · Автобуси", 54, 57),
    BE("BE", "BE · Легкові з причепом", 58, 61),
    C1E("C1E", "C1E · Вантажівки до 7,5 т з причепом", 58, 61),
    CE("CE", "CE · Вантажівки з причепом", 58, 61),
    D1E("D1E", "D1E · Малі автобуси з причепом", 58, 61),
    DE("DE", "DE · Автобуси з причепом", 58, 61),
    T("T", "T · Трамваї та тролейбуси", 62, 65);

    public final String code;
    public final String label;
    private final int firstAdditionalTopic;
    private final int lastAdditionalTopic;

    TrainingCategory(String code, String label, int firstAdditionalTopic, int lastAdditionalTopic) {
        this.code = code;
        this.label = label;
        this.firstAdditionalTopic = firstAdditionalTopic;
        this.lastAdditionalTopic = lastAdditionalTopic;
    }

    /** Common topics stay visible; the PDF supplies no per-question category eligibility. */
    public boolean includesTopic(int topicId) {
        return topicId >= 1 && topicId <= 41
                || topicId >= firstAdditionalTopic && topicId <= lastAdditionalTopic;
    }

    public boolean acceptsTopic(int topicId) {
        return includesTopic(topicId);
    }

    public static TrainingCategory fromCode(String code) {
        if (code != null) {
            String normalized = code.trim().toUpperCase(Locale.ROOT);
            for (TrainingCategory category : values()) {
                if (category.code.equals(normalized)) return category;
            }
        }
        return ALL;
    }

    /** Four groups used to build a balanced training exam from the published topic headings. */
    public static String examGroup(int topicId) {
        if (topicId < 1 || topicId > 65) {
            throw new IllegalArgumentException("Unknown topic: " + topicId);
        }
        if (topicId == 39) return "first_aid";
        if (topicId == 37 || topicId == 40) return "safety";
        // Official section 31 concerns vehicle condition, equipment and operation.
        if (topicId == 33) return "vehicle";
        if (topicId >= 42) {
            int offset = (topicId - 42) % 4;
            if (offset == 1) return "vehicle";
            if (offset == 3) return "safety";
        }
        return "rules";
    }

    @Override public String toString() { return label; }
}
