package com.midicraft.client.data;

import java.util.UUID;

public class ClientPlaylist {
    private final UUID   id;
    private final String name;
    private final String creator;
    private final UUID   authorUuid;   // so client knows if it owns this playlist
    private final int    songCount;
    private final int    likes;
    private final String block;        // Material name for the playlist's icon

    public ClientPlaylist(UUID id, String name, String creator,
                          UUID authorUuid, int songCount, int likes, String block) {
        this.id = id; this.name = name; this.creator = creator;
        this.authorUuid = authorUuid; this.songCount = songCount; this.likes = likes;
        this.block = (block == null || block.isEmpty()) ? "JUKEBOX" : block;
    }

    public UUID   getId()         { return id; }
    public String getName()       { return name; }
    public String getCreator()    { return creator; }
    public UUID   getAuthorUuid() { return authorUuid; }
    public int    getSongCount()  { return songCount; }
    public int    getLikes()      { return likes; }
    public String getBlock()      { return block; }
}
