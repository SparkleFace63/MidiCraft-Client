package com.midicraft.client.editor;

import com.google.gson.*;
import net.fabricmc.loader.api.FabricLoader;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Per-song undo/redo history. Each step is a complete snapshot of all tracks
 * (notes + settings), stored as compact JSON. Capped at 100 steps.
 * Persisted to .minecraft/midicraft/editor_history/<songUUID>.json.
 */
public class UndoHistory {

    private static final int MAX_STEPS = 100;
    private static Path HISTORY_DIR;

    public static void init() {
        HISTORY_DIR = FabricLoader.getInstance().getGameDir()
            .resolve("midicraft").resolve("editor_history");
        try { Files.createDirectories(HISTORY_DIR); } catch (IOException ignored) {}
    }

    private final UUID songId;
    private final Deque<String> past   = new ArrayDeque<>(); // older states
    private final Deque<String> future = new ArrayDeque<>(); // undone states
    private String current;

    public UndoHistory(UUID songId, EditorSong song) {
        this.songId  = songId;
        this.current = serialize(song);
        load();
    }

    /** Call after every user action (note add, delete, move, resize, etc.). */
    public void push(EditorSong song) {
        past.addLast(current);
        if (past.size() > MAX_STEPS) past.removeFirst();
        future.clear();
        current = serialize(song);
        save();
    }

    public boolean canUndo() { return !past.isEmpty(); }
    public boolean canRedo() { return !future.isEmpty(); }

    /** Undo: restores previous state into song, returns true if successful. */
    public boolean undo(EditorSong song) {
        if (past.isEmpty()) return false;
        future.addFirst(current);
        current = past.removeLast();
        deserialize(current, song);
        save();
        return true;
    }

    /** Redo: re-applies an undone state. */
    public boolean redo(EditorSong song) {
        if (future.isEmpty()) return false;
        past.addLast(current);
        current = future.removeFirst();
        deserialize(current, song);
        save();
        return true;
    }

    // ── Serialization ─────────────────────────────────────────────────────────

    private static String serialize(EditorSong song) {
        JsonObject root = new JsonObject();
        root.addProperty("bpm",    song.bpm);
        root.addProperty("tsNum",  song.timeSigNum);
        root.addProperty("tsDen",  song.timeSigDen);
        JsonArray tracks = new JsonArray();
        for (EditorTrack t : song.tracks) {
            JsonObject tj = new JsonObject();
            tj.addProperty("name",       t.name);
            tj.addProperty("instrument", t.instrument);
            tj.addProperty("volume",     t.volume);
            tj.addProperty("muted",      t.muted);
            tj.addProperty("transpose",  t.transposeOffset);
            tj.addProperty("ghost",      t.showGhost);
            JsonArray notes = new JsonArray();
            for (EditorNote n : t.notes) {
                JsonArray na = new JsonArray();
                na.add(n.pitch); na.add(n.startTick); na.add(n.durationTicks); na.add(n.velocity);
                notes.add(na);
            }
            tj.add("notes", notes);
            tracks.add(tj);
        }
        root.add("tracks", tracks);
        return root.toString();
    }

    private static void deserialize(String json, EditorSong song) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        song.bpm        = root.get("bpm").getAsInt();
        song.timeSigNum = root.get("tsNum").getAsInt();
        song.timeSigDen = root.get("tsDen").getAsInt();
        JsonArray tracks = root.getAsJsonArray("tracks");
        song.tracks.clear();
        for (JsonElement te : tracks) {
            JsonObject tj = te.getAsJsonObject();
            int idx = song.tracks.size();
            EditorTrack t = new EditorTrack(
                tj.get("name").getAsString(),
                tj.get("instrument").getAsString(),
                EditorTrack.TRACK_COLORS[idx % 16]);
            t.volume         = tj.get("volume").getAsFloat();
            t.muted          = tj.get("muted").getAsBoolean();
            t.transposeOffset= tj.get("transpose").getAsInt();
            t.showGhost      = tj.get("ghost").getAsBoolean();
            for (JsonElement ne : tj.getAsJsonArray("notes")) {
                JsonArray na = ne.getAsJsonArray();
                t.notes.add(new EditorNote(na.get(0).getAsInt(), na.get(1).getAsLong(),
                    na.get(2).getAsLong(), na.get(3).getAsInt()));
            }
            song.tracks.add(t);
        }
    }

    // ── File persistence ──────────────────────────────────────────────────────

    private void save() {
        if (HISTORY_DIR == null) return;
        try {
            JsonObject file = new JsonObject();
            JsonArray pastArr = new JsonArray();
            for (String s : past) pastArr.add(s);
            JsonArray futArr  = new JsonArray();
            for (String s : future) futArr.add(s);
            file.addProperty("current", current);
            file.add("past",   pastArr);
            file.add("future", futArr);
            Files.writeString(HISTORY_DIR.resolve(songId + ".json"), file.toString());
        } catch (IOException ignored) {}
    }

    private void load() {
        if (HISTORY_DIR == null) return;
        Path p = HISTORY_DIR.resolve(songId + ".json");
        if (!Files.exists(p)) return;
        try {
            JsonObject file = JsonParser.parseString(Files.readString(p)).getAsJsonObject();
            current = file.get("current").getAsString();
            past.clear(); future.clear();
            for (JsonElement e : file.getAsJsonArray("past"))   past.addLast(e.getAsString());
            for (JsonElement e : file.getAsJsonArray("future")) future.addLast(e.getAsString());
        } catch (Exception ignored) {}
    }
}
