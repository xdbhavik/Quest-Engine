# Asset list: islands and trees

The models to make for package 4.12. Formats, sizes and origins are **suggestions**; change them here before modelling,
since the server only uses the keys.

## Defaults for models

- glTF binary (`.glb`).
- 1 unit = 1 m, Y up, transforms applied in Blender.
- Origin at the centre of the base, on the ground.
- File name is the key with hyphens, such as `tree-sakura-sapling.glb`.
- One island land cell is 1 m × 1 m.

## Trees

| Key | Purpose | Suggested size |
| --- | --- | --- |
| `tree.sakura.sapling` | Stage 1 (0 to 24%), also shown before planting | 0.6 m high |
| `tree.sakura.young` | Stage 2 (25 to 49%) | 1.5 m high |
| `tree.sakura.growing` | Stage 3 (50 to 74%) | 2.5 m high |
| `tree.sakura.budding` | Stage 4 (75 to 99%), buds and no flowers | 3.5 m high |
| `tree.sakura.bloomed` | Full sakura: the roadmap is complete | 4.5 m high; crown at most 4 m wide |
| `tree.sakura.dead` | Dead tree. The server scales it to the stage it had reached (20, 45, 70 or 100%) | 3.5 m high |

Keep every crown within 4 m, the closest two trees can stand.

## Ground cover

| Key | Purpose | Suggested size |
| --- | --- | --- |
| `grass.tuft.a`, `.b`, `.c` | Grass | 0.3 m high; within 1 m² |
| `bush.a`, `.b`, `.c` | Bushes | 0.7 m high; within 1 m² |
| `stone.a`, `.b`, `.c` | Stones | 0.2 to 0.6 m; within 1 m² |
| `trail.piece.a`, `.b` | One trail piece per cell; edges need not join | 0.9 m wide, 5 cm high; path runs along Z |

The server scales grass, bushes and stones from 80 to 120%.

## Ocean and ground

| Key | Purpose | Format and size | Origin |
| --- | --- | --- | --- |
| `ocean.surface` | Repeating sea tile | `.glb`, 100 m × 100 m, edges must tile | Centre, at water level |
| `ground.grass` | Top of the land | Tiling PNG, 1024 px for 4 m × 4 m | None |
| `ground.sand` | Shore and island sides | Tiling PNG, 1024 px for 4 m × 4 m | None |

No island model is needed: the land shape comes from the server as cells. The API returns the tree, grass, bush, stone
and trail keys; the client uses the `ocean` and `ground` keys itself.

## Still to come from you

The look of the sky, water and light, colours, the camera, and the skill tree and screen designs for package 4.12.
