package com.midicraft.client.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * In-memory representation of a MIDI being edited.
 * One of these exists per open file; it is persisted to .mid on save.
 */
public class EditorSong {

    /** Unique ID used for undo-history lookup — assigned on create/import. */
    public UUID   id;
    public String name;
    /** Ticks per quarter note (PPQ). We use 96 — gives clean subdivisions. */
    public static final int PPQ = 96;
    /**
     * Maximum number of tracks. Capped at 15 because each track needs its own
     * MIDI channel (0–8 and 10–15; channel 9 is reserved for GM percussion),
     * and the server merges notes by channel on import.
     */
    public static final int MAX_TRACKS = 15;
    /** Beats per minute. */
    public int    bpm          = 120;
    public int    timeSigNum   = 4;   // numerator   e.g. 4 in 4/4
    public int    timeSigDen   = 4;   // denominator e.g. 4 in 4/4

    public final List<EditorTrack> tracks = new ArrayList<>();

    public EditorSong(String name) {
        this.id   = UUID.randomUUID();
        this.name = name;
        // Default: one Harp track
        addTrack("Ch 1 – Harp", "HARP");
    }

    public void addTrack(String name, String instrument) {
        if (tracks.size() >= MAX_TRACKS) return;
        int idx = tracks.size();
        tracks.add(new EditorTrack(name, instrument, EditorTrack.TRACK_COLORS[idx % 16]));
    }

    /** Ticks per beat. PPQ = ticks per quarter note; adjust for time sig denominator. */
    public long ticksPerBeat() { return (long) PPQ * 4 / timeSigDen; }

    /** Ticks per bar/measure. */
    public long ticksPerBar()  { return ticksPerBeat() * timeSigNum; }

    /** Tick of the last note end across all tracks (for loop-end default). */
    public long lastNoteTick() {
        long max = ticksPerBar(); // minimum 1 bar
        for (EditorTrack t : tracks)
            for (EditorNote n : t.notes)
                max = Math.max(max, n.startTick + n.durationTicks);
        return max;
    }

    /**
     * Check whether a BPM value will result in clean tick alignment on the server.
     * Server ticks at 50ms (20 TPS). One beat must be a whole number of server ticks.
     * beatMs = 60000 / bpm. Need beatMs % 50 == 0, i.e. 1200 % bpm == 0.
     */
    public static boolean isBpmValid(int bpm) {
        if (bpm <= 0) return false;
        return 1200 % bpm == 0;
    }

    /** Find the nearest valid BPM (above and below). */
    public static int[] nearestValidBpms(int bpm) {
        int below = bpm, above = bpm;
        while (below > 1  && !isBpmValid(below)) below--;
        while (above < 600 && !isBpmValid(above)) above++;
        return new int[]{below, above};
    }
}
