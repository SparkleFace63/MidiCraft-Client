package com.midicraft.client.editor;

import javax.sound.midi.*;
import java.io.*;

/** Converts a .mid file (as bytes) into an EditorSong for editing. */
public class MidiImporter {

    public static EditorSong importFrom(String name, byte[] midiBytes) throws Exception {
        Sequence seq = MidiSystem.getSequence(new ByteArrayInputStream(midiBytes));
        EditorSong song = new EditorSong(name);
        song.tracks.clear(); // remove default track

        int ppq = seq.getResolution();
        double scale = (double) EditorSong.PPQ / ppq; // rescale ticks

        for (Track track : seq.getTracks()) {
            if (song.tracks.size() >= EditorSong.MAX_TRACKS) break;

            // Detect channel from NOTE_ON events
            int ch = -1;
            String trackName = "Track " + (song.tracks.size() + 1);
            int program = 0;
            java.util.Map<Integer, long[]> active = new java.util.HashMap<>(); // key -> {startTick, velocity}
            java.util.List<EditorNote> notes = new java.util.ArrayList<>();

            for (int i = 0; i < track.size(); i++) {
                MidiEvent ev   = track.get(i);
                MidiMessage msg = ev.getMessage();
                long tick = (long)(ev.getTick() * scale);

                if (msg instanceof MetaMessage mm) {
                    if (mm.getType() == 0x03) { // Track Name
                        trackName = new String(mm.getData(),
                            java.nio.charset.StandardCharsets.UTF_8).trim();
                    } else if (mm.getType() == 0x51 && mm.getData().length >= 3) {
                        byte[] d = mm.getData();
                        int mpb = ((d[0] & 0xFF) << 16) | ((d[1] & 0xFF) << 8) | (d[2] & 0xFF);
                        song.bpm = Math.max(1, 60_000_000 / mpb);
                    } else if (mm.getType() == 0x58 && mm.getData().length >= 2) {
                        song.timeSigNum = mm.getData()[0] & 0xFF;
                        song.timeSigDen = 1 << (mm.getData()[1] & 0xFF);
                    }
                } else if (msg instanceof ShortMessage sm) {
                    if (sm.getCommand() == ShortMessage.PROGRAM_CHANGE) {
                        if (ch == -1) ch = sm.getChannel();
                        program = sm.getData1();
                    } else if (sm.getCommand() == ShortMessage.NOTE_ON && sm.getData2() > 0) {
                        if (ch == -1) ch = sm.getChannel();
                        int key = sm.getChannel() * 128 + sm.getData1();
                        active.put(key, new long[]{ tick, sm.getData2() });
                    } else if (sm.getCommand() == ShortMessage.NOTE_OFF
                            || (sm.getCommand() == ShortMessage.NOTE_ON && sm.getData2() == 0)) {
                        int key = sm.getChannel() * 128 + sm.getData1();
                        long[] start = active.remove(key);
                        if (start != null) {
                            long dur = Math.max(1, tick - start[0]);
                            notes.add(new EditorNote(sm.getData1(), start[0], dur, (int) start[1]));
                        }
                    }
                }
            }

            if (notes.isEmpty() && ch == -1) continue; // empty / meta-only track

            int idx = song.tracks.size();
            String inst = com.midicraft.client.audio.Instruments.gmToMc(program);
            EditorTrack et = new EditorTrack(trackName, inst,
                EditorTrack.TRACK_COLORS[idx % 16]);
            et.notes.addAll(notes);
            song.tracks.add(et);
        }

        if (song.tracks.isEmpty()) song.addTrack("Ch 1 \u2013 Harp", "HARP");
        return song;
    }
}
