# Implementation — MC 1.16.5 / Epic Fight 16.6.5

## Source layout

| File | Role |
|---|---|
| `CfxEpicFightMod` | `@Mod` client entry; registers on Forge event bus; ticks bridges at `ClientTickEvent.Phase.END`. |
| `CfxEpicFightPlugin` | `IControlFlexPlugin`: installs `epicfight.json` with SHA-1 gate, deletes legacy `epicfight_keys.json`, registers `cfx_compat_epicfight:guard`, exposes camera look consumer, initializes state bridge. |
| `EpicFightAccess` | Resolves `LocalPlayerPatch` from `EpicFightCapabilities.CAPABILITY_ENTITY`. |
| `EpicFightInputSupport` | Maps Epic Fight keys to ControlFlex actions for the `isKeyDown` hook. |
| `EpicFightWeaponSkillBridge` | Drives `WEAPON_SPECIAL_ATTACK` from the ControlFlex action. |
| `WeaponSkillPressController` | Pure press-edge + 8-tick retry state machine. |
| `EpicFightGuardBridge` + `GuardUseInjection` | Native guard action → hold vanilla use key. |
| `EpicFightAttackBridge` + `AttackPressController` | Native battle-only attack action → `attackKeyPressed` invoker. |
| `EpicFightStateBridge` + `BattleModeTracker` | Poll and dedupe `epicfight:battle_mode`. |
| `EpicFightCameraBridge` + `CameraTurnDecision` | `ICameraLookConsumer` mirroring EF 16.6.5 `MixinMouseHelper`. |
| `CompatConfigInstaller` | Pure SHA-1 compare + legacy file delete (Java 8 compatible hex). |
| `mixin/ControllEngineMixin` | `isKeyDown(KeyBinding)` HEAD hook. |
| `mixin/ControllEngineAttackInvoker` | `@Invoker("attackKeyPressed")` interface for the native attack action. |

## Compat config

`src/main/resources/assets/cfx_compat_epicfight/compat/epicfight.json`
(installed to `config/controlflex/compat/mods/epicfight.json`):

```json
{
  "version": "",
  "cfxActions": ["cfx_compat_epicfight:guard", "cfx_compat_epicfight:attack"],
  "inGameKeys": {
    "channels": ["keyMapping", "eventBus"],
    "key.epicfight.switch_mode": {},
    "key.epicfight.dodge": {},
    "key.epicfight.weapon_special_skill": { "channels": ["keyMapping"] },
    "key.epicfight.skill_gui": { "channels": ["keyMapping"] }
  },
  "screenKeys": {
    "channels": ["keyMapping"],
    "key.epicfight.show_tooltip": {}
  }
}
```

- `switch_mode` / `dodge` are event-driven in Epic Fight 16.6.5 (ControllEngine
  only reacts to `InputEvent.KeyInputEvent` / `MouseInputEvent`), so they need
  `eventBus` + `keyMapping`.
- `skill_gui` is polled via `KeyBinding.isPressed()` in `ControllEngine.tick()`;
  ControlFlex's `keyMapping` channel writes the binding state and increments its
  press counter.
- `weapon_special_skill` keeps `keyMapping` only; the bridge polls the action
  state directly. No Forge LMB event is broadcast.
- `show_tooltip` is a GUI action; the mixin reads the ControlFlex GUI action
  state (`isGuiActionActive`), with a physical `isKeyDown` fallback.
- `cfxActions` attributes the native guard action to the Epic Fight card.

## Dispatch paths

| Action | Channels | EF path | Bridge |
|---|---|---|---|
| `key.epicfight.switch_mode` | `keyMapping`, `eventBus` | `keyboardEvent` → `switchModeKeyPressed` (action 1) → `toggleMode()` | — |
| `key.epicfight.dodge` | `keyMapping`, `eventBus` | `dodgeKeyPressed` (action 1, battle mode) → `DODGE` / `KNOCKDOWN_WAKEUP` `sendExecuteRequest` | — |
| `key.epicfight.weapon_special_skill` | `keyMapping` | dedicated-key handler ordered only for non-shared key; default shared with Attack | `EpicFightWeaponSkillBridge` |
| `key.epicfight.skill_gui` | `keyMapping` | `tick()` → `SKILL_EDIT.isPressed()` → `SkillEditScreen` | — |
| `key.epicfight.show_tooltip` | `screenKeys`, `keyMapping` | `RenderEngine$Events.itemTooltip` → `isKeyDown` | `ControllEngineMixin` |
| `cfx_compat_epicfight:guard` | ControlFlex native action | `handleKeybinds → startUseItem → RightClickItem → GuardSkill` | `EpicFightGuardBridge` |
| `cfx_compat_epicfight:attack` | ControlFlex native action (battle mode only) | `ControllEngine.attackKeyPressed(keyBindAttack, 1)` via invoker → tick tap/hold state machine | `EpicFightAttackBridge` + `AttackPressController` |

## Weapon Special Skill bridge

```java
boolean active = provider.isGameActionActive("epicfight:key.epicfight.weapon_special_skill");
if (!controller.beginTick(active, patch.isBattleMode())) return;
if (player.isSpectator()) { controller.onAttemptResult(true); return; }
SkillContainer skill = patch.getSkill(SkillCategories.WEAPON_SPECIAL_ATTACK);
if (skill == null || skill.getSkill() == null) { controller.onAttemptResult(true); return; }
pendingPackets.clear();
boolean executed = skill.sendExecuteRequest(patch, pendingPackets);
controller.onAttemptResult(executed);
if (executed) {
    for (Object packet : pendingPackets) EpicFightNetworkManager.sendToServer(packet);
    engine.lockHotkeys();
}
```

`WeaponSkillPressController`: rising edge in battle mode attempts immediately
and arms 8 retry ticks (EF `reserveCounter`); each failed attempt retries on the
next ticks; success resets the budget; `reset()` clears edge + budget when the
player/API/engine is unavailable. Tests use the same 9-attempt total (1 + 8).

## Battle-only attack bridge

`EpicFightAttackBridge.tick()` polls `cfx_compat_epicfight:attack`:

```java
boolean active = action.isActive();
if (!controller.beginTick(active, patch.isBattleMode())) return; // rising edge + battle mode only
if (player.isSpectator()) return;
((ControllEngineAttackInvoker) (Object) engine).cfx$attackKeyPressed(settings.keyBindAttack, 1);
```

- `AttackPressController.beginTick(active, battleMode)` returns true only on the
  rising edge in battle mode; holding the button while outside battle mode does
  not trigger on entering battle, release + repress is required.
- `ControllEngineAttackInvoker` is a `@Mixin(value = ControllEngine.class, remap = false)`
  interface with `@Invoker(value = "attackKeyPressed", remap = false)`.
- `EpicFightInputSupport.isHeldByControlFlex(keyBindAttack)` returns true for
  ControlFlex built-in `"attack"` **or** `cfx_compat_epicfight:attack`, so EF's
  `isKeyDown(keyBindAttack)` stays true while held (tap = basic/air attack on
  release, shared-key long hold = Weapon Special Skill).
- Only battle mode is driven; vanilla mining/attacks still use ControlFlex's
  built-in `attack` (do not bind both to one button).

## `ControllEngine.isKeyDown` Mixin

```java
@Mixin(value = ControllEngine.class, remap = false)
public abstract class ControllEngineMixin {
    @Inject(method = "isKeyDown", at = @At("HEAD"), cancellable = true, remap = false)
    private void cfx$keyDownFromControlFlex(KeyBinding key, CallbackInfoReturnable<Boolean> cir) {
        if (EpicFightInputSupport.isHeldByControlFlex(key)) cir.setReturnValue(true);
    }
}
```

`EpicFightInputSupport.isHeldByControlFlex` checks:
- `SPECIAL_SKILL_TOOLTIP` ↔ GUI action `epicfight:key.epicfight.show_tooltip`
  (or in-game action, or physical `key.isKeyDown()`);
- `gameSettings.keyBindAttack` ↔ built-in `"attack"` or
  `cfx_compat_epicfight:attack` (keeps EF's hold-Attack long-press path working);
- `gameSettings.keyBindSneak` ↔ `"sneak"` (dodge bound to sneak key path);
- `gameSettings.keyBindBack` ↔ `"move_backward"` (`shouldBlockMoving`).

Unmatched keys fall through to Epic Fight's original GLFW polling. Physical
mouse/keyboard leaves all ControlFlex actions inactive → unchanged behavior.

## Guard bridge

- `CfxEpicFightPlugin.onRegisterActions` registers
  `ActionRegistration.builder("cfx_compat_epicfight:guard")
  .nameKey("key.cfx_compat_epicfight.guard").layer(ActionLayer.IN_GAME).build()`.
- `EpicFightGuardBridge.tick()`: `useDown = gameSettings.keyBindUseItem.isKeyDown()`,
  `otherUseHolds = isGameActionActive("use")`, `canInject = player != null &&
  world != null && currentScreen == null`. `GuardUseInjection.tick` returns
  `PRESS` / `RELEASE` / `NONE`; bridge calls
  `gameSettings.keyBindUseItem.setPressed(step == PRESS)`. Releasing a key owned
  by the bridge is skipped while `otherUseHolds` is true.

## State bridge

`EpicFightStateBridge` is initialized in `onControlFlexReady` (API ≥ 0.9.2.5;
compiled against 0.9.3). Each tick: `player.getCapability(CAPABILITY_ENTITY)` →
cast `LocalPlayerPatch` → `isBattleMode()`; `BattleModeTracker.update` returns
true on first observation or change; `registry.setState("epicfight:battle_mode",
mode)`. `pushed` retries on later ticks if the registry was unavailable.

## Camera bridge

`CameraTurnDecision.decide(turningLocked, ridingJumpable)` returns
`ROTATE_CAMERA` only when `turningLocked && !ridingJumpable`; otherwise
`PASS_THROUGH` (16.6.5 has no target-lock `DROP`). In `ROTATE_CAMERA`:

```java
float effectivePitch = CameraTurnDecision.effectivePitch(pitch, mc.gameSettings.invertMouse);
renderEngine.setCameraRotation(effectivePitch, yaw);
```

(`setCameraRotation(pitchDelta, yawDelta)` matches EF `MixinMouseHelper`; it
scales by 0.15 internally.) In `PASS_THROUGH`, if
`renderEngine.isPlayerRotationLocked()` call `renderEngine.unlockRotation(player)`
then return false so ControlFlex's own turn applies.

## Build

| Item | Value |
|---|---|
| MC / Forge / Java | 1.16.5 / 36.2.42 / 8 |
| Mod version | `0.8.8` + `build_id=1` (dev artifact `0.8.8.1`, release omits build id) |
| Build plugin | UniMined 1.4.1, Gradle 8.8 wrapper (`org.gradle.java.home` JDK 21, toolchain Java 8) |
| Mappings | `mcp('snapshot', '20210309-1.16.5')`; `defaultRemapJar = true` (MCP → SRG) |
| Dependencies | `com.github.ControlFlexMC:control-flex-api:0.9.3`; `curse.maven:epicfight-405076:4867904`; JUnit 5.10.2 |
| Mixin | `cfx-compat-epicfight.mixins.json`, `JAVA_8`, `remap=false`; no annotation processor (UniMined injects the remap reference) |
| `mods.toml` | `loaderVersion="[36,)"`, Forge `[36,)`, controlflex `[0.9.1,)`, epicfight `[16.6,)` |
| `pack.mcmeta` | `pack_format: 6` |
| `tools/build-forge.sh` | env `MC_1_16_5_FORGE_PATH` deploys into `<instance>/mods`; `--release` drops build id and honors `RELEASE_DEPLOY_PATH` |

Java 8 constraints applied in source: manual SHA-1 hex (`HexFormat` is Java 17),
manual `InputStream` buffer loop (`readAllBytes` is Java 9+), no `var`/records.

## Tests

`./gradlew build` runs 39 tests:

- `AttackPressControllerTest` (4)
- `BattleModeTrackerTest` (4)
- `CameraTurnDecisionTest` (4)
- `CompatConfigInstallerTest` (9)
- `GuardUseInjectionTest` (10)
- `WeaponSkillPressControllerTest` (8)

All production glue that needs Minecraft/Epic Fight classes lives in the
untestable client classes; the pure state machines above are Minecraft-free.
