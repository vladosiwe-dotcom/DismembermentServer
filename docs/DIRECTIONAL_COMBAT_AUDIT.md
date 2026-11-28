# Directional combat (0.5.0): audit of 0.4.0 and integration plan

## 1. How hits are registered today

Every hit goes through **one** pipeline (`core/DismembermentCore`):

1. `LivingIncomingDamageEvent` (priority LOW): attacker's own injuries scale the damage
   (`BehaviorController.attackDamageFactor`), then `HitResolver.resolve(...)` asks the registered
   `HitContextProvider`s, highest priority first, where the target was struck. The first non-null `HitInfo` wins. The
   zone damage multiplier is applied to the event amount and a `PendingHit` (bound to that exact `DamageSource`) is
   stored.
2. `LivingDamageEvent.Post`: if the pending hit belongs to this damage source and tick, `DamageProcessor.apply(...)`
   turns the damage actually taken into part damage, accumulation, critical injury, severing (`SeverFormula`),
   effects (`EffectDispatcher` → `HitEffectPayload`), reactions (`HitReactions`) and fatal injuries.

`ParticipationPolicy` excludes players (and anything else not participating) inside `AdapterRegistry.find`,
`BodyStates.get` and `DamageProcessor`.

## 2. How the body part is determined

- `hit/BodyFrame`: the creature's layout (`BodyLayout`, zones as boxes in model pixels) placed at the entity, rotated
  by the body yaw, limbs swung like the vanilla walk animation, prone layout for crawlers, missing parts excluded.
  Queries: `raycast`, `segment(from, to)` (first zone a bounded segment enters, with neck priority), `nearest`.
- `hit/VanillaHitProvider` (priority 0): vanilla melee uses the attacker's **eye ray** (players) or arm height (mobs);
  projectiles their flight line; explosions, falls, falling blocks their own geometry.
- `integration/epicfight` provider (higher priority): Epic Fight attacks are located from the weapon collider in the
  attack animation's phases (swept blade, 6 time samples × 5 blade points) against the same `BodyFrame` zones.

So in vanilla play the part is decided by where the crosshair points; nothing models the weapon's movement.

## 3. Vanilla damage handling

`Player.attack(target)` computes damage (attribute, enchantments, crit, attack strength), knockback, sweep
(swords), durability, then `target.hurt(...)`. The mod changes nothing there; it only reads the result.

## 4. Epic Fight

Epic Fight drives its own attack animations; damage arrives as `EpicFightDamageSource` and the Epic Fight provider
reads the animation, its phase and its collider (`AttackAnimation.Phase`, collider model points, armature joint
transforms). Players have two modes: `PlayerPatch.isEpicFightMode()` (battle mode, Epic Fight attacks) and
vanilla mode (vanilla attacks).

## 5. State sync

`BodyState` (attachment with codec, optional fields for later additions) → `BodyStateSyncPayload` (3 bytes per part)
to tracking players; `CombatStatePayload` for stagger/knock-down/crawling; `HitEffectPayload` for blood, sounds and
the decapitation sequence. **All payloads are server → client**; the client cannot send anything today.

## 6. Animations

Procedural only: `LivingBodyRenderer` (after `setupAnim`: crawl, convulsions, head tilt; after `setupRotations`:
prone, limp, stagger flinch), Epic Fight posture/head tilt through `PREPARE_MODEL_TO_RENDER`, EMF re-applied from
the EMF animation hook. There is no player weapon animation of the mod's own.

## 7. Where the new system plugs in

| Need | Integration point | Why there |
|---|---|---|
| Know the real contact part | a new `HitContextProvider` ("directional", highest priority) that returns the contact the server's blade sweep found for this attacker/target in this tick | keeps `DismembermentCore` / `DamageProcessor` / `SeverFormula` the only damage and sever path |
| Deal the damage | the server calls vanilla `Player.attack(target)` once per entity per swing, after registering the contact | vanilla damage, enchantments, crit, knockback and durability stay exactly vanilla; no second damage system |
| Charge (held wind-up) | multiply the event amount for a directional contact in `LivingIncomingDamageEvent` | same event the mod already uses |
| Several parts in one swing | first contact = the vanilla hit; further parts crossed by the same blade = `DamageProcessor.apply` with a share of the dealt damage, no extra entity damage | no double damage, still the one processor |
| Sweep attacks | cancel `SweepAttackEvent` during a directional attack | otherwise a sweep would damage mobs the blade never touched (and the same mob twice) |
| Mouse gesture | `CalculatePlayerTurnEvent` (client): read the raw mouse counts (`MouseHandler.accumulatedDX/DY`) and lower the camera sensitivity during the wind-up | the camera keeps working; gestures are independent of the game's sensitivity setting |
| Start an attack instead of the vanilla click | `InputEvent.InteractionKeyMappingTriggered` (attack key) | cancel only when a weapon is held and no block is being mined |
| First-person animation | `RenderHandEvent` | re-render the main hand with the swing transform |
| Third-person animation | the existing `LivingEntityRenderer` mixin after `setupAnim` | sets the arm pose of players mid-swing |
| Epic Fight | `CombatAdapter`: players in Epic Fight mode are handled by Epic Fight (client does not start directional attacks, server rejects them) | one system per attack, no double processing |
| Network | new client → server payloads (start, release) and server → client (swing broadcast, result) | the first client→server traffic of the mod: validated on the server |

## 8. Required changes

New: input (gesture tracker, classifier), attack controller with phases, weapon combat profiles, swing trajectory
shared by animation and collision, server swing simulation with swept blade collision, directional hit provider,
payloads with validation, first/third person swing rendering, directional wound marks, reactions by part.
Changed: `DismembermentCore` (charge multiplier), `HitReactions` (part-specific reactions), `BodyState` (wound mark
per part, optional field), `ModNetwork` (client→server payloads, protocol version), configs.

## 9. Risks

- **Double damage**: vanilla attack packets keep working (for clients without the mod or in CLASSIC mode); the
  directional path must never add a second `hurt` for the same swing and entity. Covered by one contact per entity
  per attack ID and invulnerability frames; tested.
- **Trust**: clients only send *intent* (direction, aimed target, wind-up); the server simulates the blade itself.
- **Camera**: lowering sensitivity during a wind-up changes the feel; configurable, restored on release.
- **Pose accuracy**: zones follow walking and crawling; jump, fall and knock-back move the whole entity (handled), but
  crouching and death animations are not modelled per limb; Fresh Animations' different poses are not read on the
  server (the server has no model) — the logical anatomy is the vanilla pose.
- **Epic Fight mode switch mid-attack**: the attack is cancelled.
- **Latency**: the server times the swing from the release packet; the client animates immediately (prediction).
