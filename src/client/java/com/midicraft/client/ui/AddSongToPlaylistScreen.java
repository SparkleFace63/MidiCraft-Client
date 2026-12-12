package com.midicraft.client.ui;

import com.midicraft.client.MidiCraftClientClient;
import com.midicraft.client.data.ClientSong;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.*;

/** Pick a song to add to a playlist. */
public class AddSongToPlaylistScreen extends Screen {

    private static final int LIST_Y = 40;
    private static final int ROW_H  = 14;
    private static final int LIST_W_MAX = 480;
    /** Actual list width: shrinks to fit narrow screens (large GUI scale). Set in init(). */
    private int LIST_W = 480;
    private static final int BG     = 0xCC000000;
    private static final int ROW_E  = 0xFF1A1A2E;
    private static final int ROW_H2 = 0xFF2A2A4E;
    private static final int GRAY   = 0xFFAAAAAA;
    private static final int WHITE  = 0xFFFFFFFF;
    private static final int ACCENT = 0xFF9966FF;

    private final Screen parent;
    private final UUID   playlistId;
    private EditBox      searchBox;
    private List<ClientSong> filtered = new ArrayList<>();
    private int scrollOffset = 0, hoveredRow = -1;

    public AddSongToPlaylistScreen(Screen parent, UUID playlistId) {
        super(Component.literal("Add Song to Playlist"));
        this.parent = parent; this.playlistId = playlistId;
    }

    @Override
    protected void init() {
        LIST_W = Math.min(LIST_W_MAX, width - 12);
        int lx = (width - LIST_W) / 2;
        searchBox = new EditBox(font, lx, 20, LIST_W - 60, 14, Component.literal("Search"));
        searchBox.setMaxLength(64);
        searchBox.setResponder(q -> rebuild());
        searchBox.setSuggestion("Search songs\u2026");
        addRenderableWidget(searchBox);
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose())
            .pos(lx + LIST_W - 56, 20).size(56, 14).build());
        rebuild();
    }

    private void rebuild() {
        String q = searchBox.getValue().toLowerCase(Locale.ROOT);
        filtered = new ArrayList<>();
        for (ClientSong s : MidiCraftClientClient.channel.songList)
            if (q.isEmpty() || s.getName().toLowerCase().contains(q)
                    || s.getAuthor().toLowerCase().contains(q))
                filtered.add(s);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, BG);
        g.centeredText(font, "\u00a7dAdd Song to Playlist", width / 2, 8, WHITE);
        int lx = (width - LIST_W) / 2, visRows = (height - LIST_Y - 12) / ROW_H;
        hoveredRow = -1;
        for (int i = 0; i < visRows; i++) {
            int idx = scrollOffset + i; if (idx >= filtered.size()) break;
            ClientSong s = filtered.get(idx);
            int rowY = LIST_Y + i * ROW_H;
            boolean hov = mouseX >= lx && mouseX < lx + LIST_W && mouseY >= rowY && mouseY < rowY + ROW_H;
            if (hov) hoveredRow = idx;
            g.fill(lx, rowY, lx + LIST_W, rowY + ROW_H, hov ? ROW_H2 : (i%2==0 ? ROW_E : 0xFF16162A));
            int ty = rowY + (ROW_H-7)/2;
            g.text(font, trunc(s.getName(), 36), lx + sx(4),   ty, WHITE, false);
            g.text(font, trunc(s.getAuthor(),20), lx + sx(300), ty, GRAY,  false);
        }
        g.text(font, "\u00a77" + filtered.size() + " songs  Click to add", 4, height-10, GRAY, false);
        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean bl) {
        if (super.mouseClicked(event, bl)) return true;
        if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT && hoveredRow >= 0 && hoveredRow < filtered.size()) {
            MidiCraftClientClient.channel.playlistAddSong(playlistId, filtered.get(hoveredRow).getId());
            onClose(); return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        int vis = (height - LIST_Y - 12) / ROW_H;
        scrollOffset = Math.max(0, Math.min(Math.max(0, filtered.size()-vis), scrollOffset-(int)Math.signum(v)));
        return true;
    }

    @Override public void onClose() { minecraft.gui.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
    private String trunc(String s, int m) {
        m = Math.max(4, m * LIST_W / LIST_W_MAX); // fewer characters on narrow screens
        return s.length()>m ? s.substring(0,m-1)+"\u2026" : s; }

    /** Scales a column position designed for the full-width list to the current list width. */
    private int sx(int x) { return x * LIST_W / LIST_W_MAX; }
}
