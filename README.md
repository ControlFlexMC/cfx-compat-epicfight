# cfx-compat-epicfight

ControlFlex ↔ Epic Fight 1.16.5 bridge — routes ControlFlex gamepad bindings to Epic Fight 16.6.5, keeps Epic Fight's battle mode in ControlFlex player states and mirrors Epic Fight's mouse-to-camera redirect.

[中文](README_ZH.md)

## Why this mod?

Epic Fight 16.6.5 has no controller-mod SPI. Its `ControllEngine` listens to Forge `InputEvent.KeyInputEvent` / `InputEvent.MouseInputEvent` and reads key state through `ControllEngine.isKeyDown(KeyBinding)` — which polls GLFW directly — while movement reads vanilla `player.input`. ControlFlex's built-in `epicfight.json` is written for the 20.x key set, so on 16.6.5 the battle keys and tooltip do not work with a gamepad.

**A pure compat JSON still leaves three gaps:**

- **Weapon Special Skill** (`key.epicfight.weapon_special_skill`) defaults to the same mouse button 0 as Attack; Epic Fight's `SpecialAttackKeyMapping` ignores that shared input in the Forge event path and its dedicated-key branch is never reached. The bridge polls the ControlFlex action and issues the execution request itself.
- **Raw-GLFW key state**: `ControllEngine.isKeyDown` ignores `KeyBinding.isKeyDown()`, so synthetic gamepad presses are invisible for Attack hold, sneak-dodge and the weapon-special-skill tooltip. A one-method Mixin makes it return true while the matching ControlFlex action is active.
- **Battle mode and camera**: battle/mining mode is internal `PlayerPatch` state (`epicfight:battle_mode` for ControlFlex `playerState` conditions), and turning-locked actions hand the mouse turn to the render camera (`MixinMouseHelper` → `RenderEngine.setCameraRotation`). The bridge pushes the state every tick on change and registers an `ICameraLookConsumer` mirroring that redirect.

## What it does

| Feature | How |
|---|---|
| **Epic Fight keys on gamepad** | Deploys `epicfight.json` into `config/controlflex/compat/mods/` (full override of the 20.x built-in config) with the 16.6.5 key set, per-key channels and two tips. |
| **Weapon Special Skill** | `weapon_special_skill` uses `keyMapping` only (no shared left-click Forge event). A bridge polls the ControlFlex action, calls `SkillContainer.sendExecuteRequest(patch, packets)` on the press edge, retries within Epic Fight's `reserveCounter` budget (8 ticks), sends queued packets and locks hotkeys. |
| **Dedicated Guard action** | `cfx_compat_epicfight:guard` (listed on the Epic Fight card via `cfxActions`) holds vanilla `keyBindUseItem` while active so `startUseItem → RightClickItem → GuardSkill` runs; independent of the Use button. |
| **Battle-only Attack action** | `cfx_compat_epicfight:attack` (Epic Fight card, battle mode only) invokes Epic Fight's native `ControllEngine.attackKeyPressed` on the press edge through a Mixin invoker; while held, the `isKeyDown` mixin reports the attack key held, so tap = basic/air attack on release and long hold on the shared button = Weapon Special Skill. No Forge left-click event is broadcast. |
| **Battle mode state** | Polls `LocalPlayerPatch.isBattleMode()` once per client tick and pushes `epicfight:battle_mode` to ControlFlex when it changes. |
| **Camera support** | `ICameraLookConsumer`: turning-locked (and not riding a jumpable mount) → `RenderEngine.setCameraRotation(pitch, yaw)`; otherwise unlocks EF's render camera if locked and lets ControlFlex turn the player. |
| **Tooltip** | `key.epicfight.show_tooltip` in `screenKeys`; the `isKeyDown` mixin reports it while ControlFlex's GUI action is active. |

## Requirements

- **Minecraft** 1.16.5, **Forge** ≥ 36 (built with ForgeGradle-free UniMined 1.4.1 against 36.2.42)
- **ControlFlex** ≥ 0.9.1 (compiled against public API 0.9.3, Java 8 bytecode)
- **Epic Fight** ≥ 16.6 (built against 16.6.5)

## Install

Drop the mod JAR into `mods/` next to ControlFlex and Epic Fight. Every launch SHA-1-aligns the bundled `epicfight.json` into `config/controlflex/compat/mods/` (hand edits there are overwritten; put local overrides in `compat/user/`). A leftover `epicfight_keys.json` is deleted.

## Binding notes

- **Switch Mode / Dodge / Weapon Special Skill** — bind any gamepad button (default channels: `keyMapping` + `eventBus`; Weapon Special Skill uses `keyMapping` + bridge).
- **Weapon Special Skill**: bind any gamepad button (HOLD recommended). In battle mode, holding Attack also triggers it while the skill keeps its default shared button; the bridge handles the dedicated button independently.
- **Skill Editor** (`key.epicfight.skill_gui`): `keyMapping` only; Epic Fight polls it via `consumeClick`.
- **Guard (`cfx_compat_epicfight:guard`)**: bind any gamepad button (HOLD, or TOGGLE to keep it). Needs a weapon with guard capability (sword, greatsword, katana, longsword, axe, …) and no stun.
- **Attack (`cfx_compat_epicfight:attack`)**: battle mode only. Bind a gamepad button (HOLD recommended) — tap does a basic/air attack on release, holding on the shared default button triggers Weapon Special Skill. Do not bind it to the same button as ControlFlex's built-in `attack`; use the built-in `attack` for mining mode and vanilla attacks.
- **Show tooltip** (`key.epicfight.show_tooltip`): screen-layer action; shows the weapon special-skill tooltip while held in the inventory.
- Epic Fight 16.6.5 has no `mover_skill`, `lock_on` or `weapon_innate_skill` key bindings, so they are not listed.
- No guide HUD entries: ControlFlex 0.9.x ignores `guides/mods/`.

## Docs

| Doc | Content |
|---|---|
| [Design](docs/en/design.md) | Architecture, channel model, component responsibilities |
| [Implementation](docs/en/implementation.md) | Compat JSON details, bridges, Mixin and build |

## License

[MIT](LICENSE)
