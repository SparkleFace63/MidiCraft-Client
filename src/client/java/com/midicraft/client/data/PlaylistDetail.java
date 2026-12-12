package com.midicraft.client.data;

import java.util.List;
import java.util.UUID;

/** Detailed playlist data including full song info — received on demand. */
public class PlaylistDetail {
    public final UUID   playlistId;
    public final String name;
    public final UUID   authorUuid;
    public final boolean isSystem;   // true for Liked Songs etc.
    public final List<SongEntry> songs;

    public PlaylistDetail(UUID playlistId, String name, UUID authorUuid,
                          boolean isSystem, List<SongEntry> songs) {
        this.playlistId = playlistId;
        this.name       = name;
        this.authorUuid = authorUuid;
        this.isSystem   = isSystem;
        this.songs      = songs;
    }

    public record SongEntry(UUID id, String name, String author,
                            String block, int playCount, int likes) {}
}
