package com.midicraft.client.ui;

import com.midicraft.client.MidiCraftClientClient;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Small dialog for making a new playlist from the mod UI: type a name, optionally pick an icon,
 * then Create. The icon defaults to JUKEBOX and can also be changed later from the browser.
 */
public class CreatePlaylistScreen extends Screen {

    private final Screen parent;
    private EditBox nameBox;
    private String pendingName = "";   // kept across re-init (e.g. when the icon picker opens)
    private String block = "JUKEBOX";

    public CreatePlaylistScreen(Screen parent) {
        super(Component.literal("New Playlist"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        clearWidgets();
        int cx = width / 2, cy = height / 2;

        nameBox = new EditBox(font, cx - 120, cy - 18, 240, 18, Component.literal("Playlist name"));
        nameBox.setHint(Component.literal("Playlist name\u2026"));
        nameBox.setMaxLength(48);
        nameBox.setValue(pendingName);
        addRenderableWidget(nameBox);
        setFocused(nameBox);

        addRenderableWidget(Button.builder(Component.literal("Choose icon\u2026"), b -> {
            pendingName = nameBox.getValue();
            minecraft.gui.setScreen(new BlockPickerScreen(this, "Choose Playlist Icon", block, chosen -> block = chosen));
        }).pos(cx - 120, cy + 8).size(116, 18).build());

        addRenderableWidget(Button.builder(Component.literal("Create"), b -> create())
            .pos(cx + 4, cy + 8).size(56, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose())
            .pos(cx + 64, cy + 8).size(56, 18).build());
    }

    private void create() {
        String name = nameBox.getValue().trim();
        if (name.isEmpty()) return;
        MidiCraftClientClient.channel.createPlaylist(name, block);
        onClose();
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        int key = event.key();
        if (key == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN
                || key == com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER) { create(); return true; }  // Enter / numpad Enter
        return super.keyPressed(event);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int cx = width / 2, cy = height / 2;
        g.fill(0, 0, width, height, 0x99000000);
        g.fill(cx - 140, cy - 48, cx + 140, cy + 40, 0xFF111122);
        g.centeredText(font, "\u00a7d\u00a7lNew Playlist", cx, cy - 40, 0xFFFFFFFF);
        super.extractRenderState(g, mx, my, delta);
        g.text(font, "\u00a77Icon: \u00a7f" + block.toLowerCase(), cx - 120, cy + 30, 0xFFAAAAAA, false);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void onClose() { minecraft.gui.setScreen(parent); }
}
