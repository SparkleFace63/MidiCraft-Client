package com.midicraft.client.audio;

import com.midicraft.client.MidiCraftClientClient;
import com.midicraft.client.audio.CustomSoundManager;
import net.minecraft.client.Minecraft;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Plays a parsed MIDI song client-side.
 *
 * Uses DirectAudioPlayer to bypass Minecraft's pitch clamp, giving full
 * 8-octave range (MIDI 0–127) via raw OpenAL sources.
 *
 * Timing uses a daemon thread for millisecond accuracy, unaffected by TPS.
 */
public class ClientSongPlayer {

    // ── Static state ──────────────────────────────────────────────────────────

    private static volatile ClientSongPlayer current;

    /** When true, notes outside 0.5-2.0 pitch are octave-folded into range.
     *  When false, raw pitch is passed to OpenAL (full range, no folding). */
    public static volatile boolean octaveShift = false;

    public static void stop() {
        ClientSongPlayer c = current;
        if (c != null) {
            c.stopped.set(true);
            current = null;
            Minecraft.getInstance().execute(DirectAudioPlayer::stopAll);
        }
    }
    public static boolean isPlaying() {
        ClientSongPlayer c = current;
        return c != null && !c.stopped.get() && !c.paused.get();
    }
    public static boolean isPaused() {
        ClientSongPlayer c = current;
        return c != null && c.paused.get();
    }
    public static void togglePause() {
        ClientSongPlayer c = current;
        if (c == null) return;
        if (c.paused.get()) c.resume(); else c.pause();
    }
    public static UUID currentSongId() {
        ClientSongPlayer c = current; return c != null ? c.songId : null;
    }
    public static long elapsedMs() {
        ClientSongPlayer c = current;
        if (c == null || c.stopped.get()) return 0;
        if (c.paused.get()) return c.pausedElapsedMs;
        return c.pausedElapsedMs + (System.currentTimeMillis() - c.startWallMs);
    }
    public static long durationMs() {
        ClientSongPlayer c = current; return c != null ? c.totalDurationMs : 0;
    }

    // ── Instance ──────────────────────────────────────────────────────────────

    private final UUID songId;
    private final List<ParsedNote> notes;
    private final long totalDurationMs;
    private final long offsetMs;

    private final AtomicBoolean stopped = new AtomicBoolean(false);
    private final AtomicBoolean paused  = new AtomicBoolean(false);
    private volatile long startWallMs;
    private volatile long pausedElapsedMs = 0;

    public ClientSongPlayer(UUID songId, List<ParsedNote> notes,
                            long totalDurationMs, long offsetMs) {
        this.songId = songId; this.notes = notes;
        this.totalDurationMs = totalDurationMs;
        this.offsetMs = Math.max(0, offsetMs);
    }

    public void start() {
        stop();
        current = this;
        startWallMs = System.currentTimeMillis();
        Thread t = new Thread(this::run, "MidiCraft-Player");
        t.setDaemon(true);
        t.start();
    }

    private void run() {
        // NOTE: use startWallMs (instance field) not a local variable
        // so pause/resume correctly update the time reference
        int startIdx = 0;
        for (int i = 0; i < notes.size(); i++) {
            if (notes.get(i).tickMs() >= offsetMs) { startIdx = i; break; }
        }

        for (int i = startIdx; i < notes.size(); i++) {
            if (stopped.get()) return;

            while (paused.get()) {
                if (stopped.get()) return;
                try { Thread.sleep(10); } catch (InterruptedException e) { return; }
            }

            ParsedNote note = notes.get(i);
            long targetMs = note.tickMs() - offsetMs;
            // Wait for the note's time in short steps, so a pause during the wait is noticed and the
            // time reference (moved on resume) is re-read.
            while (true) {
                if (stopped.get()) return;
                if (paused.get()) {
                    try { Thread.sleep(10); } catch (InterruptedException e) { return; }
                    continue;
                }
                long now = System.currentTimeMillis() - startWallMs + pausedElapsedMs;
                long wait = targetMs - now;
                if (wait <= 0) break;
                try { Thread.sleep(Math.min(wait, 20)); } catch (InterruptedException e) { return; }
            }
            // Play right here, not on the game thread: handing notes to the game made them wait for
            // the next frame (uneven timing) and a frame hitch dropped them (the song "jumped").
            try { playNote(note); }
            catch (Exception e) { /* one bad note must not end the song */ }
        }

        try { Thread.sleep(500); } catch (InterruptedException ignored) {}
        if (current == this) {
            current = null;
            MidiCraftClientClient.channel.notifySongEnded();
        }
    }

    public void pause() {
        pausedElapsedMs += System.currentTimeMillis() - startWallMs;
        paused.set(true);
    }
    public void resume() {
        startWallMs = System.currentTimeMillis();
        paused.set(false);
    }

    private void playNote(ParsedNote note) {
        com.midicraft.client.network.ModChannel chan = MidiCraftClientClient.channel;
        // MIDI channel 10 (index 9) is drums: the key number picks the drum, not a pitch.
        boolean drum = note.channel() == 9;
        String drumInst = drum ? Instruments.drumFor(note.midiNote()) : null;
        int midiCh = note.channel(); // key into the per-track settings
        if (drum && chan != null && chan.channelMuted.containsKey(Instruments.drumKey(drumInst)))
            midiCh = Instruments.drumKey(drumInst); // song has split drum tracks

        // Default values — no track settings applied
        int   midiNote  = note.midiNote();
        float volume    = note.velocity();
        String instrumentId = drum ? Instruments.mcToSoundPath(drumInst)
                                   : DirectAudioPlayer.getSoundPath(note.program());

        // Apply track settings only if we have them AND they map to this channel.
        // Track index maps to MIDI channel ONLY if the MIDI file was exported that way.
        // We apply channel-keyed settings directly; if none exist we use raw MIDI values.
        if (chan != null && !chan.channelMuted.isEmpty()) {
            Boolean muted = chan.channelMuted.get(midiCh);
            if (Boolean.TRUE.equals(muted)) return;

            Integer transpose = drum ? null : chan.channelTranspose.get(midiCh);
            if (transpose != null) midiNote = Math.max(0, Math.min(127, midiNote + transpose));

            Float trackVol = chan.channelVolumes.get(midiCh);
            if (trackVol != null) volume = volume * trackVol;

            String channelInst = chan.channelInstruments.get(midiCh);
            // An old single "Drums" track was always set to Snare by the importer: ignore that default
            // so each drum keeps its own sound. Any other choice the admin made still applies.
            if (drum && midiCh == 9 && "SNARE".equals(channelInst)) channelInst = null;
            if (channelInst != null && !channelInst.isEmpty()) {
                if (CustomSoundManager.isCustom(channelInst)) {
                    // SF2 or OGG override
                    instrumentId = channelInst;
                } else {
                    // McInstrument name e.g. "BELL", "FLUTE" → sound event path
                    String path = mcInstToSoundPath(channelInst);
                    if (path != null) instrumentId = path;
                }
            }
        }

        volume = Math.max(0.005f, volume);

        // Each sound plays its own starting note at AL pitch 1.0 (see Instruments.referenceNote),
        // so shift by the distance from that note. Custom OGGs are taken as F#4. Drums: natural pitch.
        int ref = instrumentId.startsWith(CustomSoundManager.OGG_PREFIX) ? 66 : Instruments.referenceNote(instrumentId);
        float pitch = drum ? 1.0f : (float) Math.pow(2.0, (midiNote - ref) / 12.0);
        if (octaveShift) {
            while (pitch > 2.0f) pitch /= 2.0f;
            while (pitch < 0.5f) pitch *= 2.0f;
        }

        if (instrumentId.startsWith(CustomSoundManager.SF2_PREFIX)) {
            java.nio.file.Path sf2 = CustomSoundManager.resolveSf2File(instrumentId);
            int bank    = CustomSoundManager.getSf2Bank(instrumentId);
            int program = CustomSoundManager.getSf2Program(instrumentId);
            SoundFontPlayer.play(sf2, bank, program, midiNote, volume, note.durationMs());
        } else if (instrumentId.startsWith(CustomSoundManager.OGG_PREFIX)) {
            DirectAudioPlayer.playFile(CustomSoundManager.resolveOggFile(instrumentId), pitch, volume);
        } else {
            DirectAudioPlayer.play(instrumentId, pitch, volume);
        }
    }

    /**
     * Play a single live note immediately with the chosen instrument, at true pitch (no octave fold).
     * Used by the in-game MIDI keyboard (the performer) and by listeners receiving a nearby performance.
     * {@code instrument} is either a note-block name ("HARP", "BELL", …) or a custom "sf2:"/"ogg:" id.
     */
    public static void playLiveNote(String instrument, int midiNote, float volume) {
        volume = Math.max(0.005f, Math.min(1.0f, volume));
        float pitch = (float) Math.pow(2.0, (midiNote - 66) / 12.0);
        if (!instrument.startsWith(CustomSoundManager.SF2_PREFIX) && !instrument.startsWith(CustomSoundManager.OGG_PREFIX)) {
            String path = Instruments.mcToSoundPath(instrument);
            if (path != null) pitch = (float) Math.pow(2.0, (midiNote - Instruments.referenceNote(path)) / 12.0);
        }
        try {
            if (instrument.startsWith(CustomSoundManager.SF2_PREFIX)) {
                java.nio.file.Path sf2 = CustomSoundManager.resolveSf2File(instrument);
                int bank    = CustomSoundManager.getSf2Bank(instrument);
                int program = CustomSoundManager.getSf2Program(instrument);
                SoundFontPlayer.play(sf2, bank, program, midiNote, volume, 1500L);
            } else if (instrument.startsWith(CustomSoundManager.OGG_PREFIX)) {
                DirectAudioPlayer.playFile(CustomSoundManager.resolveOggFile(instrument), pitch, volume);
            } else {
                String path = Instruments.mcToSoundPath(instrument);
                if (path != null) DirectAudioPlayer.play(path, pitch, volume);
            }
        } catch (Exception ignored) {}
    }

    private static String mcInstToSoundPath(String name) {
        // Only map recognized note-block instrument names; return null otherwise so
        // the caller keeps the sound it already resolved from the GM program.
        for (String n : com.midicraft.client.audio.Instruments.NAMES)
            if (n.equals(name)) return com.midicraft.client.audio.Instruments.mcToSoundPath(name);
        return null;
    }
}
