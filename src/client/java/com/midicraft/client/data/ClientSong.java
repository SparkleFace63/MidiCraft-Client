package com.midicraft.client.data;
import java.util.UUID;

public class ClientSong {
    private final UUID   id;
    private final String name;
    private final String author;
    private final long   durationMs;
    private final int    likes;
    private volatile int playCount;
    private final String block;

    public ClientSong(UUID id, String name, String author,
                      long durationMs, int likes, int playCount, String block) {
        this.id = id; this.name = name; this.author = author;
        this.durationMs = durationMs; this.likes = likes;
        this.playCount = playCount; this.block = block;
    }

    public UUID   getId()         { return id; }
    public String getName()       { return name; }
    public String getAuthor()     { return author; }
    public long   getDurationMs() { return durationMs; }
    public int    getLikes()      { return likes; }
    public int    getPlayCount()  { return playCount; }
    /** The server counts a play when we start a song; mirror it so the list updates at once. */
    public void   countPlay()     { playCount++; }
    public String getBlock()      { return block; }

}
