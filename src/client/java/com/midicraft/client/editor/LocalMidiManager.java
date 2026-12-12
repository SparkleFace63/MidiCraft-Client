package com.midicraft.client.editor;

import com.google.gson.*;
import net.fabricmc.loader.api.FabricLoader;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Manages local MIDI files in .minecraft/midicraft/local_midi/.
 * Each file is stored as <name>.mid alongside a <name>.meta.json
 * that maps the filename to a stable UUID for undo-history lookup.
 */
public class LocalMidiManager {

    private static Path MIDI_DIR;
    /** name → UUID mapping, loaded at startup */
    private static final Map<String, UUID> NAME_TO_UUID = new LinkedHashMap<>();

    public static void init() {
        MIDI_DIR = FabricLoader.getInstance().getGameDir()
            .resolve("midicraft").resolve("local_midi");
        try { Files.createDirectories(MIDI_DIR); } catch (IOException ignored) {}
        loadIndex();
    }

    public static Path getMidiDir() { return MIDI_DIR; }

    // ── File listing ──────────────────────────────────────────────────────────

    /** Returns all local MIDI names (without extension), sorted. */
    public static List<String> listNames() {
        List<String> names = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(MIDI_DIR, "*.mid")) {
            for (Path p : ds) {
                String fn = p.getFileName().toString();
                names.add(fn.substring(0, fn.length() - 4));
            }
        } catch (IOException ignored) {}
        Collections.sort(names);
        return names;
    }

    public static boolean nameExistsLocally(String name) {
        return Files.exists(MIDI_DIR.resolve(name + ".mid"));
    }

    // ── UUID lookup ───────────────────────────────────────────────────────────

    /** Returns the UUID for this song, creating one if needed. */
    public static UUID uuidFor(String name) {
        return NAME_TO_UUID.computeIfAbsent(name, n -> {
            UUID id = UUID.randomUUID();
            saveIndex();
            return id;
        });
    }

    // ── Save / load MIDI bytes ─────────────────────────────────────────────────

    public static void save(String name, byte[] midiBytes) throws IOException {
        Files.write(MIDI_DIR.resolve(name + ".mid"), midiBytes);
        uuidFor(name); // ensure UUID exists
        saveIndex();
    }

    public static byte[] load(String name) throws IOException {
        return Files.readAllBytes(MIDI_DIR.resolve(name + ".mid"));
    }

    public static void delete(String name) throws IOException {
        Files.deleteIfExists(MIDI_DIR.resolve(name + ".mid"));
        // Capture the UUID BEFORE removing it, so we delete the correct history file
        // and don't accidentally mint a new UUID via uuidFor().
        UUID id = NAME_TO_UUID.remove(name);
        saveIndex();
        if (id != null) {
            Path hist = FabricLoader.getInstance().getGameDir()
                .resolve("midicraft").resolve("editor_history")
                .resolve(id + ".json");
            Files.deleteIfExists(hist);
        }
    }

    public static void rename(String oldName, String newName) throws IOException {
        Files.move(MIDI_DIR.resolve(oldName + ".mid"),
                   MIDI_DIR.resolve(newName + ".mid"),
                   StandardCopyOption.REPLACE_EXISTING);
        UUID id = NAME_TO_UUID.remove(oldName);
        if (id != null) NAME_TO_UUID.put(newName, id);
        saveIndex();
    }

    // ── Index persistence ─────────────────────────────────────────────────────

    private static void loadIndex() {
        Path idx = MIDI_DIR.resolve(".index.json");
        if (!Files.exists(idx)) return;
        try {
            JsonObject obj = JsonParser.parseString(Files.readString(idx)).getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : obj.entrySet())
                NAME_TO_UUID.put(e.getKey(), UUID.fromString(e.getValue().getAsString()));
        } catch (Exception ignored) {}
    }

    private static void saveIndex() {
        JsonObject obj = new JsonObject();
        for (Map.Entry<String, UUID> e : NAME_TO_UUID.entrySet())
            obj.addProperty(e.getKey(), e.getValue().toString());
        try { Files.writeString(MIDI_DIR.resolve(".index.json"), obj.toString()); }
        catch (IOException ignored) {}
    }
}
