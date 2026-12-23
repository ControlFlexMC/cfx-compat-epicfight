# 方案设计 — MC 1.16.5 / Epic Fight 16.6.5

## 背景

- MC 1.16.5，Forge 36.2.42，Java 8 运行环境
- Epic Fight 16.6.5（MCP 类名的 `esmanifest` 发布 jar，按键为 `key.epicfight.*`）
- ControlFlex 0.9.1，API 0.9.3（Java 8 字节码）

Epic Fight 16.6.5 没有 controller SPI。`ControllEngine` 订阅 Forge `InputEvent.KeyInputEvent` / `InputEvent.MouseInputEvent`，经 `KeyBindingMap`（`keyFunctions`）分派处理函数，并用它自己的 `isKeyDown(KeyBinding)` 判断按住状态 —— 该方法直接调用 `GLFW.glfwGetKey` / `glfwGetMouseButton`，完全不看 `KeyBinding.isKeyDown()`。

## 数据流

```
手柄
  → ControlFlex 0.9.1（MC 1.16.5）
     ├─ inGameKeys（keyMapping + eventBus）──→ Epic Fight ControllEngine
     │                                           switch_mode / dodge / attack / sneak
     ├─ weapon_special_skill（仅 keyMapping）
     │      → EpicFightWeaponSkillBridge → SkillContainer.sendExecuteRequest
     │        + EpicFightNetworkManager.sendToServer + lockHotkeys
     ├─ skill_gui（仅 keyMapping）
     │      → ControllEngine.tick → SKILL_EDIT.isPressed()
     ├─ screenKeys show_tooltip → EpicFightInputSupport
     │      → ControllEngineMixin.isKeyDown（HEAD，激活时返回 true）
     ├─ cfx_compat_epicfight:attack（仅战斗模式）
     │      → EpicFightAttackBridge → ControllEngineAttackInvoker
     │        （上升沿调 attackKeyPressed；按住状态经 isKeyDown Mixin）
     ├─ 原版输入（DualInput）───────────────→ 攻击 / 移动 / 使用
     └─ ICameraLookConsumer
            → EpicFightCameraBridge → CameraTurnDecision
                 ├─ ROTATE_CAMERA → RenderEngine.setCameraRotation(pitch, yaw)
                 └─ PASS_THROUGH  → 若相机已锁则 RenderEngine.unlockRotation(player)；
                                    ControlFlex 写入玩家转向

CfxEpicFightMod（ClientTickEvent.END）
  → EpicFightStateBridge → BattleModeTracker → IPlayerStateRegistry("epicfight:battle_mode")
  → EpicFightWeaponSkillBridge
  → EpicFightGuardBridge → GuardUseInjection → GameSettings.keyBindUseItem.setPressed
```

## Epic Fight 16.6.5 输入模型

| 按键（语言键） | EF 对象 | EF 的读取方式 | compat 通道 | 桥接层处理 |
|---|---|---|---|---|
| `key.epicfight.switch_mode` | `EpicFightKeyMappings.SWITCH_MODE`（R） | `InputEvent` → `switchModeKeyPressed`，action == 1 → `toggleMode()` | `keyMapping` + `eventBus` | 无 |
| `key.epicfight.dodge` | `EpicFightKeyMappings.DODGE`（LEFT_ALT） | `InputEvent` → `dodgeKeyPressed`（action == 1，战斗模式） | `keyMapping` + `eventBus` | 无 |
| `key.epicfight.weapon_special_skill` | `EpicFightKeyMappings.SPECIAL_SKILL`（`SpecialAttackKeyMapping`，默认 MOUSE 0） | 仅当该键不与攻击共享时走独立键事件路径；默认共享时靠按住攻击的长按 tick 路径 | 仅 `keyMapping` | `EpicFightWeaponSkillBridge`（轮询 + `sendExecuteRequest` + reserve 重试 + 发包） |
| `key.epicfight.skill_gui` | `EpicFightKeyMappings.SKILL_EDIT`（K） | `ControllEngine.tick()` 轮询 `SKILL_EDIT.isPressed()`（基于 pressTime） | 仅 `keyMapping` | 无 |
| `key.epicfight.show_tooltip` | `EpicFightKeyMappings.SPECIAL_SKILL_TOOLTIP`（P） | `RenderEngine.Events.itemTooltip` → `controllEngine.isKeyDown(SPECIAL_SKILL_TOOLTIP)` | `screenKeys` + `keyMapping` | `ControllEngineMixin.isKeyDown` 检查 ControlFlex GUI 动作 |
| 原版攻击 / 潜行 / 后退 | `GameSettings.keyBindAttack` / `keyBindSneak` / `keyBindBack` | `ControllEngine.tick` / `dodgeKeyPressed` / `LocalPlayerPatch.shouldBlockMoving` 经 `isKeyDown` | ControlFlex 内建动作 | `ControllEngineMixin.isKeyDown` 映射 `attack` / `sneak` / `move_backward` |

Epic Fight 16.6.5 没有 `guard`、`weapon_innate_skill`、`mover_skill`、`lock_on` 键位；其 `EpicFightKeyMappings` 只注册了上表 5 个键。

### 武器特殊技能隔离

- 默认绑定为 `SpecialAttackKeyMapping` 的 `MOUSE 0`，与攻击同键；`SpecialAttackKeyMapping.isActiveAndMatches` 会拒绝该共享输入，而手柄也不会产生 Forge 按键事件。
- compat JSON 给 `key.epicfight.weapon_special_skill` 单独设为 `keyMapping` 通道，不广播共享左键 Forge 事件（避免误触攻击或其它监听左键的模组）。
- `EpicFightWeaponSkillBridge` 每客户端 tick 轮询动作状态，战斗模式下检测到上升沿时对 `SkillCategories.WEAPON_SPECIAL_ATTACK` 调用 `SkillContainer.sendExecuteRequest(LocalPlayerPatch, Set)`；成功后用 `EpicFightNetworkManager.sendToServer` 发送排队的数据包并调用 `ControllEngine.lockHotkeys()`，与 EF 独立键处理一致。
- `WeaponSkillPressController` 复刻 EF 的 `reserveCounter` 预算（8 tick）。

### 仅战斗模式的攻击动作

`cfx_compat_epicfight:attack` 与 `guard` 一起注册（`ActionLayer.IN_GAME`、无默认绑定），并列入 `cfxActions`；`lang/{en_us,zh_cn}.json` 提供 `key.cfx_compat_epicfight.attack`。

EF 16.6.5 的战斗攻击不读 `keyBindAttack.isDown()`：`ControllEngine.attackKeyPressed(KeyBinding, int)`（由 Forge 输入事件触发）置 `mouseLeftPressToggle`，随后 `tick()` 在松开时出 `BASIC_ATTACK` / `AIR_ATTACK`，或共享键长按后出 `WEAPON_SPECIAL_ATTACK`。

- `EpicFightAttackBridge` 轮询动作；`AttackPressController` 只在战斗模式的上升沿返回触发。非战斗模式按住不松、进入战斗不会触发，必须松开再按。
- 上升沿通过 `ControllEngineAttackInvoker`（`@Mixin(value = ControllEngine.class, remap = false)` + `@Invoker(value = "attackKeyPressed", remap = false)`）调用私有 `attackKeyPressed(keyBindAttack, 1)`，完整复用点按/长按/共享键状态机，且不向 Forge 总线广播鼠标事件。
- `EpicFightInputSupport.isHeldByControlFlex(keyBindAttack)` 同时接受该动作，按住期间 `ControllEngine.isKeyDown(keyBindAttack)` 保持 true。
- 挖矿模式与原版攻击仍走 ControlFlex 内建 `attack`；不要把两个攻击动作绑在同一个手柄键上。

### 原始 GLFW 的 `isKeyDown` Mixin

`ControllEngineMixin`（`@Mixin(value = ControllEngine.class, remap = false)`）在 `isKeyDown(KeyBinding)` 的 `HEAD` 注入：当 `EpicFightInputSupport.isHeldByControlFlex(key)` 命中 ControlFlex 动作时返回 `true`；物理键鼠（ControlFlex 动作未激活）全部放行到 EF 原生 GLFW 轮询。

### 战斗模式状态

`EpicFightStateBridge` 通过 `EpicFightCapabilities.CAPABILITY_ENTITY` 取本地 `LocalPlayerPatch`，每 tick 读取 `isBattleMode()`，仅在变化时推送 `epicfight:battle_mode`（首次必推）。`BattleModeTracker` 为纯逻辑并有单测。

### 格挡动作

`CfxEpicFightPlugin.onRegisterActions` 注册 ControlFlex 原生动作 `cfx_compat_epicfight:guard`（`ActionLayer.IN_GAME`，无默认绑定）。compat JSON 的 `cfxActions` 把它列到 Epic Fight 卡片，`lang/{en_us,zh_cn}.json` 提供 `key.cfx_compat_epicfight.guard`。

动作激活且无界面时，`EpicFightGuardBridge` 按住原版 `gameSettings.keyBindUseItem`（`setPressed`），使 `handleKeybinds → startUseItem → RightClickItem → GuardSkill` 整条链运行。`GuardUseInjection` 保证不抢占也不误清 ControlFlex 内置 Use 动作按住的键，并在打开界面或格挡动作结束时立即释放。

### 相机桥

Epic Fight 16.6.5 的 `MixinMouseHelper` 这样重定向鼠标转向：

```
if (turningLocked && !player.isRidingHorse()) renderEngine.setCameraRotation(pitch * invertSign, yaw);
else { if (renderEngine.isPlayerRotationLocked()) renderEngine.unlockRotation(player); player.turn(yaw, pitch * invertSign); }
```

`CameraTurnDecision` 复刻该分支顺序（16.6.5 没有锁敌，故无 `DROP`）。`EpicFightCameraBridge` 作为插件 `ICameraLookConsumer`：`ROTATE_CAMERA` 时对 pitch 应用 `gameSettings.invertMouse` 并调用 `RenderEngine.setCameraRotation`（内部再乘 0.15）；`PASS_THROUGH` 时若 EF 相机已锁则解锁并返回 `false`，由 ControlFlex 转动玩家。

## 构建与运行

| 项 | 值 |
|---|---|
| 加载器 / API | Forge 36.2.42 / Java 8 工具链 |
| 构建插件 | UniMined `xyz.wagyourtail.unimined` 1.4.1（Gradle 8.8） |
| 编译映射 | `mcp('snapshot', '20210309-1.16.5')` —— EF 16.6.5 用 MCP 类名引用 MC（`KeyBinding`、`GameSettings`、`ClientPlayerEntity` 等），同命名空间才能直接调用其签名 |
| 生产重映射 | `defaultRemapJar = true` —— MCP → SRG |
| Epic Fight 依赖 | Curse Maven `curse.maven:epicfight-405076:4867904`（`compileOnly`） |
| ControlFlex API | `com.github.ControlFlexMC:control-flex-api:0.9.3`（Java 8 字节码） |
| Mixin | `cfx-compat-epicfight.mixins.json`（`ControllEngineMixin`、`ControllEngineAttackInvoker`），`compatibilityLevel: JAVA_8`，`remap = false`；无需注解处理器/refmap |
| 产物 | `cfx-compat-epicfight-0.8.8.1-mc1.16.5-forge.jar`（release 省略 build id） |

## 已知限制

- Epic Fight 16.6.5 没有 `mover_skill`、`lock_on`、`weapon_innate_skill` 或 guard 键位；只暴露 16.6.5 的 5 个按键与原生格挡动作。
- 不提供指南 HUD 条目：ControlFlex 0.9.x 忽略 `guides/mods/`。
- 武器特殊技能 tooltip 只在界面打开且按住 `show_tooltip` GUI 动作时触发。
- `cfx_compat_epicfight:attack` 有意仅在战斗模式生效；挖矿模式需使用 ControlFlex 内建 `attack`。
- compat JSON 以打包资源为准；单测仅覆盖纯逻辑状态机。
