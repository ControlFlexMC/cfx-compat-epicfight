# Design

## Problem

Epic Fight 1.19.2 (`19.5.26`) has **no controller-mod abstraction**: there is no `IEpicFightControllerMod`, `ControllerBinding`, `PlayerInputState` or `EpicFightInputAction`. Its client input lives in `ControllEngine`:

- combat keys arrive through Forge `InputEvent.Key` / `InputEvent.MouseButton` and are routed via `KeyMappingLookup` to per-key handlers;
- held state and one-shot keys use `KeyMapping.isDown()` and `KeyMapping.consumeClick()`;
- movement reads vanilla `LocalPlayer.input` (`MovementInputUpdateEvent`).

So the 1.20.1 approach (register a controller mod, overwrite `controllerBinding()`, feed `PlayerInputState`) has no hook on 1.19.2 and was removed.

ControlFlex 0.9.x exposes compat **dispatch channels** per dynamic mod key (`channels` in compat JSON): `keyMapping` writes `KeyMapping` down state + `clickCount`, `eventBus` posts Forge `InputEvent.Key` / `InputEvent.MouseButton.Pre`. Together they match every read point of Epic Fight 1.19.2:

| Channel | ControlFlex action | Epic Fight 1.19.2 read point |
|---|---|---|
| `keyMapping` | `KeyMapping` down + `clickCount++` | `ControllEngine.isKeyDown()`, `consumeClick()` |
| `eventBus` | `ForgeHooksClient.onKeyInput` / `InputEvent.MouseButton.Pre` | `ControllEngine` `mouseEvent` / `keyboardEvent` |

Movement needs no bridge: ControlFlex installs its `DualInput` as `LocalPlayer.input`, which Epic Fight's `inputTick` already consumes.

Two capabilities still need code:

- **Battle mode state**: `ChangePlayerModeEvent` does not exist in 19.5.26; mode flips directly through `PlayerPatch.toBattleMode/toMiningMode` (commands, auto-switch, packets). ControlFlex's `playerState` conditions need the bridge to push `epicfight:battle_mode`.
- **Camera turn takeover**: `MixinMouseHandler` redirects `LocalPlayer.turn(yRot, xRot)` — when `turningLocked()` it calls `RenderEngine.rotateCameraByMouseInput(xRotDelta, yRotDelta)`; when target-locked it drops the turn. ControlFlex's direct / smooth-direct look writes player yaw/pitch directly, bypassing that redirect. An `ICameraLookConsumer` reproduces the same decision.

## Architecture

```
Gamepad → ControlFlex 0.9.1
   ├─ inGameKeys (keyMapping + eventBus) ──→ Epic Fight ControllEngine
   ├─ DualInput (player.input) ────────────→ Epic Fight MovementInputUpdateEvent
   ├─ screenKeys (keyMapping) ─────────────→ ItemTooltipEvent (weapon innate skill tooltip)
   └─ ICameraLookConsumer
         → EpicFightCameraBridge → CameraTurnDecision
              ├─ ROTATE_CAMERA → RenderEngine.rotateCameraByMouseInput(pitch, yaw)
              ├─ DROP          → swallow frame (target locked)
              └─ PASS_THROUGH  → ControlFlex writes player rotation

CfxEpicFightMod (ClientTickEvent.END)
   → CfxEpicFightPlugin.getStateBridge().tick()
        → EpicFightStateBridge → BattleModeTracker → IPlayerStateRegistry("epicfight:battle_mode")
```

## Component Roles

### CfxEpicFightMod — Forge entry point

Client-only `@Mod`. Registers on the Forge event bus and drives `CfxEpicFightPlugin.getStateBridge().tick()` on `ClientTickEvent.Phase.END`.

### CfxEpicFightPlugin — ControlFlex SPI plugin

- `onInstallCompatConfigs` → SHA-1-aligns bundled `epicfight.json` into `config/controlflex/compat/mods/` (overwrites only when bytes differ or missing) and deletes leftover `epicfight_keys.json`. Never touches `compat/user/`.
- `cameraLookConsumer()` → returns `EpicFightCameraBridge::tryConsumeCameraTurn`.
- `onControlFlexReady` → requires API ≥ `0.9.2.5` (compiled against 0.9.3), initializes the state bridge, logs the current `battle_mode`.
- No `onInstallGuideAssets`: ControlFlex 0.9.x ignores `config/controlflex/guides/mods/` and the old guide JSON format (`categories`/`trigger`) is obsolete.

### CompatConfigInstaller — Minecraft-free helper

SHA-1 computation, byte-diff overwrite gate, legacy file deletion. Unit-tested without Minecraft.

### EpicFightStateBridge + BattleModeTracker

Queries `EpicFightCapabilities.getEntityPatch(player, LocalPlayerPatch.class).isBattleMode()` once per client tick and pushes `epicfight:battle_mode` via `IPlayerStateRegistry.setState` only when changed (first observation always pushes, including `false`). Retries while the registry is unavailable.

### EpicFightWeaponSkillSupport + WeaponSkillDispatch + ControllEngineMixin

Epic Fight 19.5.26 binds `WEAPON_INNATE_SKILL` and `ATTACK` to the same key (mouse button 0) by default. On a press of that shared key, `ControllEngine.attackKeyPressed` calls `KeyMapping.set(MOUSE 0, false)` (wiping the down state ControlFlex just set on `WEAPON_INNATE_SKILL`) and hold detection then relies on `GLFW.glfwGetMouseButton` — which is false for a gamepad. Result: gamepad presses of the action degrade into EF's tap path.

Fix (physical mouse/keyboard untouched — every hook is gated on ControlFlex reporting `epicfight:key.epicfight.weapon_innate_skill` active):

| Hook | Effect |
|---|---|
| `ControllEngine.isKeyDown(KeyMapping)` HEAD | returns `true` for `WEAPON_INNATE_SKILL` while ControlFlex holds the action (covers hold/charge release detection) |
| `ControllEngine.weaponInnateSkillKeyPressed` HEAD | cancels the shared-key no-op, clears `weaponInnatePressToggle`, and runs Epic Fight's own distinct-key body: `sendExecuteRequest(WEAPON_INNATE)` + `reserveKey` retry when `shouldReserverKey()` |

`WeaponSkillDispatch.shouldIntercept(sharedKey, actionPressed, controlFlexActionActive)` is the pure decision (unit-tested). If the player rebinds `weapon_innate_skill` in Epic Fight's controls to a distinct key, `sharedKey` is false and the mixin falls through to Epic Fight's native path.

### EpicFightCameraBridge + CameraTurnDecision

`CameraTurnDecision.decide(turningLocked, ridingJumpable, targetLockedOn)` mirrors EF's branch order:

| turningLocked | ridingJumpable | targetLockedOn | Action |
|---|---|---|---|
| false | any | false | PASS_THROUGH |
| false | any | true | DROP |
| true | true | false | PASS_THROUGH |
| true | true | true | DROP |
| true | false | any | ROTATE_CAMERA |

For `ROTATE_CAMERA`, `effectivePitch(pitch, invertYMouse)` applies vanilla's Y-inversion (which EF's mouse path has already applied before its redirect) and calls `RenderEngine.rotateCameraByMouseInput(pitch, yaw)`. Any exception falls back to `false` so ControlFlex keeps its normal path.

## Compat JSON (`epicfight.json`, EF 19.5.26)

| Section | Entries | Rationale |
|---|---|---|
| `inGameKeys.channels` | `["keyMapping", "eventBus"]` | Needed by EF `ControllEngine` (`InputEvent` triggers + `isDown`/`consumeClick`) |
| `inGameKeys` | `switch_mode`, `attack`, `dodge`, `weapon_innate_skill`, `mover_skill`, `lock_on`, `skill_gui` | All operable 19.5.26 keys (`guard` is not registered; `lock_on_shift_*` are 20.x-only) |
| `screenKeys.channels` | `["keyMapping"]` | Tooltip check reads `KeyMapping.isDown()` inside GUI screens |
| `screenKeys` | `show_tooltip` | `ItemTooltipEvent` only fires while a screen/overlay is open |
| `ignoreKeys` | `config` | Unbound configuration key |
| `tips` | `weapon_innate_skill`, `mover_skill` | Dedicated trigger for the innate skill / shared Jump button for the mobility skill |
| `dependencies` | `cfx_compat_epicfight` | Config stays inactive without this bridge |

`mod_versions[0].version = ""` matches any installed Epic Fight version; the mod's `mods.toml` enforces `[19.5,)`.

## Dependencies & Versioning

| Item | Value |
|---|---|
| MC / Forge | 1.19.2 / 43.5.2 (`forge_version_range=[43,)`, `loader_version_range=[43,)`) |
| ControlFlex runtime / API | ≥ 0.9.1 / compile `com.github.ControlFlexMC:control-flex-api:0.9.3`; runtime API floor `0.9.2.5` |
| Epic Fight | ≥ 19.5 / compile `curse.maven:epicfight-405076:5593321` (19.5.26) |
| mod_version | 0.9.1 (artifact `cfx-compat-epicfight-0.9.1[.build]-mc1.19.2-forge.jar`) |
| `pack_format` | 9 |

## Known Limits

- `mover_skill` needs to share its gamepad button with ControlFlex's built-in Jump to reproduce EF's tap-jump / hold-mobility behavior.
- `weapon_innate_skill` is fixed for gamepad only while Epic Fight keeps its default shared binding; after a manual rebind to a distinct key the mixin falls through to Epic Fight's native path.
- While target-locked, direct/smooth-direct look is dropped (EF's camera stays on the target) — matching EF's own mouse handler.
- No guide HUD entries: ControlFlex 0.9.x no longer reads `guides/mods/`.
