package com.midicraft.client.ui;

import com.midicraft.client.MidiCraftClientClient;
import com.midicraft.client.data.ClientPlaylist;
import com.midicraft.client.data.PlaylistDetail;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.UUID;

/**
 * Playlist detail/edit screen.
 * Shows full song info (icon, name, author, plays, likes).
 * Edit controls respect server-side permissions.
 * Removing from Liked Songs also unlikes the song.
 */
public class PlaylistDetailScreen extends Screen {

    private static final int LIST_Y  = 50;
    private static final int ROW_H   = 16;
    private static final int LIST_W_MAX = 520;
    /** Actual list width: shrinks to fit narrow screens (large GUI scale). Set in init(). */
    private int LIST_W = 520;
    private static final int BG      = 0xCC000000;
    private static final int ROW_E   = 0xFF1A1A2E;
    private static final int ROW_O   = 0xFF16162A;
    private static final int ROW_HOV = 0xFF2A2A4E;
    private static final int ACCENT  = 0xFF9966FF;
    private static final int WHITE   = 0xFFFFFFFF;
    private static final int GRAY    = 0xFFAAAAAA;
    private static final int RED     = 0xFFFF5555;
    private static final int GOLD    = 0xFFFFAA00;

    private final Screen         parent;
    private final ClientPlaylist playlist;
    private PlaylistDetail       detail;
    private boolean              loading = true;

    private int     scrollOffset = 0;
    private int     hoveredRow   = -1;
    private boolean renaming     = false;
    private EditBox renameBox;

    public PlaylistDetailScreen(Screen parent, ClientPlaylist playlist) {
        super(Component.literal(playlist.getName()));
        this.parent = parent; this.playlist = playlist;
    }

    @Override
    protected void init() {
        LIST_W = Math.min(LIST_W_MAX, width - 12);
        int lx = (width - LIST_W) / 2;
        int bx = lx;

        addRenderableWidget(Button.builder(Component.literal("▶ Play"),
            b -> { MidiCraftClientClient.channel.playPlaylist(playlist.getId()); onClose(); })
            .pos(bx, 2).size(50, 14).build());  bx += 53;

        addRenderableWidget(Button.builder(Component.literal("Rename"),
            b -> toggleRename())
            .pos(bx, 2).size(50, 14).build());  bx += 53;

        addRenderableWidget(Button.builder(Component.literal("Add Song"),
            b -> minecraft.gui.setScreen(new AddSongToPlaylistScreen(this, playlist.getId())))
            .pos(bx, 2).size(58, 14).build());  bx += 61;

        addRenderableWidget(Button.builder(Component.literal("Delete"),
            b -> { MidiCraftClientClient.channel.playlistDelete(playlist.getId()); onClose(); })
            .pos(bx, 2).size(46, 14).build());

        addRenderableWidget(Button.builder(Component.literal("← Back"), b -> onClose())
            .pos(width - 58, 2).size(55, 14).build());

        renameBox = new EditBox(font, lx, 18, LIST_W - 60, 14, Component.literal("New name"));
        renameBox.setMaxLength(48);
        renameBox.setValue(playlist.getName());
        renameBox.setVisible(false);
        addRenderableWidget(renameBox);

        MidiCraftClientClient.channel.requestPlaylistDetail(playlist.getId(), () -> {
            detail  = MidiCraftClientClient.channel.lastPlaylistDetail;
            loading = false;
        });
    }

    private void toggleRename() {
        renaming = !renaming;
        renameBox.setVisible(renaming);
        if (!renaming) {
            String n = renameBox.getValue().trim();
            if (!n.isEmpty() && !n.equals(playlist.getName()))
                MidiCraftClientClient.channel.playlistRename(playlist.getId(), n);
        }
    }

    @Override public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, BG);
        int lx = (width - LIST_W) / 2;

        // Title
        String title = (detail != null && detail.isSystem ? "\u2665 " : "\u266b ")
            + playlist.getName() + " \u00a78(\u00a77" + playlist.getCreator() + "\u00a78)";
        g.centeredText(font, "\u00a7d" + title, width / 2, renaming ? 34 : 18, WHITE);

        if (loading) {
            g.centeredText(font, "\u00a77Loading\u2026", width / 2, height / 2, GRAY);
            super.extractRenderState(g, mouseX, mouseY, delta); return;
        }
        if (detail == null || detail.songs.isEmpty()) {
            g.centeredText(font, "\u00a77No songs in this playlist.", width / 2, height / 2, GRAY);
            super.extractRenderState(g, mouseX, mouseY, delta); return;
        }

        // Column headers
        int colY = LIST_Y - 11;
        g.text(font, "\u00a77#",       lx + sx(2),   colY, GRAY, false);
        g.text(font, "\u00a77Item",    lx + sx(18),  colY, GRAY, false);
        g.text(font, "\u00a77Name",    lx + sx(36),  colY, GRAY, false);
        g.text(font, "\u00a77Author",  lx + sx(260), colY, GRAY, false);
        g.text(font, "\u00a77\u2665",  lx + sx(400), colY, GRAY, false); // likes
        g.text(font, "\u00a77\u25b6",  lx + sx(440), colY, GRAY, false); // plays

        // Divider
        g.fill(lx, LIST_Y - 2, lx + LIST_W, LIST_Y - 1, 0x44FFFFFF);

        int visRows = (height - LIST_Y - 12) / ROW_H;
        hoveredRow = -1;

        for (int i = 0; i < visRows; i++) {
            int idx = scrollOffset + i;
            if (idx >= detail.songs.size()) break;
            PlaylistDetail.SongEntry s = detail.songs.get(idx);
            int rowY = LIST_Y + i * ROW_H;

            boolean hov = mouseX >= lx && mouseX < lx + LIST_W
                       && mouseY >= rowY && mouseY < rowY + ROW_H;
            if (hov) hoveredRow = idx;

            g.fill(lx, rowY, lx + LIST_W, rowY + ROW_H,
                hov ? ROW_HOV : (i % 2 == 0 ? ROW_E : ROW_O));

            int ty = rowY + (ROW_H - 7) / 2;

            // # index
            g.text(font, String.valueOf(idx + 1), lx + sx(2), ty, GRAY, false);

            // Item icon
            g.item(blockToItem(s.block()), lx + sx(18), rowY);

            // Name, author - truncate shorter to leave room
            g.text(font, trunc(s.name(),   26), lx + sx(36),  ty, WHITE, false);
            g.text(font, trunc(s.author(), 16), lx + sx(260), ty, GRAY,  false);

            // Likes
            g.text(font, "\u00a7c" + s.likes(), lx + sx(400), ty, GRAY, false);

            // Play count
            g.text(font, String.valueOf(s.playCount()), lx + sx(440), ty, GRAY, false);

            // Remove button on hover - right-aligned, clearly separated
            if (hov) {
                int rx = lx + LIST_W - 58;
                g.fill(rx - 2, rowY + 1, lx + LIST_W, rowY + ROW_H - 1, 0xFF3A1A1A);
                String removeLabel = (detail.isSystem && detail.name.equals("Liked Songs"))
                    ? "\u00a7cUnlike" : "\u00a7cRemove";
                g.text(font, removeLabel, rx + 1, ty, RED, false);
            }
        }

        // Scrollbar
        int total = detail.songs.size(), vis = visRows;
        if (total > vis && vis > 0) {
            int sbX = lx + LIST_W + 2, sbH = vis * ROW_H;
            int thH = Math.max(12, sbH * vis / total);
            int thY = LIST_Y + (sbH - thH) * scrollOffset / Math.max(1, total - vis);
            g.fill(sbX, LIST_Y, sbX + 3, LIST_Y + sbH, 0xFF333333);
            g.fill(sbX, thY, sbX + 3, thY + thH, ACCENT);
        }

        g.text(font, "\u00a77" + total + " songs  \u00a77[ESC] Back  "
            + "\u00a77Left-click: play  Right-click: like",
            4, height - 10, GRAY, false);

        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean bl) {
        if (super.mouseClicked(event, bl)) return true;
        if (hoveredRow < 0 || detail == null || hoveredRow >= detail.songs.size()) return false;

        PlaylistDetail.SongEntry song = detail.songs.get(hoveredRow);
        int lx  = (width - LIST_W) / 2;
        int rx  = lx + LIST_W - 58;
        int rowY = LIST_Y + (hoveredRow - scrollOffset) * ROW_H;

        if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) {
            // Check remove button
            if (event.x() >= rx && event.x() <= rx + 58
                    && event.y() >= rowY && event.y() <= rowY + ROW_H) {
                MidiCraftClientClient.channel.playlistRemoveSong(playlist.getId(), song.id());
                detail.songs.remove(hoveredRow);
                MidiCraftClientClient.channel.markDirty();
                return true;
            }
            // Play song
            MidiCraftClientClient.channel.requestClientSidePlay(song.id());
            MidiCraftClientClient.hud.setNowPlaying(song.id(), song.name(),
                song.author(), System.currentTimeMillis());
            return true;
        }
        if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT) {
            // Right-click = like/unlike
            MidiCraftClientClient.channel.likeSong(song.id());
            // Re-fetch detail to update like counts
            MidiCraftClientClient.channel.requestPlaylistDetail(playlist.getId(), () -> {
                detail = MidiCraftClientClient.channel.lastPlaylistDetail;
            });
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        if (detail == null) return false;
        int vis = (height - LIST_Y - 12) / ROW_H;
        scrollOffset = Math.max(0, Math.min(
            Math.max(0, detail.songs.size() - vis), scrollOffset - (int) Math.signum(v)));
        return true;
    }

    @Override public boolean isPauseScreen() { return false; }

    private static ItemStack blockToItem(String block) {
        return BuiltInRegistries.BLOCK.get(
            Identifier.fromNamespaceAndPath("minecraft", block.toLowerCase()))
            .map(ref -> new ItemStack(ref.value().asItem()))
            .orElseGet(() -> new ItemStack(Items.MUSIC_DISC_CAT));
    }

    private String trunc(String s, int max) {
        max = Math.max(4, max * LIST_W / LIST_W_MAX); // fewer characters on narrow screens
       
        return s.length() > max ? s.substring(0, max - 1) + "\u2026" : s;
    }

    /** Scales a column position designed for the full-width list to the current list width. */
    private int sx(int x) { return x * LIST_W / LIST_W_MAX; }
}
