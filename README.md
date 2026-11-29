# Custom Tunes

Custom Tunes is a client-side Fabric mod for Minecraft 26.3 that provides a folder-based, multi-format music player.

## Requirements

- Minecraft 26.3
- Fabric Loader 0.20.1 or newer
- Fabric API
- Java 25
- Client-side only

## Supported Formats

- `.ogg`
- `.mp3`
- `.wav`
- `.flac`

## Usage

Place audio files in `.minecraft/music/`. Subfolders are available as playlists, and all supported files can be selected through the All Tracks view.

Open the player with `/music` or the default `M` key.

**Commands**

- `/music` — Open the music player
- `/music play` — Start playback
- `/music pause` — Pause playback
- `/music toggle` — Toggle playback
- `/music next` — Skip to the next track
- `/music prev` — Return to the previous track
- `/music rescan` — Rescan the music library

**Default keybinds**

- `M` — Open Music Player
- Play/Pause — Unbound
- Next Track — Unbound
- Previous Track — Unbound

## Features

- Timeline seeking
- Shuffle playback with shuffle history
- Repeat modes: `NONE`, `ALL`, and `ONE`
- Optional vanilla music suppression
- Independent mod volume or Minecraft game-volume scaling
- Top-right HUD now-playing toast
- Playback state recovery after `F3+T` sound-engine reloads
- Localizations: English, Ukrainian, Russian, and Polish

## Building from Source

Use JDK 25:

```shell
./gradlew build
```

## License

MIT.
