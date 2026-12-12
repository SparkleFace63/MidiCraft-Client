package com.midicraft.client.audio;

import net.fabricmc.loader.api.FabricLoader;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Manages custom client-side sounds for track instrument overrides.
 *
 * Scans:
 *   .minecraft/midicraft/soundfonts/   → .sf2 files
 *   .minecraft/midicraft/custom_sounds/ → .ogg files
 *
 * Track overrides are saved to:
 *   .minecraft/midicraft/track_overrides.json
 *
 * Instrument ID format:
 *   "HARP"                      → built-in note block sound
 *   "sf2:MyFont.sf2:0:40"       → SF2 file, bank 0, program 40
 *   "ogg:mycustom.ogg"          → custom OGG file (pitch-shifted)
 */
public class CustomSoundManager {
    private static final Logger LOG = LoggerFactory.getLogger("MidiCraft");


    public static final String SF2_PREFIX = "sf2:";
    public static final String OGG_PREFIX = "ogg:";

    private static Path SOUNDFONTS_DIR;
    private static Path CUSTOM_OGG_DIR;
    private static Path OVERRIDES_FILE;

    /** All available SF2 entries — each is "sf2:filename.sf2:bank:program" */
    private static final List<String> SF2_ENTRIES    = new ArrayList<>();
    /** All available custom OGG entries — each is "ogg:filename.ogg" */
    private static final List<String> CUSTOM_ENTRIES = new ArrayList<>();

    /** Track UUID (as String) → instrument ID override */
    private static final Map<String, String> OVERRIDES = new HashMap<>();

    // ── Init ──────────────────────────────────────────────────────────────────

    public static void init() {
        Path base = FabricLoader.getInstance().getGameDir().resolve("midicraft");
        SOUNDFONTS_DIR  = base.resolve("soundfonts");
        CUSTOM_OGG_DIR  = base.resolve("custom_sounds");
        OVERRIDES_FILE  = base.resolve("track_overrides.json");
        try {
            Files.createDirectories(SOUNDFONTS_DIR);
            Files.createDirectories(CUSTOM_OGG_DIR);
            // Write README files so users know what to put there
            writeReadme(SOUNDFONTS_DIR.resolve("README.txt"),
                "Place .sf2 SoundFont files here.\nThey will appear in the MidiCraft track instrument list.");
            writeReadme(CUSTOM_OGG_DIR.resolve("README.txt"),
                "Place .ogg sound files here.\nThey will appear in the MidiCraft track instrument list as custom sounds.");
        } catch (IOException e) {
            LOG.warn(String.valueOf("[MidiCraft] Could not create sound dirs: " + e.getMessage()));
        }
        loadOverrides();
        scan();
    }

    private static void writeReadme(Path p, String text) throws IOException {
        if (!Files.exists(p)) Files.writeString(p, text);
    }

    /** Save a soundfont/ogg received from the server, then rescan so it's usable. */
    public static void saveSharedSoundfont(String filename, boolean isOgg, byte[] data) {
        try {
            String safe = filename.replaceAll("[\\\\/]", "_");
            Path dir = isOgg ? CUSTOM_OGG_DIR : SOUNDFONTS_DIR;
            Files.write(dir.resolve(safe), data);
            scan();
            LOG.info(String.valueOf("[MidiCraft] Received shared soundfont: " + safe));
        } catch (IOException e) {
            LOG.warn(String.valueOf("[MidiCraft] Failed to save soundfont " + filename + ": " + e.getMessage()));
        }
    }

    /** Local .sf2/.ogg filenames (for the upload UI). */
    public static java.util.List<String> localSoundfontFiles() {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (Path dir : new Path[]{SOUNDFONTS_DIR, CUSTOM_OGG_DIR}) {
            if (dir == null) continue;
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
                for (Path p : ds) {
                    String n = p.getFileName().toString();
                    String l = n.toLowerCase();
                    if (l.endsWith(".sf2") || l.endsWith(".ogg")) out.add(n);
                }
            } catch (IOException ignored) {}
        }
        return out;
    }

    /** Read a local soundfont file's bytes (for upload). */
    public static byte[] readLocalSoundfont(String filename) throws IOException {
        Path dir = filename.toLowerCase().endsWith(".ogg") ? CUSTOM_OGG_DIR : SOUNDFONTS_DIR;
        return Files.readAllBytes(dir.resolve(filename));
    }

    /** Rescan soundfonts and custom_sounds directories. */
    public static void scan() {
        SF2_ENTRIES.clear();
        CUSTOM_ENTRIES.clear();

        // Scan SF2 files — enumerate patches from each
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(SOUNDFONTS_DIR, "*.sf2")) {
            for (Path p : ds) {
                String fname = p.getFileName().toString();
                // Add some common patches - full enumeration requires loading which is slow
                // Just add the file with patch 0:0 (General MIDI default)
                // Users can pick bank/program via expanded UI
                SF2_ENTRIES.add(SF2_PREFIX + fname + ":0:0");
                LOG.info(String.valueOf("[MidiCraft] Found SF2: " + fname));
            }
        } catch (IOException e) {
            LOG.warn(String.valueOf("[MidiCraft] SF2 scan error: " + e.getMessage()));
        }

        // Scan custom OGG files
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(CUSTOM_OGG_DIR, "*.ogg")) {
            for (Path p : ds) {
                String fname = p.getFileName().toString();
                CUSTOM_ENTRIES.add(OGG_PREFIX + fname);
                LOG.info(String.valueOf("[MidiCraft] Found custom OGG: " + fname));
            }
        } catch (IOException e) {
            LOG.warn(String.valueOf("[MidiCraft] OGG scan error: " + e.getMessage()));
        }
    }

    // ── Override persistence ──────────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    public static void loadOverrides() {
        OVERRIDES.clear();
        if (!Files.exists(OVERRIDES_FILE)) return;
        try {
            String json = Files.readString(OVERRIDES_FILE);
            // Simple JSON object parser (no external lib needed)
            json = json.trim().replaceAll("^\\{|\\}$", "");
            for (String pair : json.split(",")) {
                pair = pair.trim();
                if (pair.isEmpty()) continue;
                String[] kv = pair.split(":", 2);
                if (kv.length == 2) {
                    String key = kv[0].trim().replaceAll("\"", "");
                    String val = kv[1].trim().replaceAll("\"", "");
                    OVERRIDES.put(key, val);
                }
            }
        } catch (Exception e) {
            LOG.warn(String.valueOf("[MidiCraft] Failed to load overrides: " + e.getMessage()));
        }
    }

    public static void saveOverrides() {
        try {
            StringBuilder sb = new StringBuilder("{\n");
            boolean first = true;
            for (Map.Entry<String, String> e : OVERRIDES.entrySet()) {
                if (!first) sb.append(",\n");
                sb.append("  \"").append(e.getKey()).append("\": \"")
                  .append(e.getValue()).append("\"");
                first = false;
            }
            sb.append("\n}");
            Files.writeString(OVERRIDES_FILE, sb.toString());
        } catch (IOException e) {
            LOG.warn(String.valueOf("[MidiCraft] Failed to save overrides: " + e.getMessage()));
        }
    }

    /** Get the effective instrument for a track (override or original). */
    public static String getEffective(String trackId, String serverInstrument) {
        return OVERRIDES.getOrDefault(trackId, serverInstrument);
    }

    /** Set a client-side instrument override for a track. */
    public static void setOverride(String trackId, String instrumentId) {
        OVERRIDES.put(trackId, instrumentId);
        saveOverrides();
    }

    /** Remove override, reverting to server instrument. */
    public static void clearOverride(String trackId) {
        OVERRIDES.remove(trackId);
        saveOverrides();
    }

    /** Whether a track has a client-side override. */
    public static boolean hasOverride(String trackId) {
        return OVERRIDES.containsKey(trackId);
    }

    // ── Accessors ─────────────────────────────────────────────────────────────

    public static List<String> getSf2Entries()     { return Collections.unmodifiableList(SF2_ENTRIES); }
    public static List<String> getCustomEntries()  { return Collections.unmodifiableList(CUSTOM_ENTRIES); }
    public static Path getSoundfontsDir()          { return SOUNDFONTS_DIR; }
    public static Path getCustomOggDir()           { return CUSTOM_OGG_DIR; }

    public static Path resolveSf2File(String instrumentId) {
        // "sf2:filename.sf2:bank:program" → file
        String[] parts = instrumentId.substring(SF2_PREFIX.length()).split(":");
        return SOUNDFONTS_DIR.resolve(parts[0]);
    }

    public static int getSf2Bank(String instrumentId) {
        String[] parts = instrumentId.substring(SF2_PREFIX.length()).split(":");
        return parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
    }

    public static int getSf2Program(String instrumentId) {
        String[] parts = instrumentId.substring(SF2_PREFIX.length()).split(":");
        return parts.length > 2 ? Integer.parseInt(parts[2]) : 0;
    }

    public static Path resolveOggFile(String instrumentId) {
        return CUSTOM_OGG_DIR.resolve(instrumentId.substring(OGG_PREFIX.length()));
    }

    /** Human-readable display name for any instrument ID. */
    public static String displayName(String id) {
        if (id == null) return "None";
        if (id.startsWith(SF2_PREFIX)) {
            String[] p = id.substring(SF2_PREFIX.length()).split(":");
            return "\uD83C\uDFB9 " + p[0].replace(".sf2", "")
                + (p.length > 2 ? " B" + p[1] + ":P" + p[2] : "");
        }
        if (id.startsWith(OGG_PREFIX)) {
            return "\uD83D\uDD0A " + id.substring(OGG_PREFIX.length()).replace(".ogg", "");
        }
        // Built-in — use TrackEditScreen display names
        return id;
    }

    /** Is this a custom (non-built-in) instrument? */
    public static boolean isCustom(String id) {
        return id != null && (id.startsWith(SF2_PREFIX) || id.startsWith(OGG_PREFIX));
    }
}
