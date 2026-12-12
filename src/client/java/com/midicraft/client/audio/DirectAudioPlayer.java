package com.midicraft.client.audio;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.lwjgl.openal.AL10;
import org.lwjgl.stb.STBVorbis;
import org.lwjgl.stb.STBVorbisInfo;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class DirectAudioPlayer {

    private static final Logger LOG = LoggerFactory.getLogger("MidiCraft");
    private static final Map<String, Integer> BUFFERS = new ConcurrentHashMap<>();
    private static final List<Integer> ACTIVE_SOURCES = new ArrayList<>();

    // Scanned at first use: maps event suffix (e.g. "harp") → first matching OGG path found
    // in the sounds/block/note_block/ resource directory.
    private static final Map<String, String> NB_FILES = new ConcurrentHashMap<>();
    private static volatile boolean NB_SCANNED = false;

    private static void scanNoteBlockSounds() {
        if (NB_SCANNED) return;
        NB_SCANNED = true;
        int found = 0;
        // First try sounds.json — authoritative mapping, handles bd1/sn1 etc.
        try {
            var rm = Minecraft.getInstance().getResourceManager();
            var opt = rm.getResource(Identifier.fromNamespaceAndPath("minecraft", "sounds.json"));
            if (opt.isPresent()) {
                try (java.io.InputStreamReader rdr = new java.io.InputStreamReader(opt.get().open())) {
                    com.google.gson.JsonObject root =
                        com.google.gson.JsonParser.parseReader(rdr).getAsJsonObject();
                    for (var entry : root.entrySet()) {
                        String key = entry.getKey();
                        if (!key.startsWith("block.note_block.")) continue;
                        String suffix = key.substring("block.note_block.".length());
                        try {
                            com.google.gson.JsonArray sounds =
                                entry.getValue().getAsJsonObject().getAsJsonArray("sounds");
                            if (sounds == null || sounds.size() == 0) continue;
                            com.google.gson.JsonElement first = sounds.get(0);
                            String name = first.isJsonPrimitive()
                                ? first.getAsString()
                                : first.getAsJsonObject().get("name").getAsString();
                            // name = "block/note_block/harp1" → path = "sounds/block/note_block/harp1.ogg"
                            NB_FILES.putIfAbsent(suffix, "sounds/" + name + ".ogg");
                            found++;
                        } catch (Exception ignored) {}
                    }
                }
                LOG.info("[MidiCraft] Loaded {} note block sounds from sounds.json", found);
                return;
            }
        } catch (Exception e) {
            LOG.warn("[MidiCraft] sounds.json parse failed: {}", e.getMessage());
        }
        // Fallback: scan the directory and derive suffix from filename
        try {
            var rm = Minecraft.getInstance().getResourceManager();
            var listed = rm.listResources("sounds/block/note_block",
                id -> id.getNamespace().equals("minecraft") && id.getPath().endsWith(".ogg"));
            for (var id : listed.keySet()) {
                String base = id.getPath().substring(id.getPath().lastIndexOf('/') + 1);
                String suffix = base.replaceAll("[0-9]+\\.ogg$", "").replaceAll("\\.ogg$", "");
                NB_FILES.putIfAbsent(suffix, id.getPath());
                found++;
            }
            LOG.info("[MidiCraft] Scanned {} note block sounds from directory", found);
        } catch (Exception e) {
            LOG.warn("[MidiCraft] Note block dir scan failed: {}", e.getMessage());
        }
    }

    // ── Public API ────────────────────────────────────────────────────────────

    // Called from the music thread and the game thread: synchronized so the source list stays consistent.
    public static synchronized void play(String soundEventId, float pitch, float volume) {
        cleanupFinishedSources();
        Integer cached = BUFFERS.get(soundEventId);
        if (cached == null) {
            int buf = loadBuffer(soundEventId);
            if (buf <= 0) return;
            BUFFERS.put(soundEventId, buf);
            cached = buf;
        }
        playBuffer(cached, pitch, volume);
    }

    public static synchronized void playFile(Path oggFile, float pitch, float volume) {
        cleanupFinishedSources();
        String key = "file:" + oggFile.toAbsolutePath();
        Integer cached = BUFFERS.get(key);
        if (cached == null) {
            try {
                int buf = decodeOgg(Files.readAllBytes(oggFile));
                if (buf <= 0) return;
                BUFFERS.put(key, buf);
                cached = buf;
            } catch (Exception e) {
                LOG.error("[MidiCraft] Failed to load OGG: {}", oggFile, e);
                return;
            }
        }
        playBuffer(cached, pitch, volume);
    }

    public static synchronized void stopAll() {
        for (int src : ACTIVE_SOURCES) {
            try { AL10.alSourceStop(src); AL10.alDeleteSources(src); } catch (Exception ignored) {}
        }
        ACTIVE_SOURCES.clear();
    }

    // ── Internal ──────────────────────────────────────────────────────────────

    private static void playBuffer(int buffer, float pitch, float volume) {
        int source = AL10.alGenSources();
        if (source == 0) return;
        AL10.alSourcei (source, AL10.AL_BUFFER,          buffer);
        AL10.alSourcef (source, AL10.AL_PITCH,           Math.max(0.001f, pitch));
        AL10.alSourcef (source, AL10.AL_GAIN,            Math.max(0f, volume));
        AL10.alSourcei (source, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
        AL10.alSource3f(source, AL10.AL_POSITION,        0f, 0f, 0f);
        AL10.alSourcePlay(source);
        ACTIVE_SOURCES.add(source);
    }

    private static void cleanupFinishedSources() {
        ACTIVE_SOURCES.removeIf(src -> {
            try {
                if (AL10.alGetSourcei(src, AL10.AL_SOURCE_STATE) == AL10.AL_STOPPED) {
                    AL10.alDeleteSources(src); return true;
                }
                return false;
            } catch (Exception ignored) { return true; }
        });
    }

    /**
     * Load an OGG into an OpenAL buffer.
     * For note_block sounds, uses the authoritative NB_FILES map.
     * Falls back to dot→slash path guessing for any other sounds.
     */
    private static int loadBuffer(String soundEventId) {
        int colon = soundEventId.indexOf(':');
        if (colon < 0) return -1;
        String ns   = soundEventId.substring(0, colon); // e.g. "minecraft"
        String evt  = soundEventId.substring(colon + 1); // e.g. "block.note_block.harp"

        // Note block: use scanned directory listing
        if (evt.startsWith("block.note_block.")) {
            if (!NB_SCANNED) scanNoteBlockSounds();
            String suffix = evt.substring("block.note_block.".length());
            String scannedPath = NB_FILES.get(suffix);
            if (scannedPath != null) {
                int buf = tryLoad(ns, scannedPath);
                if (buf > 0) return buf;
                LOG.warn("[MidiCraft] tryLoad failed for {} -> {}", suffix, scannedPath);
            } else {
                LOG.warn("[MidiCraft] No sounds.json entry for suffix: {}", suffix);
            }
        }

        // Generic fallback: dot→slash + numbered suffix
        String basePath = "sounds/" + evt.replace('.', '/');
        int buf = tryLoad(ns, basePath + "1.ogg");
        if (buf > 0) return buf;
        buf = tryLoad(ns, basePath + ".ogg");
        if (buf > 0) return buf;

        LOG.warn("[MidiCraft] Could not load sound: {}", soundEventId);
        return -1;
    }

    /** Try to open a resource and decode it. Returns OpenAL buffer id > 0 on success, -1 on failure. */
    private static int tryLoad(String namespace, String path) {
        try {
            Identifier loc = Identifier.fromNamespaceAndPath(namespace, path);
            var rm = Minecraft.getInstance().getResourceManager();
            var opt = rm.getResource(loc);
            if (opt.isPresent()) {
                try (InputStream is = opt.get().open()) {
                    byte[] raw = is.readAllBytes();
                    if (raw.length > 0) return decodeOgg(raw);
                    LOG.warn("[MidiCraft] Empty OGG: {}:{}", namespace, path);
                }
            } else {
                LOG.warn("[MidiCraft] Resource not found: {}:{}", namespace, path);
            }
        } catch (Exception e) {
            LOG.warn("[MidiCraft] tryLoad exception for {}:{} - {}", namespace, path, e.getMessage());
        }
        return -1;
    }

    private static int decodeOgg(byte[] rawBytes) {
        ByteBuffer rawBuf = MemoryUtil.memAlloc(rawBytes.length);
        rawBuf.put(rawBytes).flip();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long decoder = STBVorbis.stb_vorbis_open_memory(rawBuf, stack.mallocInt(1), null);
            if (decoder == 0) { MemoryUtil.memFree(rawBuf); return -1; }
            STBVorbisInfo info = STBVorbisInfo.malloc(stack);
            STBVorbis.stb_vorbis_get_info(decoder, info);
            int channels     = info.channels();
            int sampleRate   = info.sample_rate();
            int totalSamples = STBVorbis.stb_vorbis_stream_length_in_samples(decoder);
            ShortBuffer pcm  = MemoryUtil.memAllocShort(totalSamples * channels);
            STBVorbis.stb_vorbis_get_samples_short_interleaved(decoder, channels, pcm);
            STBVorbis.stb_vorbis_close(decoder);
            int format = (channels == 1) ? AL10.AL_FORMAT_MONO16 : AL10.AL_FORMAT_STEREO16;
            int buffer = AL10.alGenBuffers();
            AL10.alBufferData(buffer, format, pcm, sampleRate);
            MemoryUtil.memFree(pcm);
            MemoryUtil.memFree(rawBuf);
            return buffer;
        }
    }

    // ── Instrument mapping ────────────────────────────────────────────────────

    public static String getSoundPath(int program) {
        return Instruments.gmToSoundPath(program);
    }
}
