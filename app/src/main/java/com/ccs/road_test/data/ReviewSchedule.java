package com.ccs.road_test.data;

/** Deterministic spaced review planning, shared by training and exam results. */
public final class ReviewSchedule {
    public static final long MINUTE_MILLIS = 60_000L;
    public static final long DAY_MILLIS = 24L * 60L * MINUTE_MILLIS;
    private static final int[] CORRECT_INTERVAL_DAYS = {1, 3, 7, 14, 30};

    private ReviewSchedule() { }

    public static Result plan(boolean correct, int priorStreak, long now) {
        if (priorStreak < 0) throw new IllegalArgumentException("Streak must be non-negative");
        if (!correct) return new Result(0, addWithoutOverflow(now, 10L * MINUTE_MILLIS));
        int streak = Math.min(priorStreak, CORRECT_INTERVAL_DAYS.length - 1) + 1;
        long delay = CORRECT_INTERVAL_DAYS[streak - 1] * DAY_MILLIS;
        return new Result(streak, addWithoutOverflow(now, delay));
    }

    private static long addWithoutOverflow(long now, long delay) {
        return now > Long.MAX_VALUE - delay ? Long.MAX_VALUE : now + delay;
    }

    public static final class Result {
        public final int streak;
        public final long dueAt;

        private Result(int streak, long dueAt) {
            this.streak = streak;
            this.dueAt = dueAt;
        }

        public int getStreak() { return streak; }
        public long getDueAt() { return dueAt; }
    }
}
