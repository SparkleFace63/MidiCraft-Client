package com.midicraft.client.ui;

import com.midicraft.client.MidiCraftClientClient;
import com.midicraft.client.editor.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

public class MidiEditorListScreen extends Screen {

    private static final int BG     = 0xCC000000;
    private static final int ACCENT = 0xFF9966FF;
    private static final int WHITE  = 0xFFFFFFFF;
    private static final int GRAY   = 0xFFAAAAAA;
    private static final int RED    = 0xFFFF5555;
    private static final int ROW_H  = 16;
    private static final int LIST_W = 400;

    private final Screen parent;
    private List<String> localFiles;
    private int scrollOffset = 0;
    private int hoveredRow   = -1;
    private String error     = null;

    // Name dialog state
    private boolean namingNew    = false;
    private EditBox nameBox;

    public MidiEditorListScreen(Screen parent) {
        super(Component.literal("MIDI Editor"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        localFiles = LocalMidiManager.listNames();
        int cx = width / 2;

        // New file button
        addRenderableWidget(Button.builder(Component.literal("+ New MIDI"),
            b -> startNaming())
            .pos(cx - 200, 30).size(90, 14).build());

        // Open folder button
        addRenderableWidget(Button.builder(Component.literal("Open Folder"),
            b -> openFolder())
            .pos(cx - 105, 30).size(80, 14).build());

        // Back
        addRenderableWidget(Button.builder(Component.literal("← Back"),
            b -> onClose())
            .pos(cx + 110, 30).size(65, 14).build());

        // Name input box (hidden until naming)
        nameBox = new EditBox(font, cx - 120, height / 2 - 10, 240, 20,
            Component.literal("Song name"));
        nameBox.setMaxLength(64);
        nameBox.setVisible(false);
        addRenderableWidget(nameBox);
    }

    private void startNaming() {
        error = null;
        namingNew = true;
        nameBox.setValue("");
        nameBox.setVisible(true);
        setFocused(nameBox);
    }

    private void confirmName() {
        String name = nameBox.getValue().trim();
        if (name.isEmpty()) { error = "Name cannot be empty."; return; }
        if (LocalMidiManager.nameExistsLocally(name)) {
            error = "A local file with that name already exists."; return;
        }
        // Check server song names
        boolean onServer = MidiCraftClientClient.channel.songList.stream()
            .anyMatch(s -> s.getName().equalsIgnoreCase(name));
        if (onServer) {
            error = "A song with that name already exists on the server."; return;
        }
        nameBox.setVisible(false);
        namingNew = false;
        error = null;
        // Create new song and open editor
        EditorSong song = new EditorSong(name);
        try {
            byte[] bytes = MidiExporter.export(song);
            LocalMidiManager.save(name, bytes);
        } catch (Exception ignored) {}
        openEditor(song, name);
    }

    private void openLocalFile(String name) {
        try {
            byte[] bytes = LocalMidiManager.load(name);
            EditorSong song = MidiImporter.importFrom(name, bytes);
            song.id = LocalMidiManager.uuidFor(name);
            openEditor(song, name);
        } catch (Exception e) {
            error = "Failed to load: " + e.getMessage();
        }
    }

    private void openEditor(EditorSong song, String localName) {
        UndoHistory history = new UndoHistory(song.id, song);
        minecraft.gui.setScreen(new MidiEditorScreen(this, song, history, localName));
    }

    private void openFolder() {
        java.nio.file.Path dir = LocalMidiManager.getMidiDir();
        try {
            String os = System.getProperty("os.name", "").toLowerCase();
            if (os.contains("win")) {
                new ProcessBuilder("explorer.exe", dir.toAbsolutePath().toString()).start();
            } else if (os.contains("mac")) {
                new ProcessBuilder("open", dir.toAbsolutePath().toString()).start();
            } else {
                new ProcessBuilder("xdg-open", dir.toAbsolutePath().toString()).start();
            }
        } catch (Exception e) {
            if (minecraft.player != null)
                minecraft.player.sendSystemMessage(
                    net.minecraft.network.chat.Component.literal(
                        "§eFolder: " + dir.toAbsolutePath()));
        }
    }

    @Override
    public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, BG);

        int cx = width / 2;
        int lx = cx - LIST_W / 2;

        g.centeredText(font, "\u00a7dMIDI Editor", cx, 12, WHITE);
        g.text(font, "\u00a77Local MIDI Files:", lx, 52, GRAY, false);
        g.fill(lx, 60, lx + LIST_W, 61, 0x44FFFFFF);

        // File list
        int listY = 65;
        int visRows = (height - listY - 30) / ROW_H;
        hoveredRow = -1;
        localFiles = LocalMidiManager.listNames();

        for (int i = 0; i < visRows; i++) {
            int idx = scrollOffset + i;
            if (idx >= localFiles.size()) break;
            String name = localFiles.get(idx);
            int rowY = listY + i * ROW_H;
            boolean hov = mx >= lx && mx < lx + LIST_W && my >= rowY && my < rowY + ROW_H;
            if (hov) hoveredRow = idx;

            g.fill(lx, rowY, lx + LIST_W, rowY + ROW_H,
                hov ? 0xFF2A2A4E : (i % 2 == 0 ? 0xFF1A1A2E : 0xFF16162A));
            g.text(font, "\u00a7f" + name, lx + 6, rowY + 4, WHITE, false);

            if (hov) {
                // Open / Delete buttons
                int bx = lx + LIST_W - 100;
                g.fill(bx,      rowY + 1, bx + 46, rowY + ROW_H - 1, 0xFF0A2A0A);
                g.fill(bx + 50, rowY + 1, bx + 96, rowY + ROW_H - 1, 0xFF2A0A0A);
                g.text(font, "\u00a7aOpen",   bx + 3,      rowY + 4, WHITE, false);
                g.text(font, "\u00a7cDelete", bx + 50 + 3, rowY + 4, WHITE, false);
            }
        }

        if (localFiles.isEmpty())
            g.centeredText(font, "\u00a77No local MIDI files yet. Create one!",
                cx, listY + 20, GRAY);

        // Name dialog overlay
        if (namingNew) {
            g.fill(cx - 140, height / 2 - 30, cx + 140, height / 2 + 30, 0xFF111122);
            g.fill(cx - 141, height / 2 - 31, cx + 141, height / 2 + 31, ACCENT);
            g.fill(cx - 140, height / 2 - 30, cx + 140, height / 2 + 30, 0xFF111122);
            g.centeredText(font, "\u00a7dEnter song name:", cx, height / 2 - 22, WHITE);
            if (error != null)
                g.centeredText(font, "\u00a7c" + error, cx, height / 2 + 16, 0xFFFF5555);
        }

        if (error != null && !namingNew)
            g.centeredText(font, "\u00a7c" + error, cx, height - 20, 0xFFFF5555);

        super.extractRenderState(g, mx, my, delta);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean bl) {
        if (super.mouseClicked(event, bl)) return true;

        if (namingNew && event.button() == 0) {
            // Confirm on clicking outside / enter handled by keyPressed
            confirmName();
            return true;
        }

        if (event.button() == 0 && hoveredRow >= 0 && hoveredRow < localFiles.size()) {
            String name = localFiles.get(hoveredRow);
            int cx = width / 2;
            int lx = cx - LIST_W / 2;
            int listY = 65;
            int rowY  = listY + (hoveredRow - scrollOffset) * ROW_H;
            int bx    = lx + LIST_W - 100;

            if ((int)event.x() >= bx && (int)event.x() < bx + 46) {
                openLocalFile(name); return true;
            }
            if ((int)event.x() >= bx + 50 && (int)event.x() < bx + 96) {
                try { LocalMidiManager.delete(name); }
                catch (Exception e) { error = "Delete failed: " + e.getMessage(); }
                return true;
            }
            // Click anywhere else on the row = open
            openLocalFile(name);
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        int keyCode = event.key(); int modifiers = event.modifiers();
        if (namingNew) {
            if (keyCode == 257 || keyCode == 335) { confirmName(); return true; } // Enter
            if (keyCode == 256) { namingNew = false; nameBox.setVisible(false); error = null; return true; } // Esc
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        int vis = (height - 65 - 30) / ROW_H;
        int max = Math.max(0, localFiles.size() - vis);
        scrollOffset = Math.max(0, Math.min(max, scrollOffset - (int) Math.signum(v)));
        return true;
    }
}
