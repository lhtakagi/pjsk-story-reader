package local.storyreader;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import static local.storyreader.Vision.*;

final class Playback {
    private final SharedPreferences prefs;
    private Mark player, award;
    private int playerWidth, awardWidth;
    private Point awardTarget;

    Playback(Context context) {
        prefs = context.getSharedPreferences("reader", Context.MODE_PRIVATE);
        player = load("play");
        award = load("award");
        playerWidth = prefs.getInt("play-width", 0);
        awardWidth = prefs.getInt("award-width", 0);
        awardTarget = new Point(prefs.getInt("award-x", -1), prefs.getInt("award-y", -1));
    }

    boolean hasPlayer() { return player != null; }
    boolean hasReward() { return award != null; }

    boolean isPlayer(Frame f) {
        return find(f, player, playerWidth) != null;
    }

    Point reward(Frame f) {
        Point found = find(f, award, awardWidth);
        if (found == null || awardTarget.x() < 0 || awardTarget.y() < 0) return null;
        Point target = new Point(awardTarget.x() + found.x() - award.x - award.width / 2,
                awardTarget.y() + found.y() - award.y - award.height / 2);
        return f.contains(target.x(), target.y(), 1, 1) ? target : null;
    }

    private Point find(Frame f, Mark mark, int width) {
        if (mark == null || Math.abs(width - f.width) > 12) return null;
        Point hit = mark.find(f, mark.x - 11, mark.y - 10, mark.x + 11, mark.y + 10, .065);
        return hit != null && mark.hasVisibleContrast(f, hit) ? hit : null;
    }

    void store(boolean forReward, Frame f, Mark mark, Point target) {
        String key = forReward ? "award" : "play";
        try {
            JSONObject json = new JSONObject();
            json.put("x", mark.x);
            json.put("y", mark.y);
            json.put("w", mark.width);
            json.put("h", mark.height);
            json.put("cols", mark.columns);
            json.put("rows", mark.rows);
            JSONArray colors = new JSONArray();
            for (int c : mark.colors) colors.put(c);
            json.put("pixels", colors);
            SharedPreferences.Editor editor = prefs.edit().putString(key, json.toString())
                    .putInt(key + "-width", f.width);
            if (forReward) editor.putInt("award-x", target.x()).putInt("award-y", target.y());
            editor.apply();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        if (forReward) {
            award = mark;
            awardWidth = f.width;
            awardTarget = target;
        } else {
            player = mark;
            playerWidth = f.width;
        }
    }

    private Mark load(String key) {
        try {
            JSONObject json = new JSONObject(prefs.getString(key, "{}"));
            int cols = json.getInt("cols"), rows = json.getInt("rows");
            JSONArray pixels = json.getJSONArray("pixels");
            if (cols <= 0 || cols > 28 || rows <= 0 || rows > 17 || pixels.length() != cols * rows) {
                return null;
            }
            int[] colors = new int[pixels.length()];
            for (int i = 0; i < colors.length; i++) colors[i] = pixels.getInt(i);
            return new Mark(json.getInt("x"), json.getInt("y"), json.getInt("w"),
                    json.getInt("h"), cols, rows, colors);
        } catch (JSONException e) {
            return null;
        }
    }
}

