package com.midicraft.client.editor;

/** A single note in the editor — mutable, track-relative. */
public class EditorNote implements Cloneable {
    /** MIDI note number 0-127 (60 = Middle C). */
    public int  pitch;
    /** Start position in ticks (1 tick = 1 sub-division at PPQ). */
    public long startTick;
    /** Duration in ticks — minimum 1. */
    public long durationTicks;
    /** Velocity 0-127. */
    public int  velocity;

    public EditorNote(int pitch, long startTick, long durationTicks, int velocity) {
        this.pitch = pitch;
        this.startTick = startTick;
        this.durationTicks = Math.max(1, durationTicks);
        this.velocity = Math.max(1, Math.min(127, velocity));
    }

    @Override public EditorNote clone() {
        return new EditorNote(pitch, startTick, durationTicks, velocity);
    }

    @Override public String toString() {
        return "Note{pitch=" + pitch + ",start=" + startTick + ",dur=" + durationTicks + ",vel=" + velocity + "}";
    }
}
