# cfx-compat-epicfight

ControlFlex ↔ Epic Fight 1.19.2 bridge mod — routes ControlFlex gamepad bindings into Epic Fight 19.5.26 via ControlFlex's compat channels, syncs Epic Fight's battle mode as player state, and mirrors Epic Fight's mouse-to-camera redirect.

[中文文档](README_ZH.md)

## Why This Mod?

Epic Fight 1.19.2 (19.5.26) has no controller-mod SPI. Its `ControllEngine` reacts to Forge `InputEvent.Key` / `InputEvent.MouseButton` and reads `KeyMapping.isDown()` / `consumeClick()`; movement comes from vanilla `LocalPlayer.input`. ControlFlex 1.19.2 can feed both, but its bundled `default/epicfight.json` is still written for Epic Fight 20.x (wrong keys, `keyMapping`-only channel), so combat bindings do not fire without a tuned compat config.

**JSON alone still leaves two gaps:**

- Epic Fight's battle/mining mode is internal state — ControlFlex's `playerState` conditions (`epicfight:battle_mode`) need a bridge to push it.
- Epic Fight diverts the vanilla mouse turn to its render camera while an action locks turning (`MixinMouseHandler` → `RenderEngine.rotateCameraByMouseInput`) and drops it while target-locked. ControlFlex's direct/smooth-direct camera writes bypass that, so the bridge registers an `ICameraLookConsumer` mirroring the same decision.

## What This Mod Does

| Feature | How |
|---------|-----|
| **Controllers for Epic Fight keys** | Ships `epicfight.json` into `config/controlflex/compat/mods/` (overrides the 20.x default) with the 19.5.26 key set and `keyMapping + eventBus` channels. |
| **Battle mode state sync** | Polls `LocalPlayerPatch.isBattleMode()` once per client tick and pushes `epicfight:battle_mode` to ControlFlex (pushed only on change). |
| **Camera turn takeover** | Implements `ICameraLookConsumer`: turning-locked actions rotate Epic Fight's render camera; target-lock drops the turn; otherwise ControlFlex's normal player rotation applies. |

## How It Works

```
Controller hardware
  → ControlFlex (raw input + action binding, built-in DualInput movement)
    → compat epicfight.json (keyMapping + eventBus channels + screenKeys)
      → Epic Fight 19.5.26 (ControllEngine, combat, movement, skills)
        ↕ battle_mode player state / camera look consumer
      → cfx-compat-epicfight
```

No Mixin is used on 1.19.2.

## Requirements

- **Minecraft** 1.19.2, **Forge** ≥ 43
- **ControlFlex** ≥ 0.9.1 (compiled against public API 0.9.3)
- **Epic Fight** ≥ 19.5 (built against 19.5.26)

## Install

Drop the mod JAR into `mods/` next to ControlFlex and Epic Fight. On every launch the bundled `epicfight.json` is SHA-1-aligned into `config/controlflex/compat/mods/` (hand edits there are overwritten; copy it to `compat/user/` for a local override). Leftover `epicfight_keys.json` in `compat/mods/` is deleted.

## Binding Tips

- **Mover Skill** (`key.epicfight.mover_skill`, default Space): bind it to the **same gamepad button as Jump** — tap to jump, hold to trigger the mobility skill.
- **Weapon Innate Skill** (`key.epicfight.weapon_innate_skill`): defaults to the left mouse button, the same physical key as Attack. Bind it to the same button as Attack with HOLD mode, or rebind that key in Epic Fight's controls screen to fire it separately.
- **Skill Editor** (`key.epicfight.skill_gui`) is exposed in-game; **Config** is hidden (`ignoreKeys`).
- No guide HUD list is shipped: ControlFlex 0.9.x ignores `config/controlflex/guides/mods/` and uses the new `guideHud` format.

## Documentation

| Document | Content |
|----------|---------|
| [Design](docs/en/design.md) | Architecture, channel model, component roles |
| [Implementation](docs/en/implementation.md) | Compat JSON details, state bridge, camera bridge, build |

## License

[MIT](LICENSE)
