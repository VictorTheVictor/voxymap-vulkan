# NOTICE — VoxyMap Addon

VoxyMap Addon is an addon map for **Voxy** and **Bobby**. It is an independent project and is not affiliated with,
endorsed by or supported by the authors of Voxy (Cortex), Bobby (Johni0702) or Xaero's Minimap / World Map (xaero96).
All names below are used only to say what this addon works with.

## Based on VoxyMap LTS

Parts of this mod come from VoxyMap LTS 1.0.4 by LTS_Server / raben12paste
(https://github.com/raben12paste/3D-maps-Voxy-Addon), licensed under the MIT License. Its licence text is shipped as
`LICENSE_VoxyMap`. Changes and new code are © 2026 Aell_ and are also released under the MIT License (`LICENSE`).

## Not included

- **Voxy** is a separate mod (All Rights Reserved) and is not bundled. If it is installed, the 3D view of the map uses
  it at runtime: it calls into its classes, patches them with mixins and inserts its own lines into Voxy's shaders when
  they load (the insertion points are found by short snippets of the shader text). No Voxy code files, shaders or assets
  are included.
- **Bobby** is a separate mod (LGPL-3.0) and is not bundled. The map reads Bobby's cache files (`.bobby/…/r.X.Z.mca`,
  the standard Anvil region format) directly. No Bobby code is included.
- **Xaero's Minimap / World Map** are not included and not required. Waypoints can be imported from Xaero's waypoint
  files and from Xaero's chat waypoint format (interoperability). The map colours are this mod's own implementation.
- **Xaero's World Map**: if it is installed, the map can open its screen and adds a return button to it (a mixin).
- **Litematica Plus**, **Spatial GUI**: optional integrations through their public classes when installed.
- **JourneyMap**: waypoints can be imported from its waypoint files.
- **Sodium** and **Iris** are patched at runtime only when they are installed.
- None of the code or assets of these mods is included.

## How the mods work together

| Installed | World is drawn by | Map |
|---|---|---|
| Bobby + Voxy | Bobby (Voxy only renders the 3D map view) | 2D and 3D |
| Voxy only | Voxy | 2D and 3D |
| Bobby only | Bobby | 2D; the 3D view asks to install Voxy |

---

# NOTICE (по-русски)

VoxyMap Addon — карта-дополнение к **Voxy** и **Bobby**. Это отдельный проект, не связанный с авторами Voxy (Cortex),
Bobby (Johni0702) и Xaero's Minimap / World Map (xaero96) и не одобренный ими.

Часть кода взята из VoxyMap LTS 1.0.4 (LTS_Server / raben12paste, лицензия MIT, текст — `LICENSE_VoxyMap`). Изменения и
новый код — © 2026 Aell_, тоже по MIT (`LICENSE`).

Не входят в мод: Voxy (отдельный мод, все права защищены; карта пользуется им, только если он установлен: вызывает его
классы, вставляет свои строки в его шейдеры при загрузке), Bobby (отдельный мод, LGPL-3.0; карта читает файлы его кэша),
Xaero's Minimap / World Map (импорт меток из их файлов и формата чата, переход в Xaero World Map, если он стоит),
Litematica Plus, Spatial GUI, JourneyMap (необязательные связки и импорт меток), Sodium, Iris. Ни кода, ни ресурсов этих
модов в карте нет. Цвета карты считает собственный код мода.
