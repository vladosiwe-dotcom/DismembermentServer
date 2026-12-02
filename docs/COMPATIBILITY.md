# Compatibility: model and texture mods

Tested versions (Minecraft 1.21.1, NeoForge 21.1.219):

| Mod / pack | Version | Source |
|---|---|---|
| Entity Model Features (EMF) | 3.3.12-neoforge-1.21 | Modrinth `entity-model-features` |
| Entity Texture Features (ETF) | 7.2.7-neoforge-1.21 | Modrinth `entitytexturefeatures` |
| Fresh Animations (resource pack) | 1.11.2 (file `FreshAnimations_v1.11.2_1.20+.zip`, sha1 `c0f564f3b9c12762923015eefad53edbdbbd3d96`) | Modrinth `fresh-animations` |

None of them is a dependency. EMF/ETF are compile-only (only `EMFAnimationApi` is called, and only when EMF is
loaded); dev runs can add them with `-PwithEmf=true` / `-PwithEtf=true`.

## How it works with Entity Model Features / Fresh Animations

EMF replaces the vanilla model parts with its own and animates them **while the model is rendered**, after vanilla
`setupAnim`. Two things had to be handled:

1. **Timing.** Hiding severed parts and the injury poses (head tilt while separating, crawling, death convulsions)
   are applied from EMF's animation-end hook (`EMFAnimationApi.registerAnimationHook`) for models EMF animates
   (`isModelAnimatedByEMF`), and re-applied after every animation pass of that creature's render.
2. **Geometry.** A model pack can leave the vanilla part (`head`, `left_arm`, `arms`, ...) empty and put its boxes into
   custom child parts, possibly nested (`headwear → head2`, `arms → arms_rotation → arms_flipped`). Those custom
   children (`isModelPartCustomToEMF`) are treated as the part's own geometry: sliced at cuts, hidden with the part,
   carried by detached pieces and used for stuck arrows. Where the mapping refers to individual cubes (crossed
   villager/illager arms), the custom cubes are matched to the vanilla cube layout (baked from the game's own layer
   definitions) by size and side, so "right arm / left arm / crossed forearms" keep their meaning.

3. **Combat poses (0.8.0).** Swings, guards, block/parry reactions and stances of models EMF animates are applied from
   the same animation-end hook, on top of the pack's animation (before that, Fresh Animations hid a zombie's guard and
   blows). Checked with the `anim` visual check under Fresh Animations: the zombie's guard, block, parry and wind-up
   are drawn; the player (not changed by the pack) animates as without it.

The fight itself never depends on the looks: blows, blocks and parries are decided on the server, so any animation mod
or resource pack can change how creatures look without breaking combat. The client option `animationMode` sets how
much of the body the combat animations move: `FULL`, `ARMS_ONLY` (torso and legs left to another animation mod or
pack) or `OFF` (no combat poses at all). Weapons from resource packs or other mods are held by their own model's
in-hand transform (the blade direction is computed from it), so a re-modelled sword or axe is animated correctly.

Epic Fight support was removed in 0.8.0 (the mod has its own combat system).

## Test matrix

Each row is a real client run under Xvfb (software OpenGL) of the visual check `gallery` mode: 8 creature types,
each shown 10 times with a different part cut off, from both sides, plus the mapping audit (every mapped part and
cube exists in the live model). Screenshots were inspected by eye. "Static" means build + GameTests only.

| Configuration | Mapping audit | Severed parts hidden / dropped | Errors |
|---|---|---|---|
| vanilla models | OK, all 8 creatures | yes, all 8 | none |
| ETF only | OK | yes | none |
| EMF + ETF, no model pack | OK | yes | none |
| Fresh Animations + EMF + ETF | OK except vindicator (see limitations) | yes, all 8; vindicator's crossed arms stay | none |

Before the EMF integration, Fresh Animations broke hiding completely: severed heads and limbs stayed drawn (the
vanilla parts were emptied and their custom children were redrawn as attachments).

Decapitation (head tilting off the neck, then separating) and stuck arrows were checked in `core` mode with vanilla
models.

## Known limitations

- **Vindicator under Fresh Animations**: the pack moves the vindicator's crossed arms into `body`
  (`body → arms_rotation`), leaving `arms` empty. The crossed arms are therefore not hidden when an arm is cut while
  the arms are crossed (the attack arms `right_arm`/`left_arm`, which the pack keeps, work). The mapping audit
  reports it.
- Matching custom cubes to vanilla cubes ignores rotations of the custom parts; packs that rotate whole limbs into
  very different rest poses may cut at a slightly different height.
- Other model packs than Fresh Animations were not tested.
