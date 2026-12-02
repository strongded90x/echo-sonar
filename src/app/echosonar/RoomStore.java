package app.echosonar;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class RoomStore {
    static final class Room {
        String name;
        final ArrayList<float[]> samples = new ArrayList<>();
    }

    static final class Match {
        String name;
        float dist;
    }

    final ArrayList<Room> rooms = new ArrayList<>();
    private final SharedPreferences sp;

    RoomStore(Context c) {
        sp = c.getSharedPreferences("echo_rooms", Context.MODE_PRIVATE);
        load();
    }

    private void load() {
        rooms.clear();
        try {
            JSONArray arr = new JSONArray(sp.getString("rooms", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Room r = new Room();
                r.name = o.getString("name");
                JSONArray ss = o.getJSONArray("samples");
                for (int j = 0; j < ss.length(); j++) {
                    JSONArray v = ss.getJSONArray(j);
                    if (v.length() != Fingerprint.N) continue;
                    float[] f = new float[Fingerprint.N];
                    for (int k = 0; k < f.length; k++) f[k] = (float) v.getDouble(k);
                    r.samples.add(f);
                }
                rooms.add(r);
            }
        } catch (Exception ignored) { }
    }

    void save() {
        try {
            JSONArray arr = new JSONArray();
            for (Room r : rooms) {
                JSONObject o = new JSONObject();
                o.put("name", r.name);
                JSONArray ss = new JSONArray();
                for (float[] f : r.samples) {
                    JSONArray v = new JSONArray();
                    for (float x : f) v.put(Math.round(x * 100) / 100.0);
                    ss.put(v);
                }
                o.put("samples", ss);
                arr.put(o);
            }
            sp.edit().putString("rooms", arr.toString()).apply();
        } catch (Exception ignored) { }
    }

    Room find(String name) {
        for (Room r : rooms) if (r.name.equalsIgnoreCase(name)) return r;
        return null;
    }

    void add(String name, float[] fp) {
        Room r = find(name);
        if (r == null) {
            r = new Room();
            r.name = name;
            rooms.add(r);
        }
        r.samples.add(fp);
        save();
    }

    void remove(Room r) {
        rooms.remove(r);
        save();
    }

    List<Match> classify(float[] fp) {
        ArrayList<Match> out = new ArrayList<>();
        for (Room r : rooms) {
            float best = Float.MAX_VALUE;
            for (float[] s : r.samples) best = Math.min(best, Fingerprint.distance(fp, s));
            if (best == Float.MAX_VALUE) continue;
            Match m = new Match();
            m.name = r.name;
            m.dist = best;
            out.add(m);
        }
        Collections.sort(out, (a, b) -> Float.compare(a.dist, b.dist));
        return out;
    }
}
