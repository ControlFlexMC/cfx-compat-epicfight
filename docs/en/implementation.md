# Implementation

## Lifecycle

1. Forge constructs `CfxEpicFightMod`; on `Dist.CLIENT` it registers itself on `MinecraftForge.EVENT_BUS`.
2. ControlFlex starts, initializes its API, then discovers `IControlFlexPlugin` services (`CfxEpicFightPlugin`):
   - `onInstallCompatConfigs` runs first: reads bundled `/assets/cfx_compat_epicfight/compat/epicfight.json`, compares SHA-1 with `config/controlflex/compat/mods/epicfight.json`, calls `ICompatAssetInstaller.install(...)` only when different/missing, then deletes legacy `epicfight_keys.json` in that folder.
   - `cameraLookConsumer()` is registered by ControlFlex's `CameraLookConsumerRegistry` and consulted on every direct / smooth-direct camera frame.
   - `onControlFlexReady` checks `requireApiVersion("0.9.3")` and calls `stateBridge.initialize()`.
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
    "inGameKeys": {
      "channels": ["keyMapping", "eventBus"],
      "key.epicfight.switch_mode": {},
      "key.epicfight.attack": {},
      "key.epicfight.dodge": {},
      "key.epicfight.weapon_innate_skill": {},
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
| `attack` / `weapon_innate_skill` | `keyMapping` + `eventBus` (`MouseButton` because bound to MOUSE 0 by default) | `ControllEngine.attackKeyPressed` / `weaponInnateSkillKeyPressed` (via `keyHash.getAll(MOUSE 0)`) |
| `dodge`, `lock_on`, `switch_mode` | `keyMapping` + `eventBus` (`InputEvent.Key`) | `dodgeKeyPressed`, `lockonPressed`, `switchModeKeyPressed` |
| `mover_skill` | same (default `InputEvent.Key` SPACE) | `moverKeyPressed` → `moverPressToggle`, resolved in `inputTick` using vanilla `options.keyJump.isDown()` |
| `skill_gui` | `keyMapping` (`clickCount++`) | `EpicFightKeyMappings.SKILL_EDIT.consumeClick()` in `ControllEngine.tick()` |
| `show_tooltip` | `screenKeys` → `keyMapping` | `RenderEngine.itemTooltip` → `controllEngine.isKeyDown(WEAPON_INNATE_SKILL_TOOLTIP)` |

Notes:

- `eventBus` is required: EF 1.19.2 triggers actions from Forge input events, not `KeyMapping` polling.
- `mover_skill`: EF compares the pressed key with `options.keyJump`'s bound key; tapping jumps, holding past `longPressCount` executes the mobility skill. Binding it to the same gamepad button as ControlFlex's built-in Jump makes `keyJump.isDown()` true while held.
- `weapon_innate_skill` and `attack` both default to mouse button 0. Two separate gamepad triggers need a rebind of `key.epicfight.weapon_innate_skill` in Epic Fight's controls screen.

## State Bridge

```java
// EpicFightStateBridge.tick()
boolean mode = queryCurrentMode();      // LocalPlayerPatch.isBattleMode(), false if player/patch null
boolean changed = tracker.update(mode); // first call always true
if (changed || !pushed) {
    pushed = pushState(mode);           // IPlayerStateRegistry.setState("epicfight:battle_mode", mode)
}
```

`BattleModeTracker` deduplicates so ControlFlex only receives state notifications on real transitions. `pushed` retries if the registry was momentarily unavailable. Exceptions in capability lookup are logged at WARN and treated as `false`.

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
- No Mixin config, no refmap, no annotation processor.
- `tools/build-forge.sh [--release] [--clean]`: deploys to `MC_1_19_2_FORGE_PATH` when set, copies release artifact to `RELEASE_DEPLOY_PATH` with `--release`.
- Tests: `CompatConfigInstallerTest`, `CameraTurnDecisionTest`, `BattleModeTrackerTest` (all Minecraft-free; production logic that needs the game lives in the glue classes).
