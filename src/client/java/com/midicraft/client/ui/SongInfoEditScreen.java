package com.midicraft.client.ui;

import com.midicraft.client.MidiCraftClientClient;
import com.midicraft.client.data.ClientSong;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Admin dialog for a song's name and credited author.
 * Same as /midi admin rename and /midi admin setauthor.
 */
public class SongInfoEditScreen extends Screen {

    private final Screen parent;
    private final ClientSong song;
    private EditBox nameBox, authorBox;
    private String pendingName, pendingAuthor; // kept across re-init (window resize)

    public SongInfoEditScreen(Screen parent, ClientSong song) {
        super(Component.literal("Edit Song"));
        this.parent = parent;
        this.song = song;
        this.pendingName = song.getName();
        this.pendingAuthor = song.getAuthor();
    }

    @Override
    protected void init() {
        int cx = width / 2, cy = height / 2;
        int w = Math.min(240, width - 40);

        nameBox = new EditBox(font, cx - w / 2, cy - 24, w, 16, Component.literal("Song name"));
        nameBox.setMaxLength(48);
        nameBox.setValue(pendingName);
        nameBox.setResponder(t -> pendingName = t);
        addRenderableWidget(nameBox);

        authorBox = new EditBox(font, cx - w / 2, cy + 8, w, 16, Component.literal("Credited to"));
        authorBox.setMaxLength(48);
        authorBox.setValue(pendingAuthor);
        authorBox.setResponder(t -> pendingAuthor = t);
        addRenderableWidget(authorBox);
        setFocused(nameBox);

        addRenderableWidget(Button.builder(Component.literal("Save"), b -> save())
            .pos(cx - 62, cy + 32).size(60, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose())
            .pos(cx + 2, cy + 32).size(60, 18).build());
    }

    private void save() {
        String name = nameBox.getValue().trim();
        String author = authorBox.getValue().trim();
        if (name.isEmpty() || author.isEmpty()) return;
        if (!name.equals(song.getName()))
            MidiCraftClientClient.channel.adminRenameSong(song.getId(), name);
        if (!author.equals(song.getAuthor()))
            MidiCraftClientClient.channel.adminSetAuthor(song.getId(), author);
        onClose();
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        int key = event.key();
        if (key == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN
                || key == com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER) { save(); return true; } // Enter / numpad Enter
        return super.keyPressed(event);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int cx = width / 2, cy = height / 2;
        int w = Math.min(240, width - 40);
        g.fill(0, 0, width, height, 0x99000000);
        g.fill(cx - w / 2 - 12, cy - 56, cx + w / 2 + 12, cy + 58, 0xFF111122);
        g.centeredText(font, "§d§lEdit Song", cx, cy - 48, 0xFFFFFFFF);
        g.text(font, "§7Name", cx - w / 2, cy - 34, 0xFFAAAAAA, false);
        g.text(font, "§7Credited to", cx - w / 2, cy - 2, 0xFFAAAAAA, false);
        super.extractRenderState(g, mx, my, delta);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void onClose() { minecraft.gui.setScreen(parent); }
}
