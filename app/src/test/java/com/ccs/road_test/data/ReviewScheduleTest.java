package com.ccs.road_test.data;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class ReviewScheduleTest {
    @Test
    public void correctAnswersGrowToThirtyDaysAndStayCapped() {
        long now = 1_000_000L;
        int[] intervals = {1, 3, 7, 14, 30, 30, 30};
        int streak = 0;
        for (int interval : intervals) {
            ReviewSchedule.Result result = ReviewSchedule.plan(true, streak, now);
            assertEquals(now + interval * ReviewSchedule.DAY_MILLIS, result.dueAt);
            streak = result.streak;
        }
        assertEquals(5, streak);
    }

    @Test
    public void wrongAnswerResetsStreakAndSchedulesTenMinutes() {
        ReviewSchedule.Result result = ReviewSchedule.plan(false, 4, 123L);
        assertEquals(0, result.streak);
        assertEquals(123L + 10L * ReviewSchedule.MINUTE_MILLIS, result.dueAt);
        assertEquals(123L + ReviewSchedule.DAY_MILLIS,
                ReviewSchedule.plan(true, result.streak, 123L).dueAt);
    }

    @Test
    public void hugeValuesCannotWrapDueDateOrStreak() {
        ReviewSchedule.Result result = ReviewSchedule.plan(true, Integer.MAX_VALUE, Long.MAX_VALUE - 1);
        assertEquals(5, result.streak);
        assertEquals(Long.MAX_VALUE, result.dueAt);
    }

    @Test(expected = IllegalArgumentException.class)
    public void negativeStreakIsRejected() {
        ReviewSchedule.plan(true, -1, 0L);
    }
}
