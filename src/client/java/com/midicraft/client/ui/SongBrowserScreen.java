package com.midicraft.client.ui;

import com.midicraft.client.MidiCraftClientClient;
import com.midicraft.client.audio.ClientSongPlayer;
import com.midicraft.client.data.ClientPlaylist;
import com.midicraft.client.data.ClientSong;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.*;

public class SongBrowserScreen extends Screen {

    // ── Layout ────────────────────────────────────────────────────────────────
    private static final int TAB_Y     = 2;
    private static final int TAB_H     = 14;
    private static final int CTRL_Y    = 18;   // search + first button row
    private static final int CTRL_Y2   = 34;   // second button row
    private static final int CTRL_H    = 14;
    private static final int COL_Y     = 52;
    private static final int DIV_Y     = 62;
    private static final int LIST_Y    = 64;
    private static final int ROW_H     = 14;
    private static final int LIST_W_MAX = 560;
    /** Actual list width: shrinks to fit narrow screens (large GUI scale). Set in init(). */
    private int LIST_W = 560;
    private static final int FOOTER_H  = 10;
    private Button pauseButton; // label follows the player state every frame

    // ── Colors ────────────────────────────────────────────────────────────────
    private static final int BG        = 0xCC000000;
    private static final int ROW_HOV   = 0xFF2A2A4E;
    private static final int ACCENT    = 0xFF9966FF;
    private static final int WHITE     = 0xFFFFFFFF;
    private static final int GRAY      = 0xFFAAAAAA;
    private static final int GOLD      = 0xFFFFAA00;
    private static final int DIV       = 0x44FFFFFF;

    // ── State ─────────────────────────────────────────────────────────────────
    private static int  activeTab  = 0; // 0=Songs 1=Public Playlists 2=My Playlists
    private int scrollOffset       = 0;
    private int hoveredRow         = -1;


    private List<ClientSong>     filteredSongs  = new ArrayList<>();
    private List<ClientPlaylist> filteredPublic = new ArrayList<>();
    private List<ClientPlaylist> filteredMine   = new ArrayList<>();

    private EditBox searchBox;
    private long lastDataUpdate = -1;

    public SongBrowserScreen() { super(Component.literal("MidiCraft")); }

    @Override
    protected void init() {
        LIST_W = Math.min(LIST_W_MAX, width - 12);
        int lx = (width - LIST_W) / 2;
        int rx = lx + LIST_W;
        int cx = width / 2;

        // ── Tabs ──────────────────────────────────────────────────────────────
        addRenderableWidget(Button.builder(Component.literal("Songs"),
            b -> switchTab(0)).pos(lx, TAB_Y).size(60, TAB_H).build());
        addRenderableWidget(Button.builder(Component.literal("Playlists"),
            b -> switchTab(1)).pos(lx + 63, TAB_Y).size(65, TAB_H).build());
        addRenderableWidget(Button.builder(Component.literal("My Playlists"),
            b -> switchTab(2)).pos(lx + 131, TAB_Y).size(75, TAB_H).build());

        // ── Controls row ──────────────────────────────────────────────────────
        // Search box gives up width first so row 1 (Refresh, Octave, Autoplay) always fits.
        int searchW = Math.max(90, Math.min(180, LIST_W - 262));
        searchBox = new EditBox(font, lx, CTRL_Y, searchW, CTRL_H, Component.literal("Search"));
        searchBox.setMaxLength(64);
        searchBox.setResponder(q -> { scrollOffset = 0; rebuildFiltered(); });
        searchBox.setSuggestion("Search\u2026");
        addRenderableWidget(searchBox);

        // ── Row 1: after the search box ───────────────────────────────────────
        int bx = lx + searchW + 4;

        addRenderableWidget(Button.builder(Component.literal("Refresh"), b -> {
            if (MidiCraftClientClient.channel != null) {
                MidiCraftClientClient.channel.requestSongList();
                MidiCraftClientClient.channel.requestPlaylistList();
                MidiCraftClientClient.channel.requestMyPlaylists();
            }
        }).pos(bx, CTRL_Y).size(48, CTRL_H).build());

        bx += 51;

        addRenderableWidget(Button.builder(Component.literal(octaveLabel()), b -> {
            ClientSongPlayer.octaveShift = !ClientSongPlayer.octaveShift;
            b.setMessage(Component.literal(octaveLabel()));
        }).tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
            "Octave fold: ON squeezes every note into the note-block range so it plays "
          + "exactly like the server will. OFF plays the true pitch across the full range."
        ))).pos(bx, CTRL_Y).size(100, CTRL_H).build());

        bx += 103;

        addRenderableWidget(Button.builder(Component.literal(autoplayLabel()), b -> {
            MidiCraftClientClient.channel.autoplay = !MidiCraftClientClient.channel.autoplay;
            b.setMessage(Component.literal(autoplayLabel()));
        }).tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
            "Autoplay: when ON, a random song plays after each one finishes — "
          + "from the playlist you're playing, or from all songs if none."
        ))).pos(bx, CTRL_Y).size(104, CTRL_H).build());


        // ── Row 2: anchored at the list's left edge ───────────────────────────
        int bx2 = lx;

        addRenderableWidget(Button.builder(Component.literal("+ Submit Song"),
            b -> minecraft.gui.setScreen(new ImportSongScreen(this)))
            .pos(bx2, CTRL_Y2).size(80, CTRL_H).build());

        bx2 += 83;

        addRenderableWidget(Button.builder(Component.literal("\uD83C\uDFB9 Soundfonts"),
            b -> minecraft.gui.setScreen(new SoundFontScreen(this)))
            .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                "Share your .sf2/.ogg soundfonts with the server so everyone hears them.")))
            .pos(bx2, CTRL_Y2).size(96, CTRL_H).build());

        bx2 += 99;

        addRenderableWidget(Button.builder(Component.literal("Stop"), b -> {
            ClientSongPlayer.stop();
            if (MidiCraftClientClient.hud != null) MidiCraftClientClient.hud.clearNowPlaying();
            if (MidiCraftClientClient.channel != null)
                MidiCraftClientClient.channel.sendAction(
                    com.midicraft.client.network.ModProtocol.ACTION_STOP);
        }).pos(bx2, CTRL_Y2).size(34, CTRL_H).build());

        bx2 += 37;

        pauseButton = addRenderableWidget(Button.builder(Component.literal("Pause"), b -> {
            if (ClientSongPlayer.isPlaying() || ClientSongPlayer.isPaused()) {
                ClientSongPlayer.togglePause();
                b.setMessage(Component.literal(ClientSongPlayer.isPaused() ? "Resume" : "Pause"));
            } else if (MidiCraftClientClient.channel != null) {
                MidiCraftClientClient.channel.sendAction(
                    com.midicraft.client.network.ModProtocol.ACTION_PAUSE);
            }
        }).pos(bx2, CTRL_Y2).size(44, CTRL_H).build());

        bx2 += 47;

        addRenderableWidget(Button.builder(Component.literal("+ New Playlist"),
            b -> minecraft.gui.setScreen(new CreatePlaylistScreen(this)))
            .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                "Create a new playlist. It'll appear under \"My Playlists\".")))
            .pos(bx2, CTRL_Y2).size(84, CTRL_H).build());

        bx2 += 87;

        // Admin button — only shown if player has admin permission
        if (MidiCraftClientClient.channel != null && MidiCraftClientClient.channel.canAdmin) {
            addRenderableWidget(Button.builder(
                Component.literal("§c★ Admin"), b ->
                    minecraft.gui.setScreen(new AdminPanelScreen(this)))
                .pos(bx2, CTRL_Y2).size(55, CTRL_H).build());
        }

        rebuildFiltered();
    }

    private void switchTab(int tab) { activeTab = tab; scrollOffset = 0; rebuildFiltered(); }

    private static String octaveLabel() {
        return ClientSongPlayer.octaveShift ? "[X] Octave" : "[ ] Octave";
    }

    private static String autoplayLabel() {
        return MidiCraftClientClient.channel.autoplay ? "[X] Autoplay" : "[ ] Autoplay";
    }

    private void rebuildFiltered() {
        String q = searchBox.getValue().toLowerCase(Locale.ROOT);
        filteredSongs  = new ArrayList<>();
        filteredPublic = new ArrayList<>();
        filteredMine   = new ArrayList<>();
        for (ClientSong s : MidiCraftClientClient.channel.songList)
            if (q.isEmpty() || s.getName().toLowerCase().contains(q)
                    || s.getAuthor().toLowerCase().contains(q))
                filteredSongs.add(s);
        for (ClientPlaylist p : MidiCraftClientClient.channel.playlistList)
            if (q.isEmpty() || p.getName().toLowerCase().contains(q)
                    || p.getCreator().toLowerCase().contains(q))
                filteredPublic.add(p);
        for (ClientPlaylist p : MidiCraftClientClient.channel.myPlaylistList)
            if (q.isEmpty() || p.getName().toLowerCase().contains(q))
                filteredMine.add(p);
        searchBox.setSuggestion(searchBox.getValue().isEmpty() ? "Search\u2026" : "");
    }

    private List<?> active() {
        return switch (activeTab) {
            case 1  -> filteredPublic;
            case 2  -> filteredMine;
            default -> filteredSongs;
        };
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        // Auto-rebuild whenever server sends new data (tracks by timestamp)
        long upd = MidiCraftClientClient.channel.lastDataUpdate;
        if (upd != lastDataUpdate) {
            lastDataUpdate = upd;
            rebuildFiltered();
        }

        g.fill(0, 0, width, height, BG);

        int lx      = (width - LIST_W) / 2;
        int visRows = (height - LIST_Y - FOOTER_H - 2) / ROW_H;

        // ── Column headers ────────────────────────────────────────────────────
        if (activeTab == 0) {
            // Headers aligned to match row render positions exactly
            g.text(font, "\u00a77Name",   lx + sx(22),  COL_Y, GRAY, false);
            g.text(font, "\u00a77Author", lx + sx(225), COL_Y, GRAY, false);
            g.text(font, "\u00a77Time",   lx + sx(330), COL_Y, GRAY, false);
            g.text(font, "\u00a77\u2665",lx + sx(375), COL_Y, GRAY, false);
            g.text(font, "\u00a77\u25b6",lx + sx(425), COL_Y, GRAY, false);
        } else {
            g.text(font, "\u00a77Name",    lx + sx(4),   COL_Y, GRAY, false);
            g.text(font, "\u00a77Creator", lx + sx(240), COL_Y, GRAY, false);
            g.text(font, "\u00a77Songs",   lx + sx(390), COL_Y, GRAY, false);
            g.text(font, "\u00a77\u2665",  lx + sx(460), COL_Y, GRAY, false);
        }
        g.fill(lx, DIV_Y, lx + LIST_W, DIV_Y + 1, DIV);

        // ── Now playing strip ─────────────────────────────────────────────────
        // Ask the player itself, so the highlight clears when a song ends or is stopped
        boolean active = ClientSongPlayer.isPlaying() || ClientSongPlayer.isPaused();
        UUID playingId = active ? ClientSongPlayer.currentSongId() : null;
        if (pauseButton != null)
            pauseButton.setMessage(Component.literal(ClientSongPlayer.isPaused() ? "Resume" : "Pause"));

        hoveredRow = -1;

        // ── Rows ──────────────────────────────────────────────────────────────
        for (int i = 0; i < visRows; i++) {
            int idx = scrollOffset + i;
            if (idx >= active().size()) break;
            int rowY = LIST_Y + i * ROW_H;
            boolean hov = mouseX >= lx && mouseX < lx + LIST_W
                       && mouseY >= rowY && mouseY < rowY + ROW_H;
            if (hov) hoveredRow = idx;

            if (activeTab == 0) renderSongRow(g, lx, rowY, i, idx, hov, playingId);
            else                renderPlaylistRow(g, lx, rowY, i, idx, hov);
        }

        // ── Scrollbar ─────────────────────────────────────────────────────────
        int total = active().size();
        if (total > visRows && visRows > 0) {
            int sbX = lx + LIST_W + 2;
            int sbH = visRows * ROW_H;
            int thH = Math.max(12, sbH * visRows / total);
            int thY = LIST_Y + (sbH - thH) * scrollOffset / Math.max(1, total - visRows);
            g.fill(sbX, LIST_Y, sbX + 3, LIST_Y + sbH, 0xFF333333);
            g.fill(sbX, thY, sbX + 3, thY + thH, ACCENT);
        }

        if (total == 0) {
            String msg = !MidiCraftClientClient.channel.connectedToMidiServer
                ? "\u00a7cNot connected to a MidiCraft server."
                : searchBox.getValue().isEmpty() ? "\u00a77Nothing here." : "\u00a77No results.";
            g.centeredText(font, msg, width / 2, height / 2, GRAY);
        }

        // ── Footer ────────────────────────────────────────────────────────────
        g.text(font, "\u00a77" + total + (activeTab == 0 ? " songs" : " playlists")
            + "  \u00a77[ESC] Close", 4, height - FOOTER_H, GRAY, false);

        // Show now playing in footer
        if (playingId != null) {
            String nowName = ClientSongPlayer.isPaused() ? "\u00a7e\u23f8 Paused" : "\u00a7d\u266b Playing";
            for (ClientSong s : MidiCraftClientClient.channel.songList)
                if (s.getId().equals(playingId)) {
                    nowName = (ClientSongPlayer.isPaused() ? "\u00a7e\u23f8 " : "\u00a7d\u266b ") + s.getName(); break;
                }
            g.text(font, nowName, width - 160, height - FOOTER_H, WHITE, false);
        }
        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    private void renderSongRow(GuiGraphicsExtractor g, int lx, int rowY, int i, int idx,
                                   boolean hov, java.util.UUID playingId) {
        ClientSong s = filteredSongs.get(idx);
        int ty = rowY + (ROW_H - 7) / 2;
        boolean playing = s.getId().equals(playingId);
        int rowBg = playing ? 0xFF1A2A1A : (hov ? 0xFF2A2A4E : (i%2==0 ? 0xFF1A1A2E : 0xFF16162A));
        g.fill(lx, rowY, lx + LIST_W, rowY + ROW_H, rowBg);

        // Item icon
        g.item(blockToItem(s.getBlock()), lx + sx(2), rowY);
        // Name, author, duration, likes, plays
        g.text(font, trunc(s.getName(), 28), lx + sx(22), ty, playing ? 0xFF55FF55 : 0xFFFFFFFF, false);
        g.text(font, trunc(s.getAuthor(), 16), lx + sx(225), ty, 0xFFAAAAAA, false);
        String dur = fmtMs(MidiCraftClientClient.channel.durationCache
            .getOrDefault(s.getId(), s.getDurationMs()));
        g.text(font, dur, lx + sx(330), ty, 0xFFAAAAAA, false);
        g.text(font, "§c♥ " + s.getLikes(), lx + sx(375), ty, 0xFFAAAAAA, false);
        g.text(font, "§7▶ " + s.getPlayCount(), lx + sx(425), ty, 0xFFAAAAAA, false);

        // Hover: Tracks button (compose/admin only)
        if (hov && (MidiCraftClientClient.channel.canCompose || MidiCraftClientClient.channel.canAdmin)) {
            int tx = lx + LIST_W - 50;
            g.fill(tx, rowY+1, tx+48, rowY+ROW_H-1, 0xFF0A1A2A);
            g.text(font, "§bTracks", tx+2, ty, 0xFFFFFFFF, false);
        }
    }

    private void renderPlaylistRow(GuiGraphicsExtractor g, int lx, int rowY, int i, int idx, boolean hov) {
        java.util.List<?> list = activeTab == 1 ? (java.util.List<?>)filteredPublic
                                                : (java.util.List<?>)filteredMine;
        com.midicraft.client.data.ClientPlaylist pl =
            (com.midicraft.client.data.ClientPlaylist) list.get(idx);
        int ty = rowY + (ROW_H - 7) / 2;
        g.fill(lx, rowY, lx + LIST_W, rowY + ROW_H,
            hov ? 0xFF2A2A4E : (i%2==0 ? 0xFF1A1A2E : 0xFF16162A));
        g.item(blockToItem(pl.getBlock()), lx + sx(2), rowY);
        g.text(font, trunc(pl.getName(), 28),    lx + sx(22),  ty, 0xFFFFFFFF, false);
        g.text(font, trunc(pl.getCreator(), 20), lx + sx(240), ty, 0xFFAAAAAA, false);
        g.text(font, pl.getSongCount() + " songs", lx + sx(390), ty, 0xFFAAAAAA, false);
        g.text(font, "§c♥ " + pl.getLikes(), lx + sx(460), ty, 0xFFAAAAAA, false);

        // Hover: change-icon button for the owner or an admin
        java.util.UUID me = (minecraft != null && minecraft.player != null) ? minecraft.player.getUUID() : null;
        boolean canEdit = pl.getAuthorUuid() != null
            && ((me != null && pl.getAuthorUuid().equals(me)) || MidiCraftClientClient.channel.canAdmin);
        if (hov && canEdit) {
            int bx = lx + LIST_W - 52;
            g.fill(bx, rowY+1, bx+50, rowY+ROW_H-1, 0xFF2A1A3A);
            g.text(font, "§dIcon", bx+2, ty, 0xFFFFFFFF, false);
        }
    }

    static net.minecraft.world.item.ItemStack blockToItem(String block) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
            net.minecraft.resources.Identifier.fromNamespaceAndPath("minecraft", block.toLowerCase()))
            .map(ref -> new net.minecraft.world.item.ItemStack(ref.value().asItem()))
            .orElseGet(() -> new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.MUSIC_DISC_CAT));
    }

    private void showMessage(String text) {
        if (minecraft.player != null)
            minecraft.player.sendSystemMessage(net.minecraft.network.chat.Component.literal(text));
    }

    private String trunc(String s, int max) {
        max = Math.max(4, max * LIST_W / LIST_W_MAX); // fewer characters on narrow screens
       
        return s.length() > max ? s.substring(0, max - 1) + "\u2026" : s;
    }
    private static String fmtMs(long ms) {
        long s = ms / 1000;
        return s / 60 + ":" + String.format("%02d", s % 60);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean bl) {
        if (super.mouseClicked(event, bl)) return true;
        if (searchBox.isFocused()) return false;

        int lx = (width - LIST_W) / 2;
        int visRows = (height - LIST_Y - FOOTER_H - 2) / ROW_H;

        if (hoveredRow < 0) return false;

        if (activeTab == 0 && hoveredRow < filteredSongs.size()) {
            ClientSong song = filteredSongs.get(hoveredRow);

            if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT) {
                // Right-click = like/unlike
                if (MidiCraftClientClient.channel.connectedToMidiServer)
                    MidiCraftClientClient.channel.likeSong(song.getId());
                return true;
            }

            if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) {
                // Check if Tracks button was clicked (compose/admin only)
                if ((MidiCraftClientClient.channel.canCompose || MidiCraftClientClient.channel.canAdmin)
                        && event.x() >= lx + LIST_W - 50 && event.x() <= lx + LIST_W) {
                    minecraft.gui.setScreen(new TrackEditScreen(this, song.getId(), song.getName()));
                    return true;
                }
                // Play song
                MidiCraftClientClient.channel.requestClientSidePlay(song.getId());
                if (MidiCraftClientClient.hud != null)
                    MidiCraftClientClient.hud.setNowPlaying(song.getId(), song.getName(),
                        song.getAuthor(), System.currentTimeMillis());
                return true;
            }
        }

        if ((activeTab == 1 || activeTab == 2) && hoveredRow < (activeTab == 1 ? filteredPublic.size() : filteredMine.size())) {
            com.midicraft.client.data.ClientPlaylist pl = (activeTab == 1)
                ? filteredPublic.get(hoveredRow)
                : filteredMine.get(hoveredRow);

            if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) {
                java.util.UUID me = (minecraft != null && minecraft.player != null) ? minecraft.player.getUUID() : null;
                boolean canEdit = pl.getAuthorUuid() != null
                    && ((me != null && pl.getAuthorUuid().equals(me)) || MidiCraftClientClient.channel.canAdmin);
                if (canEdit && event.x() >= lx + LIST_W - 52 && event.x() <= lx + LIST_W - 2) {
                    final java.util.UUID plId = pl.getId();
                    minecraft.gui.setScreen(new BlockPickerScreen(this, "Choose Playlist Icon", pl.getBlock(),
                        chosen -> MidiCraftClientClient.channel.setPlaylistBlock(plId, chosen)));
                    return true;
                }
                minecraft.gui.setScreen(new PlaylistDetailScreen(this, pl));
                return true;
            }
        }

        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double hAmt, double vAmt) {
        int total = active().size();
        int visRows = (height - LIST_Y - FOOTER_H - 2) / ROW_H;
        int maxScroll = Math.max(0, total - visRows);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset - (int) Math.signum(vAmt)));
        return true;
    }

    @Override public boolean isPauseScreen() { return false; }


    /** Scales a column position designed for the full-width list to the current list width. */
    private int sx(int x) { return x * LIST_W / LIST_W_MAX; }
}
