package com.midicraft.client.editor;

import java.util.ArrayList;
import java.util.List;

/** One instrument lane in the editor. */
public class EditorTrack {

    // 16 preset track colors matching FL Studio-style vibrant palette
    public static final int[] TRACK_COLORS = {
        0xFF4CAF50, // green
        0xFF2196F3, // blue
        0xFFFF9800, // orange
        0xFFE91E63, // pink
        0xFF9C27B0, // purple
        0xFF00BCD4, // cyan
        0xFFFF5722, // deep orange
        0xFFFFEB3B, // yellow
        0xFF8BC34A, // light green
        0xFF3F51B5, // indigo
        0xFFFF4081, // pink accent
        0xFF00E5FF, // cyan accent
        0xFFFFD740, // amber accent
        0xFF69F0AE, // green accent
        0xFFEA80FC, // purple accent
        0xFF40C4FF, // light blue accent
    };

    public String   name;
    /** McInstrument enum name, e.g. "HARP" */
    public String   instrument;
    public int      colorArgb;
    public float    volume   = 1.0f;
    public boolean  muted    = false;
    public boolean  solo     = false;
    /** Whether ghost notes for this track are visible when another track is active. */
    public boolean  showGhost = true;
    public int      transposeOffset = 0;

    public final List<EditorNote> notes = new ArrayList<>();

    public EditorTrack(String name, String instrument, int colorArgb) {
        this.name       = name;
        this.instrument = instrument;
        this.colorArgb  = colorArgb;
    }

    /** Returns MIDI channel index (0-based) based on track index. */
    public static int midiChannel(int trackIndex) {
        // Skip channel 9 (GM drums) for non-drum tracks
        return trackIndex < 9 ? trackIndex : trackIndex + 1;
    }
}
