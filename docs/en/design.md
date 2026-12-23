# Design — MC 1.16.5 / Epic Fight 16.6.5

## Context

- MC 1.16.5, Forge 36.2.42, Java 8 runtime
- Epic Fight 16.6.5 (`esmanifest` MCP-named jar, keys under `key.epicfight.*`)
- ControlFlex 0.9.1, API 0.9.3 (Java 8 bytecode)

Epic Fight 16.6.5 has no controller SPI. `ControllEngine` subscribes to Forge
`InputEvent.KeyInputEvent` / `InputEvent.MouseInputEvent`, maps the input
through `KeyBindingMap` (`keyFunctions`), and reads hold state through its own
`isKeyDown(KeyBinding)` which calls `GLFW.glfwGetKey` / `glfwGetMouseButton`
directly (it never consults `KeyBinding.isKeyDown()`).

## Data flow

```
Gamepad
  → ControlFlex 0.9.1 (MC 1.16.5)
     ├─ inGameKeys (keyMapping + eventBus) ──→ Epic Fight ControllEngine
     │                                           switch_mode / dodge / attack / sneak
     ├─ weapon_special_skill (keyMapping only)
     │      → EpicFightWeaponSkillBridge → SkillContainer.sendExecuteRequest
     │        + EpicFightNetworkManager.sendToServer + lockHotkeys
     ├─ skill_gui (keyMapping only)
     │      → ControllEngine.tick → SKILL_EDIT.isPressed()
     ├─ screenKeys show_tooltip → EpicFightInputSupport
     │      → ControllEngineMixin.isKeyDown (HEAD, returns true while active)
     ├─ cfx_compat_epicfight:attack (battle mode only)
     │      → EpicFightAttackBridge → ControllEngineAttackInvoker
     │        (attackKeyPressed on press edge; hold state via isKeyDown mixin)
     ├─ vanilla Input (DualInput) ──────────→ attack / movement / use
     └─ ICameraLookConsumer
            → EpicFightCameraBridge → CameraTurnDecision
                 ├─ ROTATE_CAMERA → RenderEngine.setCameraRotation(pitch, yaw)
                 └─ PASS_THROUGH  → RenderEngine.unlockRotation(player) if locked;
                                    ControlFlex writes player turn

CfxEpicFightMod (ClientTickEvent.END)
  → EpicFightStateBridge → BattleModeTracker → IPlayerStateRegistry("epicfight:battle_mode")
  → EpicFightWeaponSkillBridge
  → EpicFightGuardBridge → GuardUseInjection → GameSettings.keyBindUseItem.setPressed
```

## Epic Fight 16.6.5 input model

| Key (lang key) | EF object | How EF reads it | Compat channels | Bridge handling |
|---|---|---|---|---|
| `key.epicfight.switch_mode` | `EpicFightKeyMappings.SWITCH_MODE` (R) | `InputEvent` → `switchModeKeyPressed`, action == 1 → `toggleMode()` | `keyMapping` + `eventBus` | none |
| `key.epicfight.dodge` | `EpicFightKeyMappings.DODGE` (LEFT_ALT) | `InputEvent` → `dodgeKeyPressed` (action == 1, battle mode) | `keyMapping` + `eventBus` | none |
| `key.epicfight.weapon_special_skill` | `EpicFightKeyMappings.SPECIAL_SKILL` (`SpecialAttackKeyMapping`, MOUSE 0 default) | dedicated-key path only when the key is not shared with Attack; shared default uses the long-press-Attack tick path | `keyMapping` only | `EpicFightWeaponSkillBridge` (poll + `sendExecuteRequest` + reserve retries + send packets) |
| `key.epicfight.skill_gui` | `EpicFightKeyMappings.SKILL_EDIT` (K) | `ControllEngine.tick()` polls `SKILL_EDIT.isPressed()` (press-time based) | `keyMapping` only | none |
| `key.epicfight.show_tooltip` | `EpicFightKeyMappings.SPECIAL_SKILL_TOOLTIP` (P) | `RenderEngine.Events.itemTooltip` → `controllEngine.isKeyDown(SPECIAL_SKILL_TOOLTIP)` | `screenKeys` + `keyMapping` | `ControllEngineMixin.isKeyDown` checks ControlFlex GUI action |
| vanilla attack / sneak / back | `GameSettings.keyBindAttack` / `keyBindSneak` / `keyBindBack` | `ControllEngine.tick` / `dodgeKeyPressed` / `LocalPlayerPatch.shouldBlockMoving` via `isKeyDown` | ControlFlex built-in actions | `ControllEngineMixin.isKeyDown` maps `attack` / `sneak` / `move_backward` |

Epic Fight 16.6.5 has no `guard`, `weapon_innate_skill`, `mover_skill`, `lock_on`
key bindings; the 16.6.5 `EpicFightKeyMappings` only registers the five keys
listed above.

### Weapon Special Skill isolation

- Default binding is `SpecialAttackKeyMapping` on `MOUSE 0`, the same key as
  Attack. `SpecialAttackKeyMapping.isActiveAndMatches` rejects that shared
  input, and the Forge event path never receives a "key press" from a gamepad.
- The compat config routes `key.epicfight.weapon_special_skill` through
  `keyMapping` only, so no shared left-click Forge event is broadcast (no
  accidental Attack trigger or other mod reacting to LMB).
- `EpicFightWeaponSkillBridge` polls the action state every client tick and, on
  the rising edge in battle mode, calls
  `SkillContainer.sendExecuteRequest(LocalPlayerPatch, Set)` on
  `SkillCategories.WEAPON_SPECIAL_ATTACK`. The queued packets are sent with
  `EpicFightNetworkManager.sendToServer` and `ControllEngine.lockHotkeys()` is
  called, matching EF's dedicated-key handler.
- Retry budget mirrors EF's `reserveCounter` (8 ticks) via
  `WeaponSkillPressController`.

### Battle-only Attack action

`cfx_compat_epicfight:attack` is registered next to `guard`
(`ActionLayer.IN_GAME`, no default binding) and listed in `cfxActions`;
`lang/{en_us,zh_cn}.json` provides `key.cfx_compat_epicfight.attack`.

Epic Fight 16.6.5's battle attack is not read from `keyBindAttack.isDown()`:
`ControllEngine.attackKeyPressed(KeyBinding, int)` (Forge input event) arms
`mouseLeftPressToggle`, then `tick()` picks `BASIC_ATTACK` / `AIR_ATTACK` on
release or `WEAPON_SPECIAL_ATTACK` after a long hold on the shared key.

- `EpicFightAttackBridge` polls the action; `AttackPressController` emits only
  the press edge and only in battle mode. A button already held outside battle
  mode does not fire on entering battle; release + repress is required.
- On the edge it calls EF's private `attackKeyPressed(keyBindAttack, 1)`
  through the `ControllEngineAttackInvoker` `@Invoker` mixin (`remap = false`),
  so tap/hold/release and the shared-key long-press path work like a real key
  press and no Forge mouse event is posted.
- `EpicFightInputSupport.isHeldByControlFlex(keyBindAttack)` also accepts this
  action, keeping `ControllEngine.isKeyDown(keyBindAttack)` true while held.
- Mining mode / vanilla attacks stay on ControlFlex's built-in `attack`; do not
  bind both attack actions to the same button.

### Raw-GLFW `isKeyDown` Mixin

`ControllEngineMixin` (`@Mixin(value = ControllEngine.class, remap = false)`)
injects at `HEAD` of `isKeyDown(KeyBinding)` and returns `true` when
`EpicFightInputSupport.isHeldByControlFlex(key)` matches a ControlFlex-held
action. Physical input is untouched (the ControlFlex action is inactive for
physical mouse/keyboard) and Epic Fight's original GLFW poll runs as fallback.

### Battle mode state

`EpicFightStateBridge` resolves the local `LocalPlayerPatch` through
`EpicFightCapabilities.CAPABILITY_ENTITY`, polls `isBattleMode()` once per
client tick, and pushes `epicfight:battle_mode` only on change (first value
always pushed). `BattleModeTracker` is pure and unit-tested.

### Guard action

`CfxEpicFightPlugin.onRegisterActions` registers the native ControlFlex action
`cfx_compat_epicfight:guard` (`ActionLayer.IN_GAME`, no default binding). The
compat JSON lists it in `cfxActions` so ControlFlex shows it on the Epic Fight
card, and `lang/{en_us,zh_cn}.json` provides `key.cfx_compat_epicfight.guard`.

While the action is active and no screen is open, `EpicFightGuardBridge` holds
vanilla `gameSettings.keyBindUseItem` (`setPressed`) so `handleKeybinds →
startUseItem → RightClickItem → GuardSkill` runs. `GuardUseInjection` prevents
stealing or clearing a use key held by ControlFlex's own Use action and releases
immediately when a screen opens or the guard action ends.

### Camera bridge

Epic Fight 16.6.5 `MixinMouseHelper` redirects the mouse turn as:

```
if (turningLocked && !player.isRidingHorse()) renderEngine.setCameraRotation(pitch * invertSign, yaw);
else { if (renderEngine.isPlayerRotationLocked()) renderEngine.unlockRotation(player); player.turn(yaw, pitch * invertSign); }
```

`CameraTurnDecision` implements that branch order (no `DROP`: 16.6.5 has no
target-lock). `EpicFightCameraBridge` is registered as the plugin's
`ICameraLookConsumer`; when `ROTATE_CAMERA`, it applies
`gameSettings.invertMouse` to the pitch and calls `RenderEngine.setCameraRotation`
(which scales by 0.15 internally); when `PASS_THROUGH`, it unlocks EF's camera
and returns `false` so ControlFlex turns the player.

## Build and runtime

| Item | Value |
|---|---|
| Loader / API | Forge 36.2.42 / Java 8 toolchain |
| Build plugin | UniMined `xyz.wagyourtail.unimined` 1.4.1 (Gradle 8.8) |
| Mappings (compile) | `mcp('snapshot', '20210309-1.16.5')` — EF 16.6.5 references MC with MCP class names (`KeyBinding`, `GameSettings`, `ClientPlayerEntity`, …) |
| Production remap | `defaultRemapJar = true` — MCP → SRG |
| Epic Fight dependency | Curse Maven `curse.maven:epicfight-405076:4867904` (`compileOnly`) |
| ControlFlex API | `com.github.ControlFlexMC:control-flex-api:0.9.3` (Java 8 bytecode) |
| Mixin | `cfx-compat-epicfight.mixins.json` (`ControllEngineMixin`, `ControllEngineAttackInvoker`), `compatibilityLevel: JAVA_8`, `remap = false`, no annotation processor/refmap needed |
| Artifact | `cfx-compat-epicfight-0.8.8.1-mc1.16.5-forge.jar` (release omits build id) |

## Known limitations

- Epic Fight 16.6.5 has no `mover_skill`, `lock_on`, `weapon_innate_skill` or
  guard key binding; only the five 16.6.5 keys plus the native guard action are
  exposed.
- No guide HUD entries: ControlFlex 0.9.x ignores `guides/mods/`.
- The weapon special-skill tooltip only fires while a screen is open and the
  `show_tooltip` GUI action is held.
- `cfx_compat_epicfight:attack` is intentionally battle-mode only; mining mode
  requires ControlFlex's built-in `attack`.
- Compat JSON is source of truth; tests cover the pure controllers/deciders only.
