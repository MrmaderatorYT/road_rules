package com.ccs.road_test.data;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Loads the small offline guidance asset. Construct on the same worker as PdrRepository. */
public final class GuidanceRepository {
    private final Map<Integer, QuestionGuidance> questions = new HashMap<>();
    private final Map<Integer, QuestionGuidance> topics = new HashMap<>();

    public GuidanceRepository(Context context) throws IOException {
        try (InputStream input = context.getApplicationContext().getAssets()
                .open("learning_guidance.json")) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            JSONObject root = new JSONObject(new String(output.toByteArray(), StandardCharsets.UTF_8));
            readEntries(root.getJSONArray("topics"), "topic_id", topics);
            readEntries(root.getJSONArray("questions"), "question_id", questions);
        } catch (JSONException exception) {
            throw new IOException("Invalid learning guidance", exception);
        }
    }

    private static void readEntries(JSONArray entries, String idField,
                                    Map<Integer, QuestionGuidance> destination) throws JSONException {
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.getJSONObject(i);
            destination.put(entry.getInt(idField), new QuestionGuidance(
                    entry.optString("explanation", ""),
                    entry.getString("reference_title"),
                    entry.getString("reference_url"),
                    entry.optString("reference_text", "")));
        }
    }

    public QuestionGuidance get(int questionId, int topicId) {
        QuestionGuidance question = questions.get(questionId);
        return question != null ? question : topics.get(topicId);
    }
}
