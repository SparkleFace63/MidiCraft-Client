package com.midicraft.client.audio;

import javax.sound.midi.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Polyphonic SF2 playback.
 *
 * Each SF2 file gets its OWN dedicated Synthesizer instance so instruments
 * from different SF2 files never collide in the same bank/program namespace.
 *
 * Each synthesizer gets 14 MIDI channels for polyphony (skip ch9=drums, ch15).
 */
public class SoundFontPlayer {
    private static final Logger LOG = LoggerFactory.getLogger("MidiCraft");


    private static final int[] POLY_CH = {0,1,2,3,4,5,6,7,8,10,11,12,13,14};

    /** Per-SF2-file state. */
    private static class SynthState {
        final Synthesizer synth;
        final AtomicInteger roundRobin = new AtomicInteger(0);
        final int[] channelProgram = new int[16];

        SynthState(Synthesizer synth) {
            this.synth = synth;
            java.util.Arrays.fill(channelProgram, -1);
        }
    }

    /** Absolute SF2 path → dedicated synthesizer state. */
    private static final Map<String, SynthState> SYNTHS = new ConcurrentHashMap<>();
    /** Soundbank cache. */
    private static final Map<String, Soundbank> BANKS = new ConcurrentHashMap<>();

    // ── Public API ────────────────────────────────────────────────────────────

    public static void play(Path sf2Path, int bank, int program, int midiNote, float volume) {
        play(sf2Path, bank, program, midiNote, volume, 400);
    }

    public static void play(Path sf2Path, int bank, int program, int midiNote,
                            float volume, long durationMs) {
        SynthState state = getState(sf2Path);
        if (state == null) return;
        Synthesizer s = state.synth;

        MidiChannel[] channels = s.getChannels();
        if (channels == null) return;

        int slot = state.roundRobin.getAndIncrement() % POLY_CH.length;
        int chIdx = POLY_CH[slot];
        MidiChannel ch = channels[chIdx];
        if (ch == null) return;

        if (state.channelProgram[chIdx] != program) {
            ch.controlChange(0,  bank >> 7);
            ch.controlChange(32, bank & 0x7F);
            ch.programChange(program);
            state.channelProgram[chIdx] = program;
        }

        int vel = Math.max(1, Math.min(127, (int)(volume * 127)));
        final int note = Math.max(0, Math.min(127, midiNote));
        ch.noteOn(note, vel);

        final long delay = Math.max(50, durationMs);
        Thread t = new Thread(() -> {
            try { Thread.sleep(delay); } catch (InterruptedException ignored) {}
            try { ch.noteOff(note); } catch (Exception ignored) {}
        }, "SF2-Off");
        t.setDaemon(true);
        t.start();
    }

    public static void allNotesOff() {
        for (SynthState st : SYNTHS.values()) {
            if (!st.synth.isOpen()) continue;
            for (MidiChannel ch : st.synth.getChannels())
                if (ch != null) try { ch.allNotesOff(); } catch (Exception ignored) {}
        }
    }

    public static void close() {
        for (SynthState st : SYNTHS.values())
            try { if (st.synth.isOpen()) st.synth.close(); } catch (Exception ignored) {}
        SYNTHS.clear();
        BANKS.clear();
    }

    // ── Internal ──────────────────────────────────────────────────────────────

    private static SynthState getState(Path sf2Path) {
        String key = sf2Path.toAbsolutePath().toString();
        return SYNTHS.computeIfAbsent(key, k -> {
            try {
                Soundbank sb = loadSoundbank(sf2Path);
                Synthesizer synth = MidiSystem.getSynthesizer();
                synth.open();
                if (sb != null) {
                    // Load only this SF2's instruments — each synth is dedicated to one file
                    try { synth.unloadAllInstruments(synth.getDefaultSoundbank()); }
                    catch (Exception ignored) {}
                    synth.loadAllInstruments(sb);
                }
                return new SynthState(synth);
            } catch (Exception e) {
                LOG.warn(String.valueOf("[MidiCraft-SF2] Cannot init synth for "
                    + sf2Path.getFileName() + ": " + e.getMessage()));
                return null;
            }
        });
    }

    private static Soundbank loadSoundbank(Path sf2Path) {
        String key = sf2Path.toAbsolutePath().toString();
        return BANKS.computeIfAbsent(key, k -> {
            try {
                return MidiSystem.getSoundbank(sf2Path.toFile());
            } catch (IOException | InvalidMidiDataException e) {
                LOG.warn(String.valueOf("[MidiCraft-SF2] Cannot load "
                    + sf2Path.getFileName() + ": " + e.getMessage()));
                return null;
            }
        });
    }

    public static java.util.List<String[]> listInstruments(Path sf2Path) {
        java.util.List<String[]> result = new java.util.ArrayList<>();
        try {
            Soundbank sb = MidiSystem.getSoundbank(sf2Path.toFile());
            String fname = sf2Path.getFileName().toString();
            for (Instrument inst : sb.getInstruments()) {
                Patch p = inst.getPatch();
                String id = CustomSoundManager.SF2_PREFIX + fname + ":" + p.getBank() + ":" + p.getProgram();
                result.add(new String[]{ id, inst.getName() });
            }
        } catch (Exception e) {
            LOG.warn(String.valueOf("[MidiCraft-SF2] Cannot list: " + e.getMessage()));
        }
        return result;
    }
}
