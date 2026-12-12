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
    private static final int LIST_W     = 560;
    private static final int LIST_Y     = 50;

    private enum Tab { SUBMISSIONS, SONGS, SOUNDFONTS }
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

    public AdminPanelScreen(Screen parent) {
        super(Component.literal("Admin Panel"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int lx = (width - LIST_W) / 2;

        addRenderableWidget(Button.builder(Component.literal("Submissions"),
            b -> { activeTab = Tab.SUBMISSIONS; scrollOffset = 0; armedConfirm = null; loadSubmissions(); })
            .pos(lx, 2).size(80, 14).build());

        addRenderableWidget(Button.builder(Component.literal("Manage Songs"),
            b -> { activeTab = Tab.SONGS; scrollOffset = 0; armedConfirm = null; rebuildSongs(); })
            .pos(lx + 83, 2).size(80, 14).build());

        addRenderableWidget(Button.builder(Component.literal("Soundfonts"),
            b -> { activeTab = Tab.SOUNDFONTS; scrollOffset = 0; armedConfirm = null; loadPendingSoundfonts(); })
            .pos(lx + 166, 2).size(80, 14).build());

        addRenderableWidget(Button.builder(Component.literal("Refresh"),
            b -> { armedConfirm = null;
                   if (activeTab == Tab.SUBMISSIONS) loadSubmissions();
                   else if (activeTab == Tab.SOUNDFONTS) loadPendingSoundfonts();
                   else { MidiCraftClientClient.channel.requestSongList(); rebuildSongs(); } })
            .pos(lx + 249, 2).size(55, 14).build());

        addRenderableWidget(Button.builder(Component.literal("← Back"), b -> onClose())
            .pos(width - 58, 2).size(55, 14).build());

        blockSearchBox = new EditBox(font, 0, 0, 220, 14,
            Component.literal("Search blocks..."));
        blockSearchBox.setMaxLength(64);
        blockSearchBox.setVisible(false);
        blockSearchBox.setResponder(text -> blockSearchText = text);
        addRenderableWidget(blockSearchBox);

        loadSubmissions();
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
        else                                   renderSongs(g, lx, mouseX, mouseY);

        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    // ── Submissions tab ───────────────────────────────────────────────────────

    private void renderSubmissions(GuiGraphicsExtractor g, int lx, int mx, int my) {
        int colY = LIST_Y - 11;
        g.text(font, "\u00a77Song Name",   lx + 4,   colY, GRAY, false);
        g.text(font, "\u00a77Author",       lx + 210, colY, GRAY, false);
        g.text(font, "\u00a77Submitted By", lx + 370, colY, GRAY, false);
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

            g.text(font, trunc(s.name(),   22), lx + 4,   ty, WHITE, false);
            g.text(font, trunc(s.author(),  13), lx + 210, ty, GRAY,  false);
            g.text(font, trunc(s.submitter(),10), lx + 305, ty, 0xFFAAAAAA, false);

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

    // ── Soundfonts tab ────────────────────────────────────────────────────────

    private void renderSoundfonts(GuiGraphicsExtractor g, int lx, int mx, int my) {
        int colY = LIST_Y - 11;
        g.text(font, "\u00a77Soundfont File", lx + 4,   colY, GRAY, false);
        g.text(font, "\u00a77Uploaded By",    lx + 300, colY, GRAY, false);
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
            g.text(font, icon + trunc(s.filename(), 30), lx + 4,   ty, WHITE, false);
            g.text(font, trunc(s.uploader(), 14),        lx + 300, ty, GRAY,  false);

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
        g.text(font, "\u00a77Name",  lx + 24,  colY, GRAY, false);
        g.text(font, "\u00a77Author", lx + 180, colY, GRAY, false);
        g.text(font, "\u00a77\u25b6", lx + 290, colY, GRAY, false);
        g.text(font, "\u00a77\u2665", lx + 330, colY, GRAY, false);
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
            g.text(font, trunc(s.getName(),   20), lx + 24,  ty, WHITE, false);
            g.text(font, trunc(s.getAuthor(), 14), lx + 180, ty, GRAY,  false);
            g.text(font, "\u00a77\u25b6" + s.getPlayCount(), lx + 290, ty, GRAY, false);
            g.text(font, "\u00a7c\u2665" + s.getLikes(),    lx + 330, ty, GRAY, false);

            // Buttons always visible
            {
                int b3 = lx + LIST_W - 55;
                int b2 = b3 - 55;
                int b1 = b2 - 55;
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
            int b2 = lx + LIST_W - 110; // Tracks button x — anchor dropdown below Block button
            int b1 = b2 - 55;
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
        if (event.button() != 0) return false;

        // Any click clears a pending "Sure?" arm; destructive buttons re-arm below.
        final String armed = armedConfirm;
        armedConfirm = null;

        int lx = (width - LIST_W) / 2;

        // ── Block picker dropdown — check FIRST before hoveredRow guard ──────
        // Dropdown renders below the list rows so hoveredRow may be -1 when clicking it
        if (activeTab == Tab.SONGS && blockEditRow >= 0 && blockEditRow < filteredSongs.size()) {
            ClientSong bs = filteredSongs.get(blockEditRow);
            int rowYb = LIST_Y + (blockEditRow - scrollOffset) * ROW_HEIGHT;
            int b3b = lx + LIST_W - 55;
            int b2b = b3b - 55;
            int b1b = b2b - 55;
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
            int b3 = lx + LIST_W - 55;   // Delete
            int b2 = b3 - 55;            // Tracks
            int b1 = b2 - 55;            // Block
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
        int total = activeTab == Tab.SUBMISSIONS ? submissions.size() : filteredSongs.size();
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

    private static String trunc(String s, int max) {
        return s.length() > max ? s.substring(0, max - 1) + "\u2026" : s;
    }
}
