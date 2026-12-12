package com.midicraft.client.editor;

import javax.sound.midi.*;
import java.io.*;

/** Converts an EditorSong to standard MIDI (.mid) bytes. */
public class MidiExporter {

    /** Export respecting solo/mute flags — for in-editor playback preview. */
    public static byte[] exportForPlayback(EditorSong song) throws Exception {
        boolean anySolo = song.tracks.stream().anyMatch(t -> t.solo);
        // Temporarily mute tracks that should be silent during playback
        boolean[] wasMuted = new boolean[song.tracks.size()];
        for (int i = 0; i < song.tracks.size(); i++) {
            wasMuted[i] = song.tracks.get(i).muted;
            if (anySolo && !song.tracks.get(i).solo) song.tracks.get(i).muted = true;
        }
        byte[] result = export(song);
        // Restore mute state
        for (int i = 0; i < song.tracks.size(); i++) song.tracks.get(i).muted = wasMuted[i];
        return result;
    }

    public static byte[] export(EditorSong song) throws Exception {
        Sequence seq = new Sequence(Sequence.PPQ, EditorSong.PPQ);

        // Track 0 — tempo + time signature meta events
        Track meta = seq.createTrack();
        // Tempo (microseconds per beat)
        int mpb = 60_000_000 / song.bpm;
        byte[] tempoData = {
            (byte)((mpb >> 16) & 0xFF),
            (byte)((mpb >>  8) & 0xFF),
            (byte)( mpb        & 0xFF)
        };
        meta.add(new MidiEvent(new MetaMessage(0x51, tempoData, 3), 0));
        // Time signature
        byte[] tsData = {
            (byte) song.timeSigNum,
            (byte) log2(song.timeSigDen),
            24, 8
        };
        meta.add(new MidiEvent(new MetaMessage(0x58, tsData, 4), 0));
        // End of track
        meta.add(new MidiEvent(new MetaMessage(0x2F, new byte[0], 0), seq.getTickLength()));

        // One MIDI track per EditorTrack
        for (int ti = 0; ti < song.tracks.size(); ti++) {
            EditorTrack t = song.tracks.get(ti);
            Track track   = seq.createTrack();
            int ch        = EditorTrack.midiChannel(ti);

            // Track name meta
            byte[] nameBytes = t.name.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            track.add(new MidiEvent(new MetaMessage(0x03, nameBytes, nameBytes.length), 0));

            // Program change — canonical McInstrument -> GM program (shared with server)
            int prog = com.midicraft.client.audio.Instruments.mcToGm(t.instrument);
            ShortMessage pc = new ShortMessage();
            pc.setMessage(ShortMessage.PROGRAM_CHANGE, ch, prog, 0);
            track.add(new MidiEvent(pc, 0));

            // Notes
            for (EditorNote n : t.notes) {
                if (t.muted) continue;
                int midiNote = Math.max(0, Math.min(127, n.pitch + t.transposeOffset));
                int vel      = (int)(n.velocity * t.volume);
                vel = Math.max(1, Math.min(127, vel));

                ShortMessage on  = new ShortMessage();
                ShortMessage off = new ShortMessage();
                on .setMessage(ShortMessage.NOTE_ON,  ch, midiNote, vel);
                off.setMessage(ShortMessage.NOTE_OFF, ch, midiNote, 0);
                track.add(new MidiEvent(on,  n.startTick));
                track.add(new MidiEvent(off, n.startTick + n.durationTicks));
            }

            // End of track
            long last = t.notes.stream().mapToLong(n -> n.startTick + n.durationTicks)
                .max().orElse(song.ticksPerBar());
            track.add(new MidiEvent(new MetaMessage(0x2F, new byte[0], 0), last));
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        MidiSystem.write(seq, 1, out);
        return out.toByteArray();
    }

    private static int log2(int n) {
        int v = 0; while (n > 1) { n >>= 1; v++; } return v;
    }
}
