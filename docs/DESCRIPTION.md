# Control Flex x Epic Fight

ControlFlex bridge for Epic Fight 16.6.5 (Minecraft 1.16.5 / Forge 36).

- **All 16.6.5 actions bindable** — Switch Mode, Dodge, Weapon Special Skill, Skill Editor and the weapon special-skill tooltip.
- **Dedicated Guard action** — `cfx_compat_epicfight:guard` (on the Epic Fight card) guards with any button, independent of Use.
- **Battle Attack action** — `cfx_compat_epicfight:attack` (Epic Fight card, battle mode only) drives Epic Fight's native attack state machine: tap for basic attack, hold for the shared-button special skill.
- **Reliable Weapon Special Skill** — Isolated from the shared left-click event; press/retry and packet sending handled by the bridge. Holding Attack still triggers the shared-key skill.
- **Battle mode & camera support** — Pushes `epicfight:battle_mode` to ControlFlex; turning-locked and camera-lock behavior matches Epic Fight.
- **Plug and play** — Bundled `epicfight.json` auto-installed into `config/controlflex/compat/mods/`.

## Requirements

- Minecraft 1.16.5, Forge ≥ 36
- ControlFlex ≥ 0.9.1
- Epic Fight ≥ 16.6 (built against 16.6.5)

## Binding tips

- **Weapon Special Skill** — bind any gamepad button (HOLD recommended). Holding Attack in battle mode also triggers it while the skill keeps its default shared button.
- **Guard** — bind `cfx_compat_epicfight:guard` and hold; requires a guard-capable weapon and no stun.
- **Attack** — bind `cfx_compat_epicfight:attack` (HOLD) for battle mode; keep ControlFlex's built-in Attack for mining mode. Do not bind both attack actions to the same button.
- **Show tooltip** — screen-layer action; hold while in the inventory to show the weapon tooltip.
