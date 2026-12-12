package com.midicraft.client.ui;

import com.midicraft.client.MidiCraftClientClient;
import com.midicraft.client.audio.CustomSoundManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Lists the player's local soundfonts/oggs and lets them upload (share) each one
 * with the server, which then distributes it to everyone on join.
 */
public class SoundFontScreen extends Screen {

    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY  = 0xFFAAAAAA;

    private final Screen parent;
    private List<String> files;
    private int scroll = 0;
    private static final int ROW_H = 22;

    public SoundFontScreen(Screen parent) {
        super(Component.literal("Soundfonts"));
        this.parent = parent;
    }

    private int rowsVisible() { return Math.max(1, (height - 120) / ROW_H); }

    @Override
    protected void init() {
        clearWidgets();
        files = CustomSoundManager.localSoundfontFiles();
        scroll = Math.max(0, Math.min(scroll, Math.max(0, files.size() - rowsVisible())));

        int top = 54;
        int end = Math.min(files.size(), scroll + rowsVisible());
        for (int i = scroll; i < end; i++) {
            final String name = files.get(i);
            int y = top + (i - scroll) * ROW_H;
            boolean shared  = MidiCraftClientClient.channel != null
                           && MidiCraftClientClient.channel.isSoundfontShared(name);
            boolean pending = MidiCraftClientClient.channel != null
                           && MidiCraftClientClient.channel.isSoundfontPending(name);
            String label = shared ? "Shared \u2713" : pending ? "Pending\u2026" : "Share \u2191";
            Button btn = Button.builder(Component.literal(label), b -> {
                MidiCraftClientClient.channel.uploadSoundfont(name);
                b.setMessage(Component.literal("Pending\u2026"));
                b.active = false;
            }).pos(width - 124, y).size(104, 18).build();
            btn.active = !shared && !pending;
            addRenderableWidget(btn);
        }

        addRenderableWidget(Button.builder(Component.literal("Re-download shared soundfonts"),
            b -> MidiCraftClientClient.channel.requestSoundfonts())
            .pos(width / 2 - 205, height - 40).size(200, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Back"),
            b -> minecraft.gui.setScreen(parent))
            .pos(width / 2 + 5, height - 40).size(200, 20).build());
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double hAmt, double vAmt) {
        if (files.size() > rowsVisible()) {
            scroll = Math.max(0, Math.min(files.size() - rowsVisible(), scroll + (vAmt > 0 ? -1 : 1)));
            init();
            return true;
        }
        return super.mouseScrolled(mx, my, hAmt, vAmt);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xCC000000);
        g.centeredText(font, "\u00a7d\u00a7lShared Soundfonts", width / 2, 16, WHITE);
        g.centeredText(font,
            "\u00a77Share your .sf2 / .ogg files so everyone hears them. They download on join.",
            width / 2, 30, GRAY);

        if (files.isEmpty()) {
            g.centeredText(font,
                "\u00a78No soundfonts found in .minecraft/midicraft/soundfonts or custom_sounds",
                width / 2, 70, 0xFF888888);
        } else {
            int top = 54;
            int end = Math.min(files.size(), scroll + rowsVisible());
            for (int i = scroll; i < end; i++) {
                int y = top + (i - scroll) * ROW_H;
                g.fill(20, y, width - 20, y + 18, (i % 2 == 0) ? 0xFF14142A : 0xFF101020);
                g.text(font, "\u00a7f" + files.get(i), 28, y + 5, WHITE, false);
            }
            if (files.size() > rowsVisible())
                g.centeredText(font, "\u00a78scroll for more", width / 2, height - 54, 0xFF888888);
        }
        super.extractRenderState(g, mx, my, delta);
    }

    @Override
    public void onClose() { minecraft.gui.setScreen(parent); }
}
