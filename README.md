# VoxyMap Addon for Bobby

World map from the Bobby chunk cache: a 2D map and a 3D view rendered by Voxy.

[CurseForge](https://www.curseforge.com/minecraft/mc-mods/voxymap-addon-for-bobby) · [Discord](https://discord.gg/jTU2yawThv)

This branch (`main`) is the source of **1.0.2** for **Minecraft 26.3** (Fabric).
Branches: `main` (26.3). Release notes: [CHANGELOG.md](CHANGELOG.md).

## Building

You need JDK 25+ (Gradle comes with the wrapper).

```sh
./libs/fetch-libs.sh   # voxy, sodium, iris from Modrinth, SHA-1 checked
./gradlew build        # the jar lands in build/libs/
```

The jars in `libs/` are compile-only: the mod talks to them at runtime, none of their code is bundled.


## License

MIT — see [LICENSE](LICENSE). Third-party credits and the disclaimer are in [NOTICE.md](NOTICE.md).

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.

