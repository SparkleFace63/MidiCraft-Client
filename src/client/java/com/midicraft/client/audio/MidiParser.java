package com.midicraft.client.audio;
import javax.sound.midi.*;
import java.io.ByteArrayInputStream;
import java.util.*;

/** Parses raw .mid bytes into a list of ParsedNote events sorted by time. */
public class MidiParser {

    public static List<ParsedNote> parse(byte[] midiBytes) throws Exception {
        Sequence sequence = MidiSystem.getSequence(new ByteArrayInputStream(midiBytes));
        if (sequence.getDivisionType() != Sequence.PPQ)
            throw new IllegalArgumentException("Only PPQ MIDI files are supported.");

        int ppq = sequence.getResolution();

        // Build tempo map
        TreeMap<Long, Long> tempoMap = new TreeMap<>();
        tempoMap.put(0L, 500_000L);
        for (Track t : sequence.getTracks()) {
            for (int i = 0; i < t.size(); i++) {
                MidiEvent ev = t.get(i);
                if (ev.getMessage() instanceof MetaMessage meta && meta.getType() == 0x51) {
                    byte[] d = meta.getData();
                    long us = ((d[0]&0xFF)<<16)|((d[1]&0xFF)<<8)|(d[2]&0xFF);
                    tempoMap.put(ev.getTick(), us);
                }
            }
        }

        int[] channelProgram = new int[16];

        // Active note tracking: key=(ch<<7|note) → {startTick, velocity, program}
        Map<Integer, long[]> active = new HashMap<>();

        List<long[]> rawNotes = new ArrayList<>(); // {startTick, note, velocity, channel, program, durationTicks}

        for (Track t : sequence.getTracks()) {
            for (int i = 0; i < t.size(); i++) {
                MidiEvent ev = t.get(i);
                if (!(ev.getMessage() instanceof ShortMessage sm)) continue;
                int ch  = sm.getChannel();
                int key = (ch << 7) | sm.getData1();

                switch (sm.getCommand()) {
                    case ShortMessage.PROGRAM_CHANGE -> channelProgram[ch] = sm.getData1();
                    case ShortMessage.NOTE_ON -> {
                        int note = sm.getData1(), vel = sm.getData2();
                        if (vel > 0) {
                            // Store start tick, velocity, and program at time of note-on
                            active.put(key, new long[]{ ev.getTick(), vel, channelProgram[ch] });
                        } else {
                            // velocity=0 means note-off
                            long[] nd = active.remove(key);
                            if (nd != null)
                                rawNotes.add(new long[]{ nd[0], note, nd[1], ch, nd[2],
                                    ev.getTick() - nd[0] });
                        }
                    }
                    case ShortMessage.NOTE_OFF -> {
                        int note = sm.getData1();
                        long[] nd = active.remove(key);
                        if (nd != null)
                            rawNotes.add(new long[]{ nd[0], note, nd[1], ch, nd[2],
                                ev.getTick() - nd[0] });
                    }
                }
            }
        }

        // Any still-active notes at end of file get 1-beat duration
        for (Map.Entry<Integer, long[]> e : active.entrySet()) {
            long[] nd = e.getValue();
            int ch = (int)(e.getKey() >> 7), note = e.getKey() & 0x7F;
            rawNotes.add(new long[]{ nd[0], note, nd[1], ch, nd[2], ppq });
        }

        List<ParsedNote> notes = new ArrayList<>();
        for (long[] r : rawNotes) {
            long startMs = ticksToMs(r[0],      ppq, tempoMap);
            long endMs   = ticksToMs(r[0]+r[5], ppq, tempoMap);
            long durMs   = Math.max(50, endMs - startMs);
            notes.add(new ParsedNote(startMs, (int)r[1], (int)r[2]/127.0f,
                (int)r[3], (int)r[4], durMs));
        }
        notes.sort(Comparator.comparingLong(ParsedNote::tickMs));
        return notes;
    }

    private static long ticksToMs(long tick, int ppq, TreeMap<Long,Long> tempoMap) {
        double realUs=0.0; long prevTick=0, prevTempo=500_000L;
        for (Map.Entry<Long,Long> e : tempoMap.entrySet()) {
            if (e.getKey()>=tick) break;
            realUs+=(e.getKey()-prevTick)*(prevTempo/(double)ppq);
            prevTick=e.getKey(); prevTempo=e.getValue();
        }
        realUs+=(tick-prevTick)*(prevTempo/(double)ppq);
        return (long)(realUs/1000.0);
    }
}
