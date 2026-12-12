package com.midicraft.client.ui;

import com.midicraft.client.audio.ClientSongPlayer;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/**
 * Now Playing overlay — bottom-left corner.
 * Box grows to fit long titles. Progress bar stays fixed width.
 * Shows "PAUSED" state instead of disappearing.
 */
public class NowPlayingHud implements HudElement {

    private static final int PADDING    = 5;
    private static final int BAR_H      = 3;
    private static final int MIN_BAR_W  = 100; // minimum progress bar width
    private static final int BG         = 0x99000000;
    private static final int TEXT_WHITE = 0xFFFFFFFF;
    private static final int TEXT_GRAY  = 0xFFAAAAAA;
    private static final int BAR_BG     = 0xFF444444;
    private static final int BAR_FG     = 0xFF9966FF;
    private static final int BAR_PAUSED = 0xFF666688;

    private UUID   songId;
    private String songName   = "";
    private String songAuthor = "";
    private long   startEpochMs;

    public void setNowPlaying(UUID id, String name, String author, long startMs) {
        this.songId       = id;
        this.songName     = name;
        this.songAuthor   = author;
        this.startEpochMs = startMs;
    }

    public void clearNowPlaying()  { this.songId = null; }
    public UUID getCurrentSongId() { return songId; }

    public static void register() {
        HudElementRegistry.addLast(
            Identifier.fromNamespaceAndPath("midicraft-client", "now_playing"),
            com.midicraft.client.MidiCraftClientClient.hud);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, DeltaTracker deltaTracker) {
        // Show when playing OR paused (not when stopped/cleared)
        if (songId == null) return;
        boolean playing = ClientSongPlayer.isPlaying();
        boolean paused  = ClientSongPlayer.isPaused();
        if (!playing && !paused) return;

        Minecraft mc  = Minecraft.getInstance();
        int fh        = mc.font.lineHeight;
        long elapsed  = ClientSongPlayer.elapsedMs();
        long duration = ClientSongPlayer.durationMs();

        // Truncate strings to avoid going off screen (max ~40 chars)
        String nameStr  = songName.length()   > 38 ? songName.substring(0, 36)   + "\u2026" : songName;
        String authStr  = "by " + (songAuthor.length() > 30 ? songAuthor.substring(0, 28) + "\u2026" : songAuthor);
        String timeStr  = fmt(elapsed) + " / " + fmt(duration);
        String pauseStr = paused ? "  \u00a7e[PAUSED]" : "";

        // Box width: fit the widest text, but at least MIN_BAR_W + padding
        int textW = Math.max(
            Math.max(mc.font.width(nameStr), mc.font.width(authStr + pauseStr)),
            Math.max(mc.font.width(timeStr), MIN_BAR_W)
        );
        int barW  = Math.max(MIN_BAR_W, textW);
        int boxW  = barW + PADDING * 2;
        int boxH  = PADDING + fh + 2 + fh + 2 + BAR_H + fh + PADDING;

        int screenH = mc.getWindow().getGuiScaledHeight();
        int x = 4, y = screenH - boxH - 4;

        // Background box — grows to fit text
        g.fill(x, y, x + boxW, y + boxH, BG);

        // Song name
        g.text(mc.font, nameStr,
            x + PADDING, y + PADDING, TEXT_WHITE, false);

        // Author + paused indicator
        g.text(mc.font, authStr + pauseStr,
            x + PADDING, y + PADDING + fh + 2, TEXT_GRAY, false);

        // Progress bar (fixed to barW, not shrinking)
        int barY = y + PADDING + fh + 2 + fh + 2;
        g.fill(x + PADDING, barY, x + PADDING + barW, barY + BAR_H, BAR_BG);
        if (duration > 0) {
            int filled = (int)(barW * Math.min(1.0, (double) elapsed / duration));
            int barColor = paused ? BAR_PAUSED : BAR_FG;
            g.fill(x + PADDING, barY, x + PADDING + filled, barY + BAR_H, barColor);
        }

        // Time
        g.text(mc.font, timeStr,
            x + PADDING, barY + BAR_H + 2, TEXT_GRAY, false);
    }

    private static String fmt(long ms) {
        long s = ms / 1000;
        return s / 60 + ":" + String.format("%02d", s % 60);
    }
}
