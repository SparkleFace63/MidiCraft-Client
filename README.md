# MidiCraft Client

An optional Fabric client mod for the **[MidiCraft](../MidiCraft)** server plugin. It adds:

- **Soundfont playback:** real instrument sounds instead of note-block sounds. You can load your own soundfonts and share them (admins approve shared ones).
- **Piano-roll composer:** write songs in-game and submit them to the server.
- **Live play:** play notes live, including from a MIDI keyboard.
- **Menus:** song browser, playlists, now-playing HUD, admin panel.

You don't need this mod to hear music on a MidiCraft server. It just makes it sound and look better.

<!-- TODO: screenshot of the piano roll -->

## Compatibility
| Mod version | Minecraft | Needs |
|---|---|---|
| 1.0.x | 26.2 | Fabric Loader 0.19.3+, Fabric API, Java 25 |

A Fabric mod only loads on the Minecraft version it was built for. Download the jar that matches your game version.

The mod and the server plugin must be on the **same MidiCraft version**.

## Install (players)
1. Install [Fabric Loader](https://fabricmc.net/use/) for your Minecraft version.
2. Download [Fabric API](https://modrinth.com/mod/fabric-api) and the matching `midicraft-client-x.y.z.jar` from [Releases](../../releases).
3. Put both jars in your `.minecraft/mods` folder and launch with the Fabric profile.

## Default keys
Rebind them under Options → Controls → MidiCraft. They cover: open the song browser, open the editor, like, pause/resume, stop, skip and live play.

## Building from source
Needs **JDK 25**. Gradle finds an installed JDK 25 by itself.
```
gradlew build
```
The jar ends up in `build/libs/`. The first build downloads Minecraft and takes a few minutes.

## License
[MIT](LICENSE) © SparkleFace63
