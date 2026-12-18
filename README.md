# VoxyMap Addon for Bobby

World map from the Bobby chunk cache: a 2D map and a 3D view rendered by Voxy.

[CurseForge](https://www.curseforge.com/minecraft/mc-mods/voxymap-addon-for-bobby) · [Discord](https://discord.gg/jTU2yawThv)

This branch (`claude/mc26.4-vulkan`) ports **1.0.2** to **Minecraft 26.4.1** (Fabric), for use with the
[voxy-vulkan](https://github.com/VictorTheVictor/voxy-vulkan) fork of Voxy (branch `claude/mc26.4-vulkan`).
Branches: `main` (26.3), `claude/mc26.4-vulkan` (26.4.1). Release notes: [CHANGELOG.md](CHANGELOG.md).

Everything works on both the OpenGL and the Vulkan backend. The ore mask, the Nether roof cut, the focus edge
and the 3D window map draw with raw GL; on Vulkan those calls run on the voxy-vulkan fork's GL emulation
(commit 05eb43e or newer). With another Voxy build they stay off on Vulkan.

## Building

You need JDK 25+ (Gradle comes with the wrapper).

```sh
./libs/fetch-libs.sh   # sodium, iris from Modrinth, SHA-1 checked
# Voxy for 26.4 is not on Modrinth: build the voxy-vulkan fork and copy its jar into libs/
./gradlew build        # the jar lands in build/libs/
```

The jars in `libs/` are compile-only: the mod talks to them at runtime, none of their code is bundled.


## License

MIT — see [LICENSE](LICENSE). Third-party credits and the disclaimer are in [NOTICE.md](NOTICE.md).

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.

