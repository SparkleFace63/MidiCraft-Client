package com.midicraft.client.ui;

import com.midicraft.client.MidiCraftClientClient;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Screen for submitting a local .mid file to the server for review.
 */
public class ImportSongScreen extends Screen {

    private static final int MAX_SIZE  = 10 * 1024 * 1024; // 10MB — chunked upload
    private static final int BG        = 0xCC000000;
    private static final int PANEL     = 0xFF111122;
    private static final int WHITE     = 0xFFFFFFFF;
    private static final int GRAY      = 0xFFAAAAAA;
    private static final int GREEN     = 0xFF55FF55;
    private static final int RED       = 0xFFFF5555;
    private static final int ACCENT    = 0xFF9966FF;

    private final Screen parent;
    private EditBox nameBox;
    private EditBox authorBox;
    private byte[]  midiBytes;
    private String  statusLine = "";
    private boolean statusOk   = false;

    public ImportSongScreen(Screen parent) {
        super(Component.literal("Submit Song"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int panelW = 260;
        int panelH = 170;
        int px = (width  - panelW) / 2;
        int py = (height - panelH) / 2;

        // File button
        addRenderableWidget(Button.builder(
            Component.literal("Choose .mid File"), b -> pickFile())
            .pos(px, py + 6).size(panelW, 18).build());

        // Name label + field
        nameBox = new EditBox(font, px, py + 40, panelW, 16, Component.literal("Song Name"));
        nameBox.setMaxLength(48);
        nameBox.setHint(Component.literal("Song name..."));
        addRenderableWidget(nameBox);

        // Author label + field
        authorBox = new EditBox(font, px, py + 74, panelW, 16, Component.literal("Author"));
        authorBox.setMaxLength(48);
        authorBox.setHint(Component.literal("Author name (optional)..."));
        addRenderableWidget(authorBox);

        // Submit
        addRenderableWidget(Button.builder(
            Component.literal("Submit for Review"), b -> submit())
            .pos(px, py + 104).size(panelW, 18).build());

        // Cancel
        addRenderableWidget(Button.builder(
            Component.literal("Cancel"), b -> onClose())
            .pos(px, py + 126).size(panelW, 18).build());
    }

    private void pickFile() {
        Thread t = new Thread(() -> {
            String result = TinyFileDialogs.tinyfd_openFileDialog(
                "Choose a MIDI file", "", null,
                "MIDI files (*.mid *.midi)", false);
            if (result == null) return;
            try {
                byte[] bytes = Files.readAllBytes(Path.of(result));
                if (bytes.length < 4 || bytes[0] != 0x4D || bytes[1] != 0x54
                        || bytes[2] != 0x68 || bytes[3] != 0x64) {
                    minecraft.execute(() -> { statusLine = "Not a valid MIDI file."; statusOk = false; });
                    return;
                }
                if (bytes.length > MAX_SIZE) {
                    minecraft.execute(() -> { statusLine = "File too large (max 10MB)."; statusOk = false; });
                    return;
                }
                minecraft.execute(() -> {
                    midiBytes  = bytes;
                    statusLine = Path.of(result).getFileName().toString()
                        + " (" + (bytes.length / 1024) + " KB)";
                    statusOk   = true;
                    if (nameBox.getValue().isEmpty()) {
                        String n = Path.of(result).getFileName().toString()
                            .replaceAll("\\.[^.]+$", "");
                        nameBox.setValue(n.substring(0, Math.min(n.length(), 48)));
                    }
                });
            } catch (IOException e) {
                minecraft.execute(() -> { statusLine = "Read error: " + e.getMessage(); statusOk = false; });
            }
        }, "MidiCraft-FilePicker");
        t.setDaemon(true);
        t.start();
    }

    private void submit() {
        if (midiBytes == null) { statusLine = "Choose a .mid file first."; statusOk = false; return; }
        String name   = nameBox.getValue().trim();
        String author = authorBox.getValue().trim();
        if (name.isEmpty()) { statusLine = "Enter a song name."; statusOk = false; return; }
        if (MidiCraftClientClient.channel != null)
            MidiCraftClientClient.channel.submitSong(name, author.isEmpty() ? "Unknown" : author, midiBytes);
        statusLine = "Submitted! An admin will review it soon.";
        statusOk   = true;
        midiBytes  = null;
    }

    @Override
    public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        int panelW = 260, panelH = 170;
        int px = (width - panelW) / 2, py = (height - panelH) / 2;

        // Dark overlay + panel
        g.fill(0, 0, width, height, 0x88000000);
        g.fill(px - 6, py - 22, px + panelW + 6, py + panelH + 6, PANEL);

        // Title
        g.centeredText(font, "\u00a7dSubmit Song to Server", width / 2, py - 16, WHITE);

        // Status line under file button
        if (!statusLine.isEmpty()) {
            int col = statusOk ? GREEN : RED;
            g.centeredText(font, statusLine, width / 2, py + 26, col);
        }

        // Labels
        g.text(font, "\u00a77Song Name:", px, py + 32, GRAY, false);
        g.text(font, "\u00a77Author:",    px, py + 66, GRAY, false);

        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    @Override public boolean isPauseScreen() { return false; }
}
