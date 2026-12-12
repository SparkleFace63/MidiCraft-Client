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

        // Every track's events in time order, so an instrument change takes effect when it happens.
        // At the same tick: note-offs first, then instrument changes, then note-ons.
        List<MidiEvent> events = new ArrayList<>();
        for (Track t : sequence.getTracks())
            for (int i = 0; i < t.size(); i++)
                if (t.get(i).getMessage() instanceof ShortMessage) events.add(t.get(i));
        events.sort(Comparator.comparingLong(MidiEvent::getTick).thenComparingInt(MidiParser::orderAtSameTick));

        // Sounding notes per (channel, key). A list, so a key struck again before it's released
        // keeps both notes; each release ends the oldest one. Entry: {startTick, velocity, program}
        Map<Integer, Deque<long[]>> active = new HashMap<>();
        List<long[]> rawNotes = new ArrayList<>(); // {startTick, note, velocity, channel, program, durationTicks}

        for (MidiEvent ev : events) {
            ShortMessage sm = (ShortMessage) ev.getMessage();
            int ch  = sm.getChannel();
            int cmd = sm.getCommand();
            int key = (ch << 7) | sm.getData1();
            if (cmd == ShortMessage.PROGRAM_CHANGE) { channelProgram[ch] = sm.getData1(); continue; }
            boolean on  = cmd == ShortMessage.NOTE_ON && sm.getData2() > 0;
            boolean off = cmd == ShortMessage.NOTE_OFF || (cmd == ShortMessage.NOTE_ON && sm.getData2() == 0);
            if (on) {
                active.computeIfAbsent(key, k -> new ArrayDeque<>())
                      .addLast(new long[]{ ev.getTick(), sm.getData2(), channelProgram[ch] });
            } else if (off) {
                Deque<long[]> q = active.get(key);
                long[] nd = (q == null) ? null : q.pollFirst();
                if (nd != null)
                    rawNotes.add(new long[]{ nd[0], sm.getData1(), nd[1], ch, nd[2], ev.getTick() - nd[0] });
            }
        }

        // Any still-sounding notes at the end of the file get a 1-beat duration
        for (Map.Entry<Integer, Deque<long[]>> e : active.entrySet()) {
            int ch = e.getKey() >> 7, note = e.getKey() & 0x7F;
            for (long[] nd : e.getValue())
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

    private static int orderAtSameTick(MidiEvent e) {
        ShortMessage sm = (ShortMessage) e.getMessage();
        int cmd = sm.getCommand();
        if (cmd == ShortMessage.NOTE_OFF || (cmd == ShortMessage.NOTE_ON && sm.getData2() == 0)) return 0;
        if (cmd == ShortMessage.PROGRAM_CHANGE) return 1;
        return 2;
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
