package com.ccs.road_test.data;

public final class Topic {
    public final int id;
    public final String title;
    public final int count;

    public Topic(int id, String title, int count) {
        this.id = id;
        this.title = title;
        this.count = count;
    }

    public int getId() { return id; }
    public String getTitle() { return title; }
    public int getCount() { return count; }
}
