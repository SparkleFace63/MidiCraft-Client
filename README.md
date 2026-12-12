# MidiCraft Client

An optional Fabric client mod for the **MidiCraft** server plugin (Paper). It adds:

- **Soundfont playback:** real instrument sounds instead of note-block sounds. You can load your own soundfonts and share them (admins approve shared ones).
- **Submit songs:** pick a `.mid` file from your computer and send it to the server for admin review.
- **Track editor:** change each track's instrument, volume, mute and transpose (your own songs; admins: any song).
- **Live play:** play notes live, including from a MIDI keyboard.
- **Menus:** song browser, playlists, now-playing HUD, and an admin panel (review submissions and soundfonts, rename/credit/re-icon/delete songs, sustained notes, broadcast radius).

You don't need this mod to hear music on a MidiCraft server. It just makes it sound and look better.

<!-- TODO: screenshot of the song browser -->

## Compatibility
| Mod version | Minecraft | Needs |
|---|---|---|
| 1.1.x | 26.2 | Fabric Loader 0.19.3+, Fabric API, Java 25 |
| 1.1.x | 26.3 | Fabric Loader 0.20.1+, Fabric API, Java 25 |

A Fabric mod only loads on the Minecraft version it was built for. Each release has one jar per game version (`midicraft-client-1.1.0+mc26.3.jar` and so on): use the one for your game.

The mod and the server plugin must speak the **same protocol version**: MidiCraft Client 1.1.x needs the MidiCraft plugin 1.1.x. If they don't match, the mod tells you in chat and turns its features off. Music still plays as note blocks.

## Install (players)
1. Install [Fabric Loader](https://fabricmc.net/use/) for your Minecraft version.
2. Download [Fabric API](https://modrinth.com/mod/fabric-api) and the matching `midicraft-client-x.y.z.jar` from [Releases](../../releases).
3. Put both jars in your `.minecraft/mods` folder and launch with the Fabric profile.

## Keys
Rebind them under Options → Controls → MidiCraft. No keys are bound by default. The actions are: open the song browser, like the current song, pause/resume, stop, skip and open live play.

## Building from source
Needs **JDK 25**. Gradle finds an installed JDK 25 by itself.
```
gradlew build
```
That builds for Minecraft 26.2 (set in `gradle.properties`). For another version, pass its versions on the command line (26.3 shown):
```
gradlew build -Pminecraft_version=26.3 -Pminecraft_dep=~26.3 -Ploader_version=0.20.1 -Pfabric_api_version=0.169.0+26.3 -Ptinyfd_version=3.4.3
```
`tinyfd_version` bundles the file-picker library, which Minecraft stopped shipping in 26.3. Jars end up in `build/libs/`. The first build for each version downloads Minecraft and takes a few minutes.

## License
[MIT](LICENSE) © SparkleFace63

## Credits
Built by SparkleFace63 with help from Claude (Anthropic's AI).
