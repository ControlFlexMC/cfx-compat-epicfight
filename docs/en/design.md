# Design

## Problem

Epic Fight 1.18.2 (`18.5.26`) has **no controller-mod abstraction**: there is no `IEpicFightControllerMod`, `ControllerBinding`, `PlayerInputState` or `EpicFightInputAction`. Its client input lives in `ControllEngine`:

- combat keys arrive through Forge `InputEvent.Key` / `InputEvent.MouseButton` and are routed via `KeyMappingLookup` to per-key handlers;
- held state and one-shot keys use `KeyMapping.isDown()` and `KeyMapping.consumeClick()`;
- movement reads vanilla `LocalPlayer.input` (`MovementInputUpdateEvent`).

So the 1.20.1 approach (register a controller mod, overwrite `controllerBinding()`, feed `PlayerInputState`) has no hook on 1.18.2 and was removed.

ControlFlex 0.9.x exposes compat **dispatch channels** per dynamic mod key (`channels` in compat JSON): `keyMapping` writes `KeyMapping` down state + `clickCount`, `eventBus` posts Forge `InputEvent.Key` / `InputEvent.MouseButton.Pre`. Together they match every read point of Epic Fight 1.18.2:

| Channel | ControlFlex action | Epic Fight 1.18.2 read point |
|---|---|---|
| `keyMapping` | `KeyMapping` down + `clickCount++` | `ControllEngine.isKeyDown()`, `consumeClick()` |
| `eventBus` | `ForgeHooksClient.onKeyInput` / `InputEvent.MouseButton.Pre` | `ControllEngine` `mouseEvent` / `keyboardEvent` |

Movement needs no bridge: ControlFlex installs its `DualInput` as `LocalPlayer.input`, which Epic Fight's `inputTick` already consumes.

Two capabilities still need code:

- **Battle mode state**: `ChangePlayerModeEvent` does not exist in 18.5.26; mode flips directly through `PlayerPatch.toBattleMode/toMiningMode` (commands, auto-switch, packets). ControlFlex's `playerState` conditions need the bridge to push `epicfight:battle_mode`.
- **Camera turn takeover**: `MixinMouseHandler` redirects `LocalPlayer.turn(yRot, xRot)` — when `turningLocked()` it calls `RenderEngine.rotateCameraByMouseInput(xRotDelta, yRotDelta)`; when target-locked it drops the turn. ControlFlex's direct / smooth-direct look writes player yaw/pitch directly, bypassing that redirect. An `ICameraLookConsumer` reproduces the same decision.

## Architecture

```
Gamepad → ControlFlex 0.9.1
   ├─ inGameKeys (keyMapping + eventBus) ──→ Epic Fight ControllEngine
   ├─ weapon_innate_skill (keyMapping only) → EpicFightWeaponSkillBridge → sendExecuteRequest
   ├─ cfx_compat_epicfight:guard (native action) → EpicFightGuardBridge → hold vanilla keyUse → GuardSkill
   ├─ DualInput (player.input) ────────────→ Epic Fight MovementInputUpdateEvent
   ├─ screenKeys (keyMapping) ─────────────→ ItemTooltipEvent (weapon innate skill tooltip)
   └─ ICameraLookConsumer
         → EpicFightCameraBridge → CameraTurnDecision
              ├─ ROTATE_CAMERA → RenderEngine.rotateCameraByMouseInput(pitch, yaw)
              ├─ DROP          → swallow frame (target locked)
              └─ PASS_THROUGH  → ControlFlex writes player rotation

CfxEpicFightMod (ClientTickEvent.END)
   ├─ CfxEpicFightPlugin.getStateBridge().tick()
   │     → EpicFightStateBridge → BattleModeTracker → IPlayerStateRegistry("epicfight:battle_mode")
   ├─ CfxEpicFightPlugin.getWeaponSkillBridge().tick()
   └─ CfxEpicFightPlugin.getGuardBridge().tick()
```

## Component Roles

### CfxEpicFightMod — Forge entry point

Client-only `@Mod`. Registers on the Forge event bus and on `ClientTickEvent.Phase.END` ticks the plugin's state bridge, weapon-skill bridge and guard bridge.

### CfxEpicFightPlugin — ControlFlex SPI plugin

- `onInstallCompatConfigs` → SHA-1-aligns bundled `epicfight.json` into `config/controlflex/compat/mods/` (overwrites only when bytes differ or missing) and deletes leftover `epicfight_keys.json`. Never touches `compat/user/`.
- `onRegisterActions` → registers the native ControlFlex action `cfx_compat_epicfight:guard` (in-game only, no default binding; the compat config's `cfxActions` attributes it to the Epic Fight card).
- `cameraLookConsumer()` → returns `EpicFightCameraBridge::tryConsumeCameraTurn`.
- `onControlFlexReady` → requires API ≥ `0.9.2.5` (compiled against 0.9.3), initializes the state bridge, logs the current `battle_mode`.
- No `onInstallGuideAssets`: ControlFlex 0.9.x ignores `config/controlflex/guides/mods/` and the old guide JSON format (`categories`/`trigger`) is obsolete.

### CompatConfigInstaller — Minecraft-free helper

SHA-1 computation, byte-diff overwrite gate, legacy file deletion. Unit-tested without Minecraft.

### EpicFightStateBridge + BattleModeTracker

Queries `EpicFightCapabilities.getEntityPatch(player, LocalPlayerPatch.class).isBattleMode()` once per client tick and pushes `epicfight:battle_mode` via `IPlayerStateRegistry.setState` only when changed (first observation always pushes, including `false`). Retries while the registry is unavailable.

### EpicFightGuardBridge + GuardUseInjection

Epic Fight 1.18.2 has no usable guard key: `EpicFightKeyMappings.GUARD` exists but `registerKeys` never registers it, `ControllEngine.guardPressed` is an empty stub, and guarding is actually triggered by the vanilla use key (`GuardSkill` listens to `CLIENT_ITEM_USE_EVENT`/`SERVER_ITEM_USE_EVENT` from `PlayerInteractEvent.RightClickItem` and calls `startUsingItem(MAIN_HAND)`).

The bridge exposes a ControlFlex-native action `cfx_compat_epicfight:guard` instead of a fake `KeyMapping`. While the action is active and safe (`player != null`, `level != null`, `screen == null`), `EpicFightGuardBridge` holds `options.keyUse` down via `KeyMapping.set(key, true)`; vanilla `Minecraft.handleKeybinds()` then runs `startUseItem()` → `GuardSkill` starts guarding. When the action ends (or a screen opens), it releases the key unless ControlFlex's own built-in `use` action is still active, in which case ownership is handed to it.

`GuardUseInjection` is the Minecraft-free ownership state machine: it emits `PRESS`/`RELEASE`/`NONE`, borrows a key already held externally without owning it, re-presses if an owned key is cleared mid-hold, and never releases a key an external holder still needs. Unit-tested.

### EpicFightWeaponSkillBridge + WeaponSkillPressController + ControllEngineMixin

Epic Fight 18.5.26 binds `WEAPON_INNATE_SKILL` and `ATTACK` to the same key (mouse button 0) by default. Routing the ControlFlex action through `eventBus` broadcast a left-mouse Forge event: `ControllEngine.attackKeyPressed` ran too (wiping the down state of every mapping on MOUSE 0 and racing `weaponInnatePressToggle` with the action handler, order depending on `KeyMapping.resetMapping()`'s HashMap ordering), and other left-mouse listeners reacted as well. The symptom was tap-to-attack / mining-branch interference and unreliable hold casts.

The compat config now routes `key.epicfight.weapon_innate_skill` through `keyMapping` **only** — no `eventBus`, so no left-mouse Forge event is broadcast for that action and Epic Fight's shared-key `attackKeyPressed` never runs for it. The bridge drives the skill itself:

| Component | Responsibility |
|---|---|
| `EpicFightWeaponSkillBridge` | Per client tick polls `IActionStateProvider.isGameActionActive("epicfight:key.epicfight.weapon_innate_skill")`; on the press edge calls Epic Fight's own `SkillContainer.sendExecuteRequest(patch, controllEngine)` (Epic Fight's dedicated-key path) and mirrors the 8-tick reserve retry when the request is not executable yet. Skips spectators and an already-charging weapon innate skill. |
| `WeaponSkillPressController` | Minecraft-free state machine: rising-edge detection, battle-mode gate, retry budget (1 press attempt + 8 reserve ticks), cleared on executable/canceled, reset when the player/world is unavailable. Unit-tested. |
| `ControllEngineMixin` (single `@Inject` on `isKeyDown`) | While ControlFlex reports the action held and Epic Fight still uses its shared default key, reports `isKeyDown(WEAPON_INNATE_SKILL)` as true so charging persists and releases on button-up even if a concurrent action clears the shared KeyMapping down flag. |
| `EpicFightWeaponSkillSupport` | Shared read-only predicates (`isSharedDefaultKey`, `isControlFlexActionActive`, `isHeldByControlFlex`). |

Physical mouse/keyboard is unaffected: with the ControlFlex action inactive the bridge does nothing and Epic Fight's native mouse path (including its GLFW hold check) runs as-is. In survival the skill still consumes Epic Fight's Weapon Innate Energy built from basic-attack hits; creative bypasses the resource check.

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

## Compat JSON (`epicfight.json`, EF 18.5.26)

| Section | Entries | Rationale |
|---|---|---|
| `inGameKeys.channels` | `["keyMapping", "eventBus"]` | Needed by EF `ControllEngine` (`InputEvent` triggers + `isDown`/`consumeClick`) for most actions |
| `inGameKeys["key.epicfight.weapon_innate_skill"]` | `{ "channels": ["keyMapping"] }` | Avoids broadcasting the shared left-mouse Forge event; the bridge drives this skill directly |
| `inGameKeys` | `switch_mode`, `attack`, `dodge`, `weapon_innate_skill`, `mover_skill`, `lock_on`, `skill_gui` | All operable 18.5.26 keys (`guard` is never registered, so guard is exposed as the native `cfx_compat_epicfight:guard` action; `lock_on_shift_*` are 20.x-only) |
| `cfxActions` | `cfx_compat_epicfight:guard` | Attributes the native guard action to the Epic Fight card (attribution only; it stays in every global list) |
| `screenKeys.channels` | `["keyMapping"]` | Tooltip check reads `KeyMapping.isDown()` inside GUI screens |
| `screenKeys` | `show_tooltip` | `ItemTooltipEvent` only fires while a screen/overlay is open |
| `ignoreKeys` | `config` | Unbound configuration key |
| `tips` | `weapon_innate_skill`, `mover_skill` | Dedicated trigger + Weapon Innate Energy note / shared Jump button for the mobility skill |
| `dependencies` | `cfx_compat_epicfight` | Config stays inactive without this bridge |

`mod_versions[0].version = ""` matches any installed Epic Fight version; the mod's `mods.toml` enforces `[18.5,)`.

## Dependencies & Versioning

| Item | Value |
|---|---|
| MC / Forge | 1.18.2 / 40.3.12 (`forge_version_range=[40.0.0,)`, `loader_version_range=[40,)`) |
| ControlFlex runtime / API | ≥ 0.9.1 / compile `com.github.ControlFlexMC:control-flex-api:0.9.3`; runtime API floor `0.9.2.5` |
| Epic Fight | ≥ 18.5 / compile `curse.maven:epicfight-405076:5593312` (18.5.26) |
| mod_version | 0.8.8 (artifact `cfx-compat-epicfight-0.8.8[.build]-mc1.18.2-forge.jar`) |
| `pack_format` | 8 |

## Known Limits

- `mover_skill` needs to share its gamepad button with ControlFlex's built-in Jump to reproduce EF's tap-jump / hold-mobility behavior.
- `weapon_innate_skill` is driven by the bridge on press + retry; it still requires Epic Fight's Weapon Innate Energy (basic-attack hits in battle mode) unless in creative.
- `cfx_compat_epicfight:guard` guards through Epic Fight's native use-key path: it needs a weapon with guard capability and a valid action state, and only HOLD/TOGGLE-style bindings keep guarding (a PRESS binding is a single use tap). It never appears in the vanilla controls screen.
- While target-locked, direct/smooth-direct look is dropped (EF's camera stays on the target) — matching EF's own mouse handler.
- No guide HUD entries: ControlFlex 0.9.x no longer reads `guides/mods/`.
