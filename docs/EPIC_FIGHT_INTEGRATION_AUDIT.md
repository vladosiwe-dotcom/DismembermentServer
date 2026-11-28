# Epic Fight integration audit (0.5.1)

Epic Fight 21.17.3.1 (`maven.modrinth:epic-fight:21.17.3.1-mc1.21.1-neoforge`), read with `javap` (signatures and
bytecode call sites) from the jar in the Gradle cache. No sources jar is published for this version; everything below
is confirmed from the compiled classes, nothing is assumed.

## 1. Path of an Epic Fight melee attack (confirmed)

```
input (Epic Fight's attack key handling, battle mode)            client
  → attack animation played on the patch (ServerPlayerPatch / MobPatch)
AttackAnimation.tick(LivingEntityPatch)                             server, every tick of the animation
  → AttackAnimation.attackTick(LivingEntityPatch, AssetAccessor)     protected
  → AttackAnimation.hurtCollidingEntities(LivingEntityPatch, float prevElapsed, float elapsed,
                                          EntityState prevState, EntityState state, AttackAnimation.Phase)
      → AttackAnimation.Phase.getCollidingEntities(LivingEntityPatch, AttackAnimation, float, float, float)
          (Collider.updateAndSelectCollideEntity(...) → Collider.isCollide(Entity): OBB vs entity bounding box)
      → HitEntityList ordering, max strikes (AttackAnimation.getMaxStrikes), already-tried list
        (LivingEntityPatch.getCurrentlyAttackTriedEntities), LivingEntityPatch.isTargetInvulnerable,
        MathUtils.canBeSeen
      → AttackAnimation.getEpicFightDamageSource(LivingEntityPatch, Entity, Phase) : EpicFightDamageSource
      → LivingEntityPatch.attack(EpicFightDamageSource, Entity, InteractionHand) : AttackResult
           players: PlayerPatch.attack → net.minecraft.world.entity.player.Player.attack(Entity)
           mobs:    MobPatch.attack    → net.minecraft.world.entity.Mob.doHurtTarget(Entity)
        → target.hurt(...) with the EpicFightDamageSource
      → LivingEntityPatch.getCurrentlyActuallyHitEntities().add(target) when AttackResult counts
```

So the **fact of the hit** is decided by Epic Fight's collider test inside `hurtCollidingEntities`, and the damage is
applied by Epic Fight (it calls `Player#attack` / `Mob#doHurtTarget` itself). An `EpicFightDamageSource` reaching
`LivingIncomingDamageEvent` / `LivingDamageEvent.Post` is therefore a hit Epic Fight already confirmed.

## 2. Data available about the hit

| Data | API | Notes |
|---|---|---|
| attacker, direct entity | `DamageSource#getEntity`, `#getDirectEntity` | |
| animation | `EpicFightDamageSource#getAnimation()` (`AnimationAccessor<? extends StaticAnimation>`) | the attack animation that produced the hit |
| used item | `EpicFightDamageSource#getUsedItem()` | empty for some mobs → the item in the phase's hand |
| impact, stun | `#calculateImpact()`, `#getStunType()` | used as blow force |
| animation time | `LivingEntityPatch#getAnimator().getPlayerFor(accessor)` → `AnimationPlayer#getElapsedTime()`, `#getPrevElapsedTime()` | the tick interval in which the hit was registered |
| phase | `AttackAnimation#getPhaseByTime(float)`, `#getPhaseOrderByTime(float)` | `Phase.start/antic/preDelay/contact/recovery/end`, `Phase.hand` |
| colliders | `Phase#getColliders()` → `JointColliderPair[]` (`getFirst()` joint, `getSecond()` collider), `LivingEntityPatch#getColliderMatching(hand)` for the weapon's own collider | one or several joint/collider pairs |
| collider shape | `Collider.modelCenter` (protected), `OBBCollider.modelVertices` (protected), `MultiCollider.colliders` | read by reflection; fields confirmed |
| pose | `AttackAnimation#getPoseByTime(patch, time, partial)`, `Armature#getBoundTransformFor(Pose, Joint)`, `LivingEntityPatch#getModelMatrix(float)` | same transforms Epic Fight uses for its colliders |
| battle mode | `PlayerPatch#isEpicFightMode()`, `#isVanillaMode()`, `ServerPlayerPatch#toEpicFightMode(boolean)` / `#toVanillaMode(boolean)` | |
| hooks | `EpicFightEventHooks.Entity.DELIVER_DAMAGE_PRE/POST` (`DealDamageEvent`), `TAKE_DAMAGE_INCOME/PRE/POST`, `APPLY_STUN` | the mod uses `APPLY_STUN`; damage is observed through NeoForge's damage events with the Epic Fight source |

## 3. What cannot be obtained directly

- **Contact point and body part.** Epic Fight tests its oriented box against the target's *bounding box*
  (`OBBCollider#isCollide(Entity)`); it has no notion of limbs and reports no contact point. The body part is therefore
  determined by the mod: the real collider of the phase is posed with Epic Fight's own animation pose at several moments
  of the tick interval in which Epic Fight registered the hit, and swept against the target's anatomical zones. This is
  an **adapter to Epic Fight's real data**, not Epic Fight's own hit detection, and the report says so.
- **A per-swing unique id.** None is exposed. De-duplication uses attacker, target, animation, phase index and game
  tick; Epic Fight itself already lets a phase hit an entity once (`getCurrentlyAttackTriedEntities`).
- **Blade speed.** Derived from the posed collider positions between two animation times (no API value).

## 4. Problems found in 0.5.0 (code, not the report)

1. **Two melee systems with Epic Fight installed.** In Epic Fight's vanilla mode the mod's own directional combat
   (phase machine, `SwingTrajectory`, sub-stepped blade collision, `Player#attack` called by the mod) took over.
2. **Silent fallback to the crosshair.** If the Epic Fight provider could not locate a hit (no attack animation, no
   collider), `HitResolver` went on to the vanilla provider, which places the hit where the attacker's eye ray points —
   an Epic Fight hit then dismembered by the crosshair.
3. **Only the first collider pair** of a phase was swept.
4. **Repeated "severing" of the same limb.** Cutting the forearm leaves the upper arm (a stump). On Epic Fight's mesh the
   whole arm is one mesh part, hidden once the forearm is gone, so the stump was invisible — but its zone was still a
   normal, severable part: the next blow could "cut the arm off" again and throw a second arm piece.
5. The crosshair had no influence on Epic Fight hits.

## 5. Chosen integration

- Epic Fight owns attacks whenever it is installed: `EpicFightCombatAdapter` owns every player (battle **and** vanilla
  mode), so the mod's directional combat never starts and the server refuses its packets. The directional system stays
  as the separate path used only when Epic Fight is absent.
- `EpicFightHitProvider` claims every melee `EpicFightDamageSource`: it locates the part from Epic Fight's real phase
  collider(s) and pose, or, when Epic Fight provides no collider data for the hit, reports it unlocated — the hit then
  causes no dismemberment (never a crosshair guess).
- Aim: the client sends the creature and part under its crosshair (`AimPayload`, rate limited). The server checks it
  against its own view ray and the creature's current body state and keeps it for one second. When Epic Fight's swept
  collider crossed that part in the hit's interval, that part is used; otherwise the part actually crossed first.
- No re-severing: a limb with any segment severed is a stump; its remaining segment takes damage but cannot be severed.
