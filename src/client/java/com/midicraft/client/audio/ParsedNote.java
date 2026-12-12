package com.midicraft.client.audio;
/** A single note ready for client-side playback. */
public record ParsedNote(long tickMs, int midiNote, float velocity,
                         int channel, int program, long durationMs) {
    /** Backwards-compatible constructor with default 250ms duration. */
    public ParsedNote(long tickMs, int midiNote, float velocity, int channel, int program) {
        this(tickMs, midiNote, velocity, channel, program, 250);
    }
}
