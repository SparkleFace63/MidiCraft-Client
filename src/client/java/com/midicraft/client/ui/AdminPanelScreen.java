package com.midicraft.client.ui;

import com.midicraft.client.MidiCraftClientClient;
import com.midicraft.client.data.ClientSong;
import com.midicraft.client.network.ModChannel;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Admin panel — review submissions, manage songs.
 * Only accessible if player has midicraft.admin permission (checked server-side too).
 */
public class AdminPanelScreen extends Screen {

    private static final int BG      = 0xCC000000;
    private static final int PANEL   = 0xFF0D0D1A;
    private static final int ROW_E   = 0xFF1A1A2E;
    private static final int ROW_H   = 0xFF2A2A4E;
    private static final int ACCENT  = 0xFF9966FF;
    private static final int WHITE   = 0xFFFFFFFF;
    private static final int GRAY    = 0xFFAAAAAA;
    private static final int GREEN   = 0xFF55FF55;
    private static final int RED     = 0xFFFF5555;
    private static final int GOLD    = 0xFFFFAA00;

    private static final int ROW_HEIGHT = 14;
    private static final int LIST_W_MAX = 560;
    /** Actual list width: shrinks to fit narrow screens (large GUI scale). Set in init(). */
    private int LIST_W = 560;
    private static final int LIST_Y     = 50;

    private enum Tab { SUBMISSIONS, SONGS, SOUNDFONTS, SETTINGS }
    private Tab activeTab = Tab.SUBMISSIONS;

    // Destructive actions arm on first click ("Sure?") and execute on the second.
    // Encodes action+target, e.g. "delsong:<uuid>", "rejsub:<uuid>", "rejsf:<filename>".
    private String armedConfirm = null;

    private final Screen parent;
    private boolean loading = false;

    private List<ModChannel.AdminSubmission> submissions = new ArrayList<>();
    private List<ClientSong> filteredSongs = new ArrayList<>();
    private int scrollOffset = 0;
    private int hoveredRow   = -1;
    private int  blockEditRow    = -1;
    private long lastDataUpdate = -1;
    private String blockSearchText = "";
    private net.minecraft.client.gui.components.EditBox blockSearchBox;
    private Button sustainedButton, radiusSetButton;
    private EditBox radiusBox;

    public AdminPanelScreen(Screen parent) {
        super(Component.literal("Admin Panel"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        LIST_W = Math.min(LIST_W_MAX, width - 12);
        int lx = (width - LIST_W) / 2;

        // Tab row: fixed-size buttons from the left, Back on the right.
        int tx = lx;
        addRenderableWidget(Button.builder(Component.literal("Submissions"),
            b -> switchTab(Tab.SUBMISSIONS)).pos(tx, 2).size(70, 14).build());
        tx += 72;
        addRenderableWidget(Button.builder(Component.literal("Songs"),
            b -> switchTab(Tab.SONGS)).pos(tx, 2).size(50, 14).build());
        tx += 52;
        addRenderableWidget(Button.builder(Component.literal("Soundfonts"),
            b -> switchTab(Tab.SOUNDFONTS)).pos(tx, 2).size(62, 14).build());
        tx += 64;
        addRenderableWidget(Button.builder(Component.literal("Settings"),
            b -> switchTab(Tab.SETTINGS)).pos(tx, 2).size(54, 14).build());
        tx += 56;
        addRenderableWidget(Button.builder(Component.literal("Refresh"),
            b -> { armedConfirm = null;
                   if (activeTab == Tab.SUBMISSIONS) loadSubmissions();
                   else if (activeTab == Tab.SOUNDFONTS) loadPendingSoundfonts();
                   else if (activeTab == Tab.SETTINGS) MidiCraftClientClient.channel.adminGetSettings();
                   else { MidiCraftClientClient.channel.requestSongList(); rebuildSongs(); } })
            .pos(tx, 2).size(48, 14).build());

        addRenderableWidget(Button.builder(Component.literal("\u2190 Back"), b -> onClose())
            .pos(width - 52, 2).size(48, 14).build());

        // Settings tab widgets (only visible on that tab)
        int sy = LIST_Y + 6;
        sustainedButton = addRenderableWidget(Button.builder(Component.literal("Toggle"),
            b -> MidiCraftClientClient.channel.adminToggleSustained())
            .pos(lx + LIST_W - 64, sy).size(60, 16).build());
        radiusBox = new EditBox(font, lx + LIST_W - 130, sy + 26, 60, 16, Component.literal("Radius"));
        radiusBox.setMaxLength(4);
        addRenderableWidget(radiusBox);
        radiusSetButton = addRenderableWidget(Button.builder(Component.literal("Set"),
            b -> {
                try {
                    int r = Integer.parseInt(radiusBox.getValue().trim());
                    MidiCraftClientClient.channel.adminSetRadius(r);
                } catch (NumberFormatException ignored) {}
            }).pos(lx + LIST_W - 64, sy + 26).size(60, 16).build());

        blockSearchBox = new EditBox(font, 0, 0, 220, 14,
            Component.literal("Search blocks..."));
        blockSearchBox.setMaxLength(64);
        blockSearchBox.setVisible(false);
        blockSearchBox.setResponder(text -> blockSearchText = text);
        addRenderableWidget(blockSearchBox);

        updateTabWidgets();
        if (activeTab == Tab.SUBMISSIONS) loadSubmissions();
        else if (activeTab == Tab.SOUNDFONTS) loadPendingSoundfonts();
        else if (activeTab == Tab.SETTINGS) MidiCraftClientClient.channel.adminGetSettings();
        else rebuildSongs();
    }

    private void switchTab(Tab tab) {
        activeTab = tab; scrollOffset = 0; armedConfirm = null;
        blockEditRow = -1; blockSearchBox.setVisible(false);
        updateTabWidgets();
        switch (tab) {
            case SUBMISSIONS -> loadSubmissions();
            case SONGS       -> rebuildSongs();
            case SOUNDFONTS  -> loadPendingSoundfonts();
            case SETTINGS    -> MidiCraftClientClient.channel.adminGetSettings();
        }
    }

    private void updateTabWidgets() {
        boolean settings = activeTab == Tab.SETTINGS;
        sustainedButton.visible = settings;
        radiusBox.setVisible(settings);
        radiusSetButton.visible = settings;
    }

    private void loadSubmissions() {
        loading = true;
        submissions.clear();
        MidiCraftClientClient.channel.adminGetSubmissions(() -> {
            submissions = new ArrayList<>(MidiCraftClientClient.channel.pendingSubmissions);
            loading = false;
        });
    }

    private void loadPendingSoundfonts() {
        loading = true;
        MidiCraftClientClient.channel.adminGetPendingSoundfonts(() -> loading = false);
    }

    private void rebuildSongs() {
        filteredSongs = new ArrayList<>(MidiCraftClientClient.channel.songList);
    }

    private void rebuildSongsAfterDelay() {
        new Thread(() -> {
            try { Thread.sleep(500); } catch (Exception ignored) {}
            net.minecraft.client.Minecraft.getInstance().execute(() -> {
                MidiCraftClientClient.channel.requestSongList();
                net.minecraft.client.Minecraft.getInstance().execute(this::rebuildSongs);
            });
        }, "AdminSongRefresh").start();
    }

    @Override
    public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, BG);
        g.centeredText(font, "\u00a7cAdmin Panel", width / 2, 18, WHITE);

        if (loading) {
            g.centeredText(font, "\u00a77Loading\u2026", width / 2, height / 2, GRAY);
            super.extractRenderState(g, mouseX, mouseY, delta); return;
        }

        int lx = (width - LIST_W) / 2;

        // Auto-rebuild songs list when server sends updated data
        long upd = MidiCraftClientClient.channel.lastDataUpdate;
        if (upd != lastDataUpdate && activeTab == Tab.SONGS) {
            lastDataUpdate = upd;
            rebuildSongs();
        }

        if (activeTab == Tab.SUBMISSIONS)      renderSubmissions(g, lx, mouseX, mouseY);
        else if (activeTab == Tab.SOUNDFONTS)  renderSoundfonts(g, lx, mouseX, mouseY);
        else if (activeTab == Tab.SETTINGS)    renderSettings(g, lx);
        else                                   renderSongs(g, lx, mouseX, mouseY);

        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    // ── Submissions tab ───────────────────────────────────────────────────────

    private void renderSubmissions(GuiGraphicsExtractor g, int lx, int mx, int my) {
        int colY = LIST_Y - 11;
        // Text columns share the space left of the buttons: name 45%, author 30%, submitter 25%
        int area = (lx + LIST_W - 165) - (lx + 4) - 6;
        int nameW = area * 45 / 100, authW = area * 30 / 100, subW = area - nameW - authW - 8;
        int authX = lx + 4 + nameW + 4, subX = authX + authW + 4;
        g.text(font, "\u00a77Song Name",    lx + 4, colY, GRAY, false);
        g.text(font, "\u00a77Author",       authX,  colY, GRAY, false);
        g.text(font, "\u00a77Submitted By", subX,   colY, GRAY, false);
        g.fill(lx, LIST_Y - 2, lx + LIST_W, LIST_Y - 1, 0x44FFFFFF);

        if (submissions.isEmpty()) {
            g.centeredText(font, "\u00a7aNo pending submissions!", width / 2, height / 2, GREEN);
            return;
        }

        int visRows = (height - LIST_Y - 12) / ROW_HEIGHT;
        hoveredRow = -1;

        for (int i = 0; i < visRows; i++) {
            int idx = scrollOffset + i;
            if (idx >= submissions.size()) break;
            ModChannel.AdminSubmission s = submissions.get(idx);
            int rowY = LIST_Y + i * ROW_HEIGHT;
            boolean hov = mx >= lx && mx < lx + LIST_W && my >= rowY && my < rowY + ROW_HEIGHT;
            if (hov) hoveredRow = idx;

            g.fill(lx, rowY, lx + LIST_W, rowY + ROW_HEIGHT, hov ? ROW_H : (i%2==0 ? ROW_E : 0xFF16162A));
            int ty = rowY + (ROW_HEIGHT - 7) / 2;

            g.text(font, fit(s.name(),      nameW), lx + 4, ty, WHITE, false);
            g.text(font, fit(s.author(),    authW), authX,  ty, GRAY,  false);
            g.text(font, fit(s.submitter(), subW),  subX,   ty, 0xFFAAAAAA, false);

            // Buttons: Listen | Approve | Reject
            // Buttons always at right edge — guaranteed not to overlap submitter column
            int bx = lx + LIST_W - 165;
            g.fill(bx,      rowY+1, bx+50,  rowY+ROW_HEIGHT-1, 0xFF0A1A2A);
            g.fill(bx + 53, rowY+1, bx+106, rowY+ROW_HEIGHT-1, 0xFF0A2A0A);
            g.fill(bx+109,  rowY+1, bx+162, rowY+ROW_HEIGHT-1, 0xFF2A0A0A);
            g.text(font, "\u00a7bListen",  bx + 3,      ty, WHITE, false);
            g.text(font, "\u00a7aApprove", bx + 56,     ty, GREEN, false);
            boolean armedRej = ("rejsub:" + s.id()).equals(armedConfirm);
            g.text(font, armedRej ? "\u00a7eSure?" : "\u00a7cReject",
                bx + 112, ty, armedRej ? GOLD : RED, false);
        }

        g.text(font, "\u00a77" + submissions.size() + " pending", 4, height - 10, GRAY, false);
    }

    // ── Settings tab ──────────────────────────────────────────────────────────

    private int shownRadius = -1; // last server radius copied into the box

    private void renderSettings(GuiGraphicsExtractor g, int lx) {
        var ch = MidiCraftClientClient.channel;
        // Follow the server's value unless the admin is typing in the box
        if (ch.adminRadius != shownRadius && !radiusBox.isFocused()) {
            shownRadius = ch.adminRadius;
            radiusBox.setValue(String.valueOf(shownRadius));
        }
        int sy = LIST_Y + 6;
        g.fill(lx, sy - 4, lx + LIST_W, sy + 48, 0xFF16162A);
        g.text(font, "Sustained notes: " + (ch.adminSustained ? "\u00a7aON" : "\u00a7cOFF"),
            lx + 6, sy + 4, WHITE, false);
        g.text(font, "\u00a77Notes ring out instead of short plucks (everyone)", lx + 6, sy + 14, GRAY, false);
        g.text(font, "Broadcast radius: \u00a7e" + ch.adminRadius + "\u00a7f blocks",
            lx + 6, sy + 30, WHITE, false);
        g.text(font, "\u00a77max " + ch.adminMaxRadius, lx + 6, sy + 40, GRAY, false);
        g.text(font, "\u00a78Both settings are saved and survive restarts.", lx + 6, sy + 58, GRAY, false);
    }

    // ── Soundfonts tab ────────────────────────────────────────────────────────

    private void renderSoundfonts(GuiGraphicsExtractor g, int lx, int mx, int my) {
        int colY = LIST_Y - 11;
        int sfArea = (lx + LIST_W - 112) - (lx + 4) - 6;
        int fileW = sfArea * 65 / 100, upX = lx + 4 + fileW + 4, upW = sfArea - fileW - 4;
        g.text(font, "\u00a77Soundfont File", lx + 4, colY, GRAY, false);
        g.text(font, "\u00a77Uploaded By",    upX,    colY, GRAY, false);
        g.fill(lx, LIST_Y - 2, lx + LIST_W, LIST_Y - 1, 0x44FFFFFF);

        java.util.List<ModChannel.PendingSoundfont> sfs = MidiCraftClientClient.channel.pendingSoundfonts;
        if (sfs.isEmpty()) {
            g.centeredText(font, "\u00a7aNo soundfonts awaiting approval!", width / 2, height / 2, GREEN);
            return;
        }

        int visRows = (height - LIST_Y - 12) / ROW_HEIGHT;
        hoveredRow = -1;
        for (int i = 0; i < visRows; i++) {
            int idx = scrollOffset + i;
            if (idx >= sfs.size()) break;
            ModChannel.PendingSoundfont s = sfs.get(idx);
            int rowY = LIST_Y + i * ROW_HEIGHT;
            boolean hov = mx >= lx && mx < lx + LIST_W && my >= rowY && my < rowY + ROW_HEIGHT;
            if (hov) hoveredRow = idx;

            g.fill(lx, rowY, lx + LIST_W, rowY + ROW_HEIGHT, hov ? ROW_H : (i%2==0 ? ROW_E : 0xFF16162A));
            int ty = rowY + (ROW_HEIGHT - 7) / 2;

            String icon = s.isOgg() ? "\uD83D\uDD0A " : "\uD83C\uDFB9 ";
            g.text(font, fit(icon + s.filename(), fileW), lx + 4, ty, WHITE, false);
            g.text(font, fit(s.uploader(), upW),          upX,    ty, GRAY,  false);

            // Buttons: Approve | Reject
            int bx = lx + LIST_W - 112;
            boolean armedRej = ("rejsf:" + s.filename()).equals(armedConfirm);
            g.fill(bx,      rowY+1, bx+52,  rowY+ROW_HEIGHT-1, 0xFF0A2A0A);
            g.fill(bx + 55, rowY+1, bx+107, rowY+ROW_HEIGHT-1, 0xFF2A0A0A);
            g.text(font, "\u00a7aApprove", bx + 3, ty, GREEN, false);
            g.text(font, armedRej ? "\u00a7eSure?" : "\u00a7cReject", bx + 58, ty, armedRej ? GOLD : RED, false);
        }
        g.text(font, "\u00a77" + sfs.size() + " pending", 4, height - 10, GRAY, false);
    }

    // ── Songs tab ─────────────────────────────────────────────────────────────

    private void renderSongs(GuiGraphicsExtractor g, int lx, int mx, int my) {
        int colY = LIST_Y - 11;
        int b0x = songButtonX(lx, 0);
        int likesX = b0x - 30, playsX = likesX - 36;
        int songArea = playsX - (lx + 24) - 6;
        int sNameW = songArea * 60 / 100, sAuthX = lx + 24 + sNameW + 4, sAuthW = songArea - sNameW - 4;
        g.text(font, "\u00a77Name",   lx + 24, colY, GRAY, false);
        g.text(font, "\u00a77Author", sAuthX,  colY, GRAY, false);
        g.text(font, "\u00a77\u25b6",  playsX,  colY, GRAY, false);
        g.text(font, "\u00a77\u2665",  likesX,  colY, GRAY, false);
        g.fill(lx, LIST_Y - 2, lx + LIST_W, LIST_Y - 1, 0x44FFFFFF);

        int visRows = (height - LIST_Y - 12) / ROW_HEIGHT;
        hoveredRow = -1;

        for (int i = 0; i < visRows; i++) {
            int idx = scrollOffset + i;
            if (idx >= filteredSongs.size()) break;
            ClientSong s = filteredSongs.get(idx);
            int rowY = LIST_Y + i * ROW_HEIGHT;
            boolean hov = mx >= lx && mx < lx + LIST_W && my >= rowY && my < rowY + ROW_HEIGHT;
            if (hov) hoveredRow = idx;

            g.fill(lx, rowY, lx + LIST_W, rowY + ROW_HEIGHT, hov ? ROW_H : (i%2==0 ? ROW_E : 0xFF16162A));
            int ty = rowY + (ROW_HEIGHT - 7) / 2;

            g.item(blockToItem(s.getBlock()), lx + 4, rowY);
            g.text(font, fit(s.getName(),   sNameW), lx + 24, ty, WHITE, false);
            g.text(font, fit(s.getAuthor(), sAuthW), sAuthX,  ty, GRAY,  false);
            g.text(font, "\u00a77\u25b6" + s.getPlayCount(), playsX, ty, GRAY, false);
            g.text(font, "\u00a7c\u2665" + s.getLikes(),    likesX, ty, GRAY, false);

            // Buttons always visible
            {
                int b0 = songButtonX(lx, 0), b1 = songButtonX(lx, 1);
                int b2 = songButtonX(lx, 2), b3 = songButtonX(lx, 3);
                g.fill(b0, rowY+1, b0+52, rowY+ROW_HEIGHT-1, hov ? 0xFF2A4A2A : 0xFF1A2A1A);
                g.text(font, "\u00a7aEdit",    b0+3, ty, WHITE, false);
                g.fill(b1, rowY+1, b1+52, rowY+ROW_HEIGHT-1, hov ? 0xFF2A2A5E : 0xFF1A1A3A);
                g.fill(b2, rowY+1, b2+52, rowY+ROW_HEIGHT-1, hov ? 0xFF0A2A4A : 0xFF0A1A2A);
                g.fill(b3, rowY+1, b3+52, rowY+ROW_HEIGHT-1, hov ? 0xFF4A0A0A : 0xFF2A0A0A);
                g.text(font, "\u00a77Block",   b1+3, ty, 0xFFDDDDDD, false);
                g.text(font, "\u00a7bTracks",  b2+3, ty, WHITE,      false);
                boolean armedDel = ("delsong:" + s.getId()).equals(armedConfirm);
                g.text(font, armedDel ? "\u00a7eSure?" : "\u00a7cDelete",
                    b3+3, ty, armedDel ? GOLD : RED, false);
            }
        }

        if (filteredSongs.isEmpty())
            g.centeredText(font, "\u00a77No songs.", width / 2, height / 2, GRAY);

        // Block editor dropdown
        if (blockEditRow >= 0 && blockEditRow < filteredSongs.size()
                && blockEditRow >= scrollOffset
                && blockEditRow < scrollOffset + visRows) {
            int rowY = LIST_Y + (blockEditRow - scrollOffset) * ROW_HEIGHT;
            int b1 = songButtonX(lx, 1); // dropdown opens below the Block button
            int px = b1, py = rowY + ROW_HEIGHT;
            int pw = 222, maxShown = 8;

            // Position the search box
            blockSearchBox.setX(px);
            blockSearchBox.setY(py);
            blockSearchBox.setWidth(pw);

            String q = blockSearchText.toLowerCase().trim();
            int iy = py + 16, shown = 0;
            var reg = net.minecraft.core.registries.BuiltInRegistries.BLOCK;
            int matchCount = 0;
            for (net.minecraft.resources.Identifier loc : reg.keySet()) {
                String blockId = loc.getPath();
                if (!q.isEmpty() && !blockId.contains(q)) continue;
                matchCount++;
                if (matchCount > maxShown) break;
            }
            int dropH = 16 + Math.min(matchCount, maxShown) * 12 + 2;
            g.fill(px - 1, py - 1, px + pw + 1, py + dropH, 0xFF9966FF);
            g.fill(px, py, px + pw, py + dropH, 0xFF0D0D22);

            iy = py + 16;
            for (net.minecraft.resources.Identifier loc : reg.keySet()) {
                if (shown >= maxShown) break;
                String blockId = loc.getPath();
                if (!q.isEmpty() && !blockId.contains(q)) continue;
                boolean hov2 = mx >= px && mx < px + pw && my >= iy && my < iy + 12;
                if (hov2) g.fill(px, iy, px + pw, iy + 12, 0xFF2A2A6E);
                g.text(font, "\u00a77" + blockId, px + 3, iy + 2, WHITE, false);
                iy += 12; shown++;
            }
            if (shown == 0)
                g.text(font, "\u00a77No results", px + 3, py + 18, GRAY, false);
        }

        g.text(font, "\u00a77" + filteredSongs.size() + " songs", 4, height - 10, GRAY, false);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean bl) {
        if (super.mouseClicked(event, bl)) return true;
        if (event.button() != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) return false;

        // Any click clears a pending "Sure?" arm; destructive buttons re-arm below.
        final String armed = armedConfirm;
        armedConfirm = null;

        int lx = (width - LIST_W) / 2;

        // ── Block picker dropdown — check FIRST before hoveredRow guard ──────
        // Dropdown renders below the list rows so hoveredRow may be -1 when clicking it
        if (activeTab == Tab.SONGS && blockEditRow >= 0 && blockEditRow < filteredSongs.size()) {
            ClientSong bs = filteredSongs.get(blockEditRow);
            int rowYb = LIST_Y + (blockEditRow - scrollOffset) * ROW_HEIGHT;
            int b1b = songButtonX(lx, 1);
            int pyb  = rowYb + ROW_HEIGHT;
            int itemStartY = pyb + 16;
            int pw = 222;
            // Click inside dropdown area
            int ey = (int) event.y();
            if ((int)event.x() >= b1b && (int)event.x() < b1b + pw && ey >= pyb) {
                if (ey >= itemStartY) {
                    // Determine which visible item was clicked by index
                    int clickedIdx = (ey - itemStartY) / 12;
                    String q = blockSearchText.toLowerCase().trim();
                    int shown = 0;
                    var reg = net.minecraft.core.registries.BuiltInRegistries.BLOCK;
                    for (net.minecraft.resources.Identifier loc : reg.keySet()) {
                        if (shown > clickedIdx) break;
                        String blockId = loc.getPath();
                        if (!q.isEmpty() && !blockId.contains(q)) continue;
                        if (shown == clickedIdx) {
                            MidiCraftClientClient.channel.adminSetBlock(bs.getId(), blockId);
                            blockEditRow = -1;
                            blockSearchBox.setVisible(false);
                            blockSearchText = "";
                            blockSearchBox.setValue("");
                            rebuildSongsAfterDelay(); // refresh admin panel + global song list
                            return true;
                        }
                        shown++;
                    }
                }
                // Click inside dropdown but no item hit — consume event
                return true;
            }
            // Click outside dropdown — close it
            blockEditRow = -1;
            blockSearchBox.setVisible(false);
            blockSearchText = "";
            blockSearchBox.setValue("");
            // Don't return — let the click fall through to normal handling
        }

        if (hoveredRow < 0) return false;

        if (activeTab == Tab.SUBMISSIONS && hoveredRow < submissions.size()) {
            ModChannel.AdminSubmission s = submissions.get(hoveredRow);
            int bx = lx + LIST_W - 165;

            if (event.x() >= bx && event.x() <= bx + 50) {
                // Listen — download and play the submission MIDI
                previewSubmission(s);
                return true;
            }
            if (event.x() >= bx + 53 && event.x() <= bx + 106) {
                // Approve
                MidiCraftClientClient.channel.adminApprove(s.id());
                submissions.remove(hoveredRow);
                scheduleReload();
                return true;
            }
            if (event.x() >= bx + 109 && event.x() <= bx + 162) {
                // Reject — confirm on second click
                String key = "rejsub:" + s.id();
                if (!key.equals(armed)) { armedConfirm = key; return true; }
                MidiCraftClientClient.channel.adminReject(s.id());
                submissions.remove(hoveredRow);
                scheduleReload();
                return true;
            }
        }

        if (activeTab == Tab.SOUNDFONTS && hoveredRow < MidiCraftClientClient.channel.pendingSoundfonts.size()) {
            ModChannel.PendingSoundfont s = MidiCraftClientClient.channel.pendingSoundfonts.get(hoveredRow);
            int bx = lx + LIST_W - 112;
            if (event.x() >= bx && event.x() <= bx + 52) {
                // Approve
                MidiCraftClientClient.channel.adminApproveSoundfont(s.filename());
                MidiCraftClientClient.channel.pendingSoundfonts.remove(hoveredRow);
                return true;
            }
            if (event.x() >= bx + 55 && event.x() <= bx + 107) {
                // Reject — confirm on second click
                String key = "rejsf:" + s.filename();
                if (!key.equals(armed)) { armedConfirm = key; return true; }
                MidiCraftClientClient.channel.adminRejectSoundfont(s.filename());
                MidiCraftClientClient.channel.pendingSoundfonts.remove(hoveredRow);
                return true;
            }
        }

        if (activeTab == Tab.SONGS && hoveredRow < filteredSongs.size()) {
            ClientSong s = filteredSongs.get(hoveredRow);
            int b0 = songButtonX(lx, 0); // Edit
            int b1 = songButtonX(lx, 1); // Block
            int b2 = songButtonX(lx, 2); // Tracks
            int b3 = songButtonX(lx, 3); // Delete
            if (event.x() >= b0 && event.x() < b0 + 52) {
                blockEditRow = -1;
                blockSearchBox.setVisible(false);
                minecraft.gui.setScreen(new SongInfoEditScreen(this, s));
                return true;
            }
            if (event.x() >= b1 && event.x() < b1 + 52) {
                // Toggle block editor
                if (blockEditRow == hoveredRow) {
                    blockEditRow = -1;
                    blockSearchBox.setVisible(false);
                    blockSearchText = "";
                    blockSearchBox.setValue("");
                } else {
                    blockEditRow = hoveredRow;
                    blockSearchText = "";
                    blockSearchBox.setValue("");
                    blockSearchBox.setVisible(true);
                    setFocused(blockSearchBox);
                }
                return true;
            }
            if (event.x() >= b2 && event.x() < b2 + 52) {
                blockEditRow = -1;
                blockSearchBox.setVisible(false);
                minecraft.gui.setScreen(new TrackEditScreen(this, s.getId(), s.getName(), true));
                return true;
            }
            if (event.x() >= b3 && event.x() < b3 + 52) {
                blockEditRow = -1;
                blockSearchBox.setVisible(false);
                // Delete — confirm on second click
                String key = "delsong:" + s.getId();
                if (!key.equals(armed)) { armedConfirm = key; return true; }
                MidiCraftClientClient.channel.adminDeleteSong(s.getId());
                filteredSongs.remove(hoveredRow);
                return true;
            }

        }

        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        int total = switch (activeTab) {
            case SUBMISSIONS -> submissions.size();
            case SOUNDFONTS  -> MidiCraftClientClient.channel.pendingSoundfonts.size();
            case SONGS       -> filteredSongs.size();
            case SETTINGS    -> 0;
        };
        int vis   = (height - LIST_Y - 12) / ROW_HEIGHT;
        scrollOffset = Math.max(0, Math.min(Math.max(0, total - vis), scrollOffset - (int) Math.signum(v)));
        return true;
    }

    private void previewSubmission(ModChannel.AdminSubmission s) {
        // Show loading indicator
        if (minecraft.player != null)
            minecraft.player.sendSystemMessage(
                net.minecraft.network.chat.Component.literal(
                    "\u00a77Downloading submission\u2026"));

        MidiCraftClientClient.channel.requestSubmissionData(s.id(), () -> {
            byte[] data = MidiCraftClientClient.channel.lastSubmissionData;
            if (data == null) return;
            try {
                java.util.List<com.midicraft.client.audio.ParsedNote> notes =
                    com.midicraft.client.audio.MidiParser.parse(data);
                long dur = notes.isEmpty() ? 0 : notes.get(notes.size()-1).tickMs() + 500;
                // Cache under the submission ID so it persists
                com.midicraft.client.data.SongCache.put(s.id(), data);
                new com.midicraft.client.audio.ClientSongPlayer(s.id(), notes, dur, 0).start();
                if (MidiCraftClientClient.hud != null)
                    MidiCraftClientClient.hud.setNowPlaying(
                        s.id(), s.name() + " [PREVIEW]", s.submitter(), System.currentTimeMillis());
            } catch (Exception e) {
                if (minecraft.player != null)
                    minecraft.player.sendSystemMessage(
                        net.minecraft.network.chat.Component.literal(
                            "\u00a7cPreview failed: " + e.getMessage()));
            }
        });
    }

    private void scheduleReload() {
        new Thread(() -> {
            try { Thread.sleep(800); } catch (Exception ignored) {}
            net.minecraft.client.Minecraft.getInstance().execute(this::loadSubmissions);
        }, "AdminReload").start();
    }

    @Override public boolean isPauseScreen() { return false; }

    private static ItemStack blockToItem(String block) {
        return BuiltInRegistries.BLOCK.get(
            Identifier.fromNamespaceAndPath("minecraft", block.toLowerCase()))
            .map(ref -> new ItemStack(ref.value().asItem()))
            .orElseGet(() -> new ItemStack(Items.MUSIC_DISC_CAT));
    }



    /** X of song-row button {@code i} (0 Edit, 1 Block, 2 Tracks, 3 Delete), right-aligned. */
    private int songButtonX(int lx, int i) { return lx + LIST_W - 55 * (4 - i); }

    /** Shortens {@code s} with an ellipsis so it fits in {@code px} pixels. */
    private String fit(String s, int px) {
        if (px <= 0) return "";
        if (font.width(s) <= px) return s;
        String e = "\u2026";
        while (!s.isEmpty() && font.width(s + e) > px) s = s.substring(0, s.length() - 1);
        return s + e;
    }
}
