# Implementation

## Lifecycle

1. Forge constructs `CfxEpicFightMod`; on `Dist.CLIENT` it registers itself on `MinecraftForge.EVENT_BUS`.
2. ControlFlex starts, initializes its API, then discovers `IControlFlexPlugin` services (`CfxEpicFightPlugin`):
   - `onInstallCompatConfigs` runs first: reads bundled `/assets/cfx_compat_epicfight/compat/epicfight.json`, compares SHA-1 with `config/controlflex/compat/mods/epicfight.json`, calls `ICompatAssetInstaller.install(...)` only when different/missing, then deletes legacy `epicfight_keys.json` in that folder.
   - `cameraLookConsumer()` is registered by ControlFlex's `CameraLookConsumerRegistry` and consulted on every direct / smooth-direct camera frame.
   - `onControlFlexReady` checks `requireApiVersion("0.9.2.5")` and calls `stateBridge.initialize()`.
3. Every `ClientTickEvent.Phase.END`, `CfxEpicFightMod` forwards to `EpicFightStateBridge.tick()`.

## Compat JSON Details

`config/controlflex/compat/mods/epicfight.json` replaces ControlFlex's bundled `default/epicfight.json` wholesale (same `mod_id`, higher layer). It must therefore be self-contained:

```json
{
  "mod_id": "epicfight",
  "mod_name": "Epic Fight",
  "dependencies": [{ "mod_id": "cfx_compat_epicfight", "mod_name": "Control Flex x Epic Fight", "home_pages": ["..."] }],
  "config_version": "1.0.0",
  "mod_versions": [{
    "version": "",
    "cfxActions": ["cfx_compat_epicfight:guard"],
    "inGameKeys": {
      "channels": ["keyMapping", "eventBus"],
      "key.epicfight.switch_mode": {},
      "key.epicfight.attack": {},
      "key.epicfight.dodge": {},
      "key.epicfight.weapon_innate_skill": { "channels": ["keyMapping"] },
      "key.epicfight.mover_skill": {},
      "key.epicfight.lock_on": {},
      "key.epicfight.skill_gui": {}
    },
    "screenKeys": {
      "channels": ["keyMapping"],
      "key.epicfight.show_tooltip": {}
    },
    "ignoreKeys": ["key.epicfight.config"],
    "tips": [/* weapon_innate_skill, mover_skill */]
  }]
}
```

How each key reaches Epic Fight 19.5.26:

| Key | ControlFlex dispatch | Epic Fight handler |
|---|---|---|
| `attack` | `keyMapping` + `eventBus` (`MouseButton` because bound to MOUSE 0 by default) | `ControllEngine.attackKeyPressed` (via `keyHash.getAll(MOUSE 0)`) |
| `weapon_innate_skill` | `keyMapping` only (per-key override) | none via Forge events; driven by `EpicFightWeaponSkillBridge` on the press edge |
| `dodge`, `lock_on`, `switch_mode` | `keyMapping` + `eventBus` (`InputEvent.Key`) | `dodgeKeyPressed`, `lockonPressed`, `switchModeKeyPressed` |
| `mover_skill` | same (default `InputEvent.Key` SPACE) | `moverKeyPressed` → `moverPressToggle`, resolved in `inputTick` using vanilla `options.keyJump.isDown()` |
| `skill_gui` | `keyMapping` (`clickCount++`) | `EpicFightKeyMappings.SKILL_EDIT.consumeClick()` in `ControllEngine.tick()` |
| `show_tooltip` | `screenKeys` → `keyMapping` | `RenderEngine.itemTooltip` → `controllEngine.isKeyDown(WEAPON_INNATE_SKILL_TOOLTIP)` |
| `cfx_compat_epicfight:guard` | native ControlFlex action (not a `KeyMapping`; registered in `onRegisterActions`, attributed via `cfxActions`) | `EpicFightGuardBridge` holds vanilla `options.keyUse` → `GuardSkill` (`startUsingItem` / guard on `HURT_EVENT_PRE`) |

Notes:

- `eventBus` is required: EF 1.19.2 triggers actions from Forge input events, not `KeyMapping` polling.
- `mover_skill`: EF compares the pressed key with `options.keyJump`'s bound key; tapping jumps, holding past `longPressCount` executes the mobility skill. Binding it to the same gamepad button as ControlFlex's built-in Jump makes `keyJump.isDown()` true while held.
- `weapon_innate_skill` defaults to mouse button 0 (same key as `attack`). Keeping `eventBus` checked for it broadcasts a left-mouse Forge event that also invokes Epic Fight's shared-key `attackKeyPressed` and other left-mouse listeners (TACZ, JEI, …); the per-key channel override removes that broadcast and the bridge drives the skill directly (next section).
- Survival requires Epic Fight's Weapon Innate Energy (`Resource.WEAPON_INNATE_ENERGY`, `stack >= 1`, built by landing basic attacks in battle mode) before `canExecute` succeeds; creative bypasses the resource predicate.

## Weapon Innate Skill Bridge

Root cause of the earlier unreliable hold: with `eventBus` enabled for `key.epicfight.weapon_innate_skill`, pressing it broadcast `InputEvent.MouseButton.Pre(button 0)`. Epic Fight's `ControllEngine.Events.mouseEvent` routes `keyHash.getAll(MOUSE 0)` to both `attackKeyPressed(ATTACK)` and `weaponInnateSkillKeyPressed(WEAPON_INNATE_SKILL)`. `attackKeyPressed` runs `KeyMapping.set(options.keyAttack.getKey(), false)` (clearing the down flag of every mapping on MOUSE 0, including the one ControlFlex just pressed) and sets `weaponInnatePressToggle = true` because both mappings share mouse button 0. The handler order inside `KeyMappingLookup` is HashMap-order dependent whenever `KeyMapping.resetMapping()` runs (Controls screen, ControlFlex's `ActionDetailModal`), so clearing the toggle in the second handler raced: when `attackKeyPressed` ran afterwards it re-armed the toggle, leading to the shared-key branch (mining attack when looking at a block, premature `sendExecuteRequest`/charge reset otherwise). Other mods listening to left mouse also reacted.

Fix:

1. Compat JSON per-key override: `"key.epicfight.weapon_innate_skill": { "channels": ["keyMapping"] }` — no `eventBus` broadcast. The key mapping state is still set on press/release by ControlFlex's `keyMapping` channel; Epic Fight's `attackKeyPressed` never runs for the button.
2. `EpicFightWeaponSkillBridge.tick()` (called from `CfxEpicFightMod` every `ClientTickEvent.END`):

```java
boolean active = provider.isGameActionActive("epicfight:key.epicfight.weapon_innate_skill");
if (!controller.beginTick(active, patch.isBattleMode())) return;
if (player.isSpectator() || isAlreadyChargingWeaponInnate(patch)) { controller.onAttemptResult(false, true); return; }
SkillContainer skill = patch.getSkill(SkillSlots.WEAPON_INNATE);
if (skill == null || skill.getSkill() == null) { controller.onAttemptResult(false, true); return; }
SkillExecuteEvent event = skill.sendExecuteRequest(patch, engine);
controller.onAttemptResult(event.isExecutable(), event.isCanceled());
```

This is Epic Fight's own dedicated-key body (`weaponInnateSkillKeyPressed` when `WEAPON_INNATE_SKILL`'s key differs from `ATTACK`'s), including its `shouldReserverKey` retry: `WeaponSkillPressController` attempts on the rising edge of the ControlFlex action (battle mode only) and retries for the next 8 ticks while not executable/not canceled, mirroring `ControllEngine.reserveKey` (`reserveCounter = 8`). Success/cancel clears the budget; `reset()` runs when the player/patch/API is unavailable.
3. `ControllEngineMixin` keeps a single `@Inject(method = "isKeyDown", at = @At("HEAD"))`: while ControlFlex reports the action active and Epic Fight still uses the shared default key, `isKeyDown(WEAPON_INNATE_SKILL)` returns true so holding continues charging and releasing ends the charge through Epic Fight's normal `chargeKeyUnpressed` branch, even if another action clears the shared MOUSE 0 down state.

Behavior:

- Press: request sent on the press edge (chargeable skills send `CHARGING_START`; instant ones send `ACTIVATE`). Packets go through `ControllEngine.addPacketToSend` and Epic Fight's next END flush.
- Hold: `isKeyDown(WEAPON_INNATE_SKILL)` stays true via the mixin; charge ticks accumulate; releasing makes it false and Epic Fight casts at the accumulated charge (at least `minChargingTicks`).
- Not executable (energy empty, during another animation, cooldown): retries for 8 ticks; if it becomes executable the request is sent once and retries stop.
- Physical mouse/keyboard: ControlFlex action inactive → bridge does nothing, mixin falls through → Epic Fight's native behavior (including raw GLFW mouse hold) is unchanged.
- Rebinding `weapon_innate_skill` in Epic Fight's controls also works: the bridge drives the skill independent of the key, and the mixin can be inactive (key-mapping down state is no longer cleared by the attack path for a distinct key).

## Guard Action (`cfx_compat_epicfight:guard`)

Epic Fight 19.5.26 never registers `key.epicfight.guard` (`registerKeys` leaves `event.register(GUARD)` commented out) and `ControllEngine.guardPressed` is an empty stub, so there is no Epic Fight key action to bind. Guarding itself is driven by the vanilla use key: `GuardSkill.onInitiate` listens to `CLIENT_ITEM_USE_EVENT` / `SERVER_ITEM_USE_EVENT` (triggered by `PlayerInteractEvent.RightClickItem`), checks guard-capable weapon + executable state, and calls `startUsingItem(MAIN_HAND)`; `HURT_EVENT_PRE` then guards while `isUsingItem()`.

The bridge therefore registers a native ControlFlex action instead of a `KeyMapping`:

- `CfxEpicFightPlugin.onRegisterActions` → `ActionRegistration.builder("cfx_compat_epicfight:guard").nameKey("key.cfx_compat_epicfight.guard").layer(ActionLayer.IN_GAME).build()` — no default binding, no `groupModId`, so the player binds it and it stays visible in every global list. Name translations: `assets/cfx_compat_epicfight/lang/{en_us,zh_cn}.json`.
- `epicfight.json` → `"cfxActions": ["cfx_compat_epicfight:guard"]` attributes the action to the Epic Fight card.
- `EpicFightGuardBridge.tick()` (per client tick, `ClientTickEvent.END`) reads the handle's `isActive()` and drives `GuardUseInjection`:
  - action active, no screen, player/world present, `options.keyUse` up → `KeyMapping.set(keyUse.getKey(), true)` (`PRESS`, key now owned);
  - action ends or a screen opens → `KeyMapping.set(..., false)` (`RELEASE`) unless ControlFlex's built-in `use` action is active;
  - external holder already pressed the key → borrow without owning; if it lets go mid-hold → take ownership.
- The vanilla chain then does the rest: `Minecraft.handleKeybinds()` sees `keyUse.isDown()` → `startUseItem()` → `RightClickItem` → `GuardSkill.startUsingItem`; releasing `keyUse` makes vanilla call `releaseUsingItem`.

Tests: `GuardUseInjectionTest` covers the ownership state machine.

## State Bridge

```java
// EpicFightStateBridge.tick()
boolean mode = queryCurrentMode();      // LocalPlayerPatch.isBattleMode(), false if player/patch null
boolean changed = tracker.update(mode); // first call always true
if (changed || !pushed) {
    pushed = pushState(mode);           // IPlayerStateRegistry.setState("epicfight:battle_mode", mode)
}
```

`BattleModeTracker` deduplicates so ControlFlex only receives state notifications on real transitions. `pushed` retries if the registry was momentarily unavailable. Exceptions in capability lookup are logged at WARN and treated as `false`. API floor is `0.9.2.5` (the version bundled by ControlFlex 0.9.1 builds) though the mod compiles against `0.9.3`.

## Camera Bridge

`EpicFightCameraBridge.tryConsumeCameraTurn(yaw, pitch)` is invoked for ControlFlex's `RAW_DIRECT` / `PLAYER_DIRECT` look modes (and skipped for `SIMULATE`, which already travels through vanilla `MouseHandler` → EF's `MixinMouseHandler`).

```java
LocalPlayerPatch patch = EpicFightCapabilities.getEntityPatch(player, LocalPlayerPatch.class);
Action action = CameraTurnDecision.decide(
        patch.getEntityState().turningLocked(),
        player.isRidingJumpable(),
        patch.isTargetLockedOn());
```

| Action | Effect |
|---|---|
| `PASS_THROUGH` | returns `false`; ControlFlex writes player rotation as usual |
| `DROP` | returns `true` without writing anything (target-locked: EF camera faces the target) |
| `ROTATE_CAMERA` | `RenderEngine.rotateCameraByMouseInput(effectivePitch, yaw)` then returns `true` |

Argument mapping matches EF's `MixinMouseHandler` redirect (`rotateCameraByMouseInput(xRotDelta, yRotDelta)`): `yaw` is passed second, pitch first. `effectivePitch` negates pitch when `mc.options.invertYMouse().get()` is true, because EF's mouse redirect receives pitch after vanilla's inversion while ControlFlex's consumer callback runs before its own inversion.

When turning stops being locked, EF's `RenderEngine.correctCamera` unlocks and writes the accumulated camera rotation back to the player — no action is needed from the bridge.

## Build

- ModDevGradle `net.neoforged.moddev.legacyforge` 2.0.141, Gradle 8.8, Java 17 toolchain; `gradlew` auto-detects a local JDK 17 (override with `ORG_GRADLE_JAVA_HOME`).
- Dependencies: `compileOnly com.github.ControlFlexMC:control-flex-api:0.9.3` (JitPack), `compileOnly curse.maven:epicfight-405076:5593321` (19.5.26, CurseMaven remapped to named), JUnit 5 for tests.
- Mixin config `cfx-compat-epicfight.mixins.json` (client list: `ControllEngineMixin`) + annotation processor `org.spongepowered:mixin:0.8.5:processor`; generated refmap is empty because all injectors target Epic Fight with `remap = false` and MC class names are stable under Forge SRG. `MixinConfigs` is declared in the jar manifest.
- `tools/build-forge.sh [--release] [--clean]`: deploys to `MC_1_19_2_FORGE_PATH` when set, copies release artifact to `RELEASE_DEPLOY_PATH` with `--release`.
- Tests: `CompatConfigInstallerTest`, `CameraTurnDecisionTest`, `BattleModeTrackerTest`, `WeaponSkillPressControllerTest`, `GuardUseInjectionTest` (all Minecraft-free; production logic that needs the game lives in the glue and mixin classes).
