package com.ccs.road_test.practice;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;

import static org.junit.Assert.*;

/** Uses a dedicated preference file, preserving the person's current learning session. */
@RunWith(AndroidJUnit4.class)
public final class SessionStoreTest {
    private SharedPreferences preferences;
    private SessionStore store;

    @Before
    public void setUp() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        preferences = context.getSharedPreferences("session_store_test", Context.MODE_PRIVATE);
        assertTrue(preferences.edit().clear().commit());
        store = new SessionStore(preferences);
    }

    @After
    public void tearDown() {
        assertTrue(preferences.edit().clear().commit());
    }

    @Test
    public void successfulSaveIsImmediatelyRecoverableWithOriginalDeadline() {
        PracticeSession exam = PracticeSession.exam(Arrays.asList(1001, 1002), "B", 1_800_000_000_000L);
        exam.selected[0] = 2;
        exam.index = 1;

        assertTrue(store.save(exam));
        exam.selected[0] = 3;
        PracticeSession recovered = new SessionStore(preferences).load();

        assertNotNull(recovered);
        assertEquals(2, recovered.selected[0]);
        assertEquals(1, recovered.index);
        assertEquals(exam.deadlineEpochMillis, recovered.deadlineEpochMillis);
        assertEquals("B", recovered.categoryCode);
    }

    @Test
    public void finishedExamRemainsFinishedAndClearRemovesIt() {
        PracticeSession exam = PracticeSession.exam(Arrays.asList(1001, 1002), "B", 1000);
        exam.finished = true;
        exam.finishReason = "completed";

        assertTrue(store.save(exam));
        PracticeSession recovered = store.load();
        assertNotNull(recovered);
        assertTrue(recovered.finished);
        assertEquals("completed", recovered.finishReason);
        assertTrue(store.clear());
        assertNull(store.load());
    }
}
