# Changelog

## 1.1.0
**Needs the MidiCraft plugin 1.1.x on the server.** On an older or newer plugin, the mod says so in chat and turns its features off.

- Builds for Minecraft 26.2 and 26.3 (one jar per version, e.g. `midicraft-client-1.1.0+mc26.3.jar`).
- Removed the piano-roll composer and its key.
- Admin panel: new Settings tab (sustained notes, broadcast radius) and an Edit button per song (name and credited author).
- Menus fit smaller windows and large GUI scales: lists, columns and button rows shrink instead of running off-screen.
- Fixed scrolling in the admin panel's Soundfonts tab.
- Drums play the right sound for each hit (kick, snare, hi-hat...) at their natural pitch, instead of every hit as one instrument pitched by its key number. Also for songs imported before 1.1.0.
- Song browser: every song shows its length straight away; the playing highlight, Pause/Resume label and play counts stay up to date.
- Notes struck again before they're released are no longer dropped, and instrument changes are read in time order.
- Playback starts from the right place even if your PC clock differs from the server's.
- Instruments play at the right octave: bass and didgeridoo were two octaves too low and bells, chimes and xylophone two octaves too high.
- Notes play exactly on time, instead of waiting for the next frame; a stutter in the game no longer drops notes or makes the song jump ahead.
- Track editor: octave ▼/▲ buttons on each track beside the semitone −/+, up to 3 octaves either way. Longer track names are shown.
- Fixed clicks and keys on 26.3: Minecraft 26.3 renumbered mouse buttons and keys (it moved from GLFW to SDL), so left-click liked a song instead of playing it and Enter didn't confirm dialogs. The mod now uses the game's own button and key names.
- License changed to MIT.

## 1.0.0
- First release (Minecraft 26.2).
