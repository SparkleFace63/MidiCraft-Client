package com.midicraft.client.data;
import net.fabricmc.loader.api.FabricLoader;
import java.io.*;
import java.nio.file.*;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SongCache {
    private static final Logger LOG = LoggerFactory.getLogger("MidiCraft");
    private static Path CACHE_DIR;

    public static void init() {
        CACHE_DIR = FabricLoader.getInstance().getGameDir().resolve("midicraft_cache");
        try { Files.createDirectories(CACHE_DIR); }
        catch (IOException e) { LOG.warn("[MidiCraft] Could not create cache dir: {}", e.getMessage()); }
    }

    public static byte[] get(UUID songId) {
        Path file = CACHE_DIR.resolve(songId + ".mid");
        if (!Files.exists(file)) return null;
        try { return Files.readAllBytes(file); } catch (IOException e) { return null; }
    }

    public static void put(UUID songId, byte[] data) {
        try { Files.write(CACHE_DIR.resolve(songId + ".mid"), data); }
        catch (IOException e) { LOG.warn("[MidiCraft] Could not cache song {}: {}", songId, e.getMessage()); }
    }

    public static boolean has(UUID songId) {
        return CACHE_DIR != null && Files.exists(CACHE_DIR.resolve(songId + ".mid"));
    }
}
