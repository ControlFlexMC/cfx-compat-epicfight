# Control Flex × Epic Fight

A compatibility bridge that brings controller support to Epic Fight 1.18.2 through ControlFlex.

---

## What This Does

Epic Fight 1.18.2 (18.5.26) has no controller-mod API: `ControllEngine` reads Forge `InputEvent.Key` / `InputEvent.MouseButton` and `KeyMapping.isDown()` / `consumeClick()`, while movement comes from vanilla `LocalPlayer.input`. This bridge ships a compat config tuned for the 18.5.26 key set (enabling both the `keyMapping` and `eventBus` ControlFlex channels), pushes Epic Fight's battle mode to ControlFlex as player state, and forwards ControlFlex's camera turn to Epic Fight's render camera when an action locks turning or a target is locked.

**The result:** Epic Fight combat actions, movement, skills and camera lock work with a gamepad through ControlFlex.

---

## Features

- **All Epic Fight 1.18.2 actions mappable to controller** — Attack, Dodge, Switch Mode, Weapon Innate Skill, Mobility Skill, Lock On, Skill Editor and the weapon-innate-skill tooltip.
- **Dedicated Guard action** — `cfx_compat_epicfight:guard` (a ControlFlex-native action under the Epic Fight card) guards with any gamepad button, independently of the Use button; Epic Fight 1.18.2 has no usable `key.epicfight.guard` binding.
- **Battle mode state sync** — pushes `epicfight:battle_mode` to ControlFlex so `playerState` conditions in compat configs (e.g. suppressing actions while wielding a weapon in battle mode) work.
- **Camera turn takeover** — turning-locked actions rotate Epic Fight's render camera; target lock keeps the camera on the target, matching Epic Fight's own mouse handling.
- **Plug-and-play compat config** — SHA-1-aligned into `config/controlflex/compat/mods/` on every launch; leftover `epicfight_keys.json` is cleaned up.
- **Graceful fallback** — if ControlFlex is unavailable or the player/patch is missing, nothing is pushed or consumed and Epic Fight behaves as before.

---

## Dependencies (Required)

| Mod | Version |
|-----|---------|
| Minecraft | 1.18.2 (Forge ≥ 40) |
| [ControlFlex](https://www.curseforge.com/minecraft/mc-mods/controlflex) | ≥ 0.9.1 |
| [Epic Fight](https://www.curseforge.com/minecraft/mc-mods/epic-fight-mod) | ≥ 18.5 (built against 18.5.26) |

---

## Compatibility

- Client-side only; works in singleplayer and multiplayer.
- A small Mixin on Epic Fight's `ControllEngine` fixes Weapon Innate Skill's default shared-key/wiped-state hold detection for gamepad; physical mouse/keyboard is untouched.

---

## How It Works

```
Gamepad → ControlFlex (action binding + DualInput movement)
                ↓
         compat epicfight.json (keyMapping + eventBus + screenKeys)
                ↓
         Epic Fight 18.5.26 (ControllEngine: attacks, dodge, skills, lock-on)
                ↕
         cfx-compat-epicfight (battle_mode state push + camera look consumer)
```

---

## Notes

- This mod is **client-side only** — it does not need to be installed on servers.
- Make sure ControlFlex detects your controller before entering a world.
- Weapon Innate Skill is routed through the `keyMapping` channel only and driven by the bridge on the press edge (no left-mouse Forge event broadcast, so it no longer races with Attack or other mods). The skill still needs Weapon Innate Energy from basic-attack hits in battle mode (ignored in creative).
- Bind Mobility Skill to the **same button as Jump**: tap to jump, hold to use the mobility skill.
- Guard: bind `cfx_compat_epicfight:guard` (Epic Fight card → global action lists) to any gamepad button in HOLD or TOGGLE mode. While active, the bridge holds vanilla Use, so Epic Fight's normal `GuardSkill` path runs — hold a guard-capable weapon (sword / greatsword / tachi / longsword / axe …) and be in a valid action state.
