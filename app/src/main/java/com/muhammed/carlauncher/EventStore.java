package com.muhammed.carlauncher;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** Keeps the last 500 car events (refuel, lights, doors, faults...) so they survive a restart. */
class EventStore {

    static class Event {
        final long time;
        final int severity; // 0 info, 1 warning, 2 critical
        final String text;

        Event(long time, int severity, String text) {
            this.time = time;
            this.severity = severity;
            this.text = text;
        }
    }

    private static final int MAX = 500;
    private final SharedPreferences prefs;
    private final List<Event> events = new ArrayList<Event>(); // oldest first

    EventStore(SharedPreferences prefs) {
        this.prefs = prefs;
        String raw = prefs.getString("events", "");
        for (String line : raw.split("\n")) {
            String[] p = line.split("\\|", 3);
            if (p.length == 3) {
                try {
                    events.add(new Event(Long.parseLong(p[0]), Integer.parseInt(p[1]), p[2]));
                } catch (NumberFormatException ignored) {
                }
            }
        }
    }

    synchronized Event add(int severity, String text) {
        Event e = new Event(System.currentTimeMillis(), severity, text.replace('\n', ' ').replace('|', '/'));
        events.add(e);
        while (events.size() > MAX) events.remove(0);
        save();
        return e;
    }

    /** Newest first. */
    synchronized List<Event> recent(int n) {
        List<Event> out = new ArrayList<Event>();
        long after = prefs.getLong("events_hidden", 0);
        for (int i = events.size() - 1; i >= 0 && out.size() < n; i--) {
            if (events.get(i).time > after) out.add(events.get(i));
        }
        return out;
    }

    /** Everything, newest first, including what was cleared from the home screen. */
    synchronized List<Event> history() {
        List<Event> out = new ArrayList<Event>(events);
        java.util.Collections.reverse(out);
        return out;
    }

    synchronized void clear() {
        prefs.edit().putLong("events_hidden", System.currentTimeMillis()).apply();
    }

    private void save() {
        StringBuilder sb = new StringBuilder();
        for (Event e : events) {
            sb.append(e.time).append('|').append(e.severity).append('|').append(e.text).append('\n');
        }
        prefs.edit().putString("events", sb.toString()).apply();
    }
}
