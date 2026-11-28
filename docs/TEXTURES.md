# Textures: status and spec for an artist

**Status: every texture of this mod is a programmatic placeholder.** They are drawn by Python scripts in `tools/`
(`gen_textures.py`, `gen_tissue_textures.py`) with simple noise and shapes. They are readable in game but they are not
hand-made pixel art. Each file can be replaced by a resource pack at the same path (no code change needed); a missing
tissue file falls back to the generic one.

## Tissue types

A creature's tissue type is its blood type (`adapter/BloodType.java`):

| Type | Used by | Cut cap idea | Wound idea |
|---|---|---|---|
| `red` | villagers, illagers, witches, players (if enabled), unknown creatures | pink-red muscle, thin yellowish fat ring under the skin edge, white bone with red marrow in the middle | fresh red blood splashes and drips |
| `rotten` | zombies, husks, zombie villagers | grey-green/purple-brown rotting muscle, yellowed bone, dark marrow | dark brown-green ooze, few drips |
| `murky` | drowned | pale, waterlogged blue-grey flesh, greyish bone | murky green-grey stains |
| `bone` | skeletons, strays | the whole section is bone: dense cortex ring, porous spongy inside, dark marrow canal | hairline cracks and chips, no blood |
| `ash` | wither skeletons | charred bone, nearly black | soot cracks |
| `metal` | iron golems (planned) | solid iron, bright cut edge, darker core | dents and scratches |
| `snow` | snow golems (planned) | packed snow | small clumps |

## Files

`assets/realisticdismemberment/textures/entity/tissue/`

| File | Size | Mapping |
|---|---|---|
| `cap_<type>.png` | 16 × 16 | Drawn on every cut face, stretched to the limb's cross-section (a 4×4 px arm, an 8×8 px head/neck). Keep the important detail (bone) in the middle 8×8 and make it read at 4×4. Opaque. |
| `wounds_<type>.png` | 64 × 64 | Overlaid (translucent) on damaged parts using the creature's own UVs, so marks land on random spots of the 64×64 skin layout. Alpha = coverage: keep most pixels transparent (about 15–25 % covered), alpha 90–255 on marks. No face-aligned shapes. |

Generic fallbacks (also placeholders): `textures/entity/flesh.png` (16 × 16 cap), `textures/entity/wounds.png` (64 × 64).

Particles (`textures/particle/`): `blood_drop_0..2` (8 × 8), `blood_mist_0..3`, `blood_stain_0..3`, `bone_chip_0..2`;
tinted per blood type in code, so draw them in light greys.

## Style

- Vanilla-like: 16 px per block, no anti-aliasing, limited palette (6–10 colours per file), light from the top-left.
- Caps are seen at a distance, often at a 4×4 px scale: strong contrast between outer layer, body and bone.
- Keep the tone consistent with the vanilla mob textures of that type (zombie greens, skeleton off-white).
