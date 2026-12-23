# 技术实现 — MC 1.16.5 / Epic Fight 16.6.5

## 源码布局

| 文件 | 职责 |
|---|---|
| `CfxEpicFightMod` | `@Mod` 客户端入口；注册 Forge 事件总线；`ClientTickEvent.Phase.END` 调用各桥接层 tick。 |
| `CfxEpicFightPlugin` | `IControlFlexPlugin`：按 SHA-1 门控安装 `epicfight.json`、删除遗留 `epicfight_keys.json`、注册 `cfx_compat_epicfight:guard`、提供相机消费者、初始化状态桥。 |
| `EpicFightAccess` | 从 `EpicFightCapabilities.CAPABILITY_ENTITY` 取 `LocalPlayerPatch`。 |
| `EpicFightInputSupport` | 将 EF 按键映射到 ControlFlex 动作，供 `isKeyDown` 钩子使用。 |
| `EpicFightWeaponSkillBridge` | 由 ControlFlex 动作驱动 `WEAPON_SPECIAL_ATTACK`。 |
| `WeaponSkillPressController` | 纯按下沿 + 8 tick 重试状态机。 |
| `EpicFightGuardBridge` + `GuardUseInjection` | 原生格挡动作 → 按住原版使用键。 |
| `EpicFightAttackBridge` + `AttackPressController` | 原生仅战斗模式攻击动作 → `attackKeyPressed` Invoker。 |
| `EpicFightStateBridge` + `BattleModeTracker` | 轮询并去重 `epicfight:battle_mode`。 |
| `EpicFightCameraBridge` + `CameraTurnDecision` | `ICameraLookConsumer` 复刻 EF 16.6.5 `MixinMouseHelper`。 |
| `CompatConfigInstaller` | 纯 SHA-1 比较 + 遗留文件删除（Java 8 兼容的十六进制实现）。 |
| `mixin/ControllEngineMixin` | `isKeyDown(KeyBinding)` 的 HEAD 钩子。 |
| `mixin/ControllEngineAttackInvoker` | 供原版攻击动作调用的 `@Invoker("attackKeyPressed")` 接口。 |

## compat 配置

`src/main/resources/assets/cfx_compat_epicfight/compat/epicfight.json`（安装到 `config/controlflex/compat/mods/epicfight.json`）：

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

- `switch_mode` / `dodge` 在 EF 16.6.5 是事件驱动（`ControllEngine` 只响应 `InputEvent.KeyInputEvent` / `MouseInputEvent`），需要 `eventBus` + `keyMapping`。
- `skill_gui` 在 `ControllEngine.tick()` 中通过 `KeyBinding.isPressed()` 轮询；ControlFlex 的 `keyMapping` 通道会写入按键状态并累加 pressTime。
- `weapon_special_skill` 只保留 `keyMapping`；桥接层直接轮询动作状态，不广播 Forge 左键事件。
- `show_tooltip` 属 GUI 动作；Mixin 读取 ControlFlex GUI 动作状态（`isGuiActionActive`），并以物理 `isKeyDown()` 兜底。
- `cfxActions` 让原生格挡动作归属到 Epic Fight 卡片。

## 派发路径

| 动作 | 通道 | EF 路径 | 桥接层 |
|---|---|---|---|
| `key.epicfight.switch_mode` | `keyMapping`、`eventBus` | `keyboardEvent` → `switchModeKeyPressed`（action 1）→ `toggleMode()` | — |
| `key.epicfight.dodge` | `keyMapping`、`eventBus` | `dodgeKeyPressed`（action 1，战斗模式）→ `DODGE` / `KNOCKDOWN_WAKEUP` `sendExecuteRequest` | — |
| `key.epicfight.weapon_special_skill` | `keyMapping` | 独立键处理只对非共享键排序；默认与攻击共享 | `EpicFightWeaponSkillBridge` |
| `key.epicfight.skill_gui` | `keyMapping` | `tick()` → `SKILL_EDIT.isPressed()` → `SkillEditScreen` | — |
| `key.epicfight.show_tooltip` | `screenKeys`、`keyMapping` | `RenderEngine$Events.itemTooltip` → `isKeyDown` | `ControllEngineMixin` |
| `cfx_compat_epicfight:guard` | ControlFlex 原生动作 | `handleKeybinds → startUseItem → RightClickItem → GuardSkill` | `EpicFightGuardBridge` |
| `cfx_compat_epicfight:attack` | ControlFlex 原生动作（仅战斗模式） | 经 Invoker 调 `ControllEngine.attackKeyPressed(keyBindAttack, 1)` → tick 内点按/长按状态机 | `EpicFightAttackBridge` + `AttackPressController` |

## 武器特殊技能桥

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

`WeaponSkillPressController`：战斗模式上升沿立即尝试并预置 8 tick 重试预算（对应 EF `reserveCounter`）；失败后每 tick 重试；成功清零；玩家/API/引擎不可用时 `reset()`。单测按总尝试次数 1 + 8 = 9 覆盖。

## 仅战斗模式攻击桥

`EpicFightAttackBridge.tick()` 轮询 `cfx_compat_epicfight:attack`：

```java
boolean active = action.isActive();
if (!controller.beginTick(active, patch.isBattleMode())) return; // 仅战斗模式上升沿
if (player.isSpectator()) return;
((ControllEngineAttackInvoker) (Object) engine).cfx$attackKeyPressed(settings.keyBindAttack, 1);
```

- `AttackPressController.beginTick(active, battleMode)` 只在战斗模式的上升沿返回 true；非战斗模式按住不松、进入战斗不会触发，必须松开再按。
- `ControllEngineAttackInvoker` 为 `@Mixin(value = ControllEngine.class, remap = false)` 接口，方法标注 `@Invoker(value = "attackKeyPressed", remap = false)`。
- `EpicFightInputSupport.isHeldByControlFlex(keyBindAttack)` 同时接受 ControlFlex 内建 `"attack"` 与 `cfx_compat_epicfight:attack`，所以按住期间 EF 的 `isKeyDown(keyBindAttack)` 为 true（点按松手 → 普通/空中攻击；共享键长按 → 武器特殊技能）。
- 只驱动战斗模式；挖矿与原版攻击继续使用 ControlFlex 内建 `attack`（不要把两者绑在同一键上）。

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

`EpicFightInputSupport.isHeldByControlFlex` 的映射：

- `SPECIAL_SKILL_TOOLTIP` ↔ GUI 动作 `epicfight:key.epicfight.show_tooltip`（或游戏内动作，或物理 `key.isKeyDown()`）；
- `gameSettings.keyBindAttack` ↔ 内建 `"attack"` 或 `cfx_compat_epicfight:attack`（让手柄按住攻击也能走 EF 原生的长按触发共享键特殊技能路径）；
- `gameSettings.keyBindSneak` ↔ `"sneak"`（闪避绑定到潜行键时的判断）；
- `gameSettings.keyBindBack` ↔ `"move_backward"`（`shouldBlockMoving`）。

未命中的按键放行给 EF 原生 GLFW 轮询；物理键鼠不会激活任何 ControlFlex 动作，行为不变。

## 格挡桥

- `CfxEpicFightPlugin.onRegisterActions` 注册 `ActionRegistration.builder("cfx_compat_epicfight:guard").nameKey("key.cfx_compat_epicfight.guard").layer(ActionLayer.IN_GAME).build()`。
- `EpicFightGuardBridge.tick()`：`useDown = gameSettings.keyBindUseItem.isKeyDown()`、`otherUseHolds = isGameActionActive("use")`、`canInject = player != null && world != null && currentScreen == null`。`GuardUseInjection.tick` 返回 `PRESS` / `RELEASE` / `NONE`，桥接层调用 `gameSettings.keyBindUseItem.setPressed(step == PRESS)`；当 `otherUseHolds` 为真时不释放自己持有的键。

## 状态桥

`EpicFightStateBridge` 在 `onControlFlexReady` 初始化（要求 API ≥ 0.9.2.5，编译针对 0.9.3）。每 tick：`player.getCapability(CAPABILITY_ENTITY)` → 转 `LocalPlayerPatch` → `isBattleMode()`；`BattleModeTracker.update` 在首次或变化时返回 true；`registry.setState("epicfight:battle_mode", mode)`；若注册表暂不可用，`pushed` 在后续 tick 重试。

## 相机桥

`CameraTurnDecision.decide(turningLocked, ridingJumpable)` 仅在 `turningLocked && !ridingJumpable` 时返回 `ROTATE_CAMERA`，否则 `PASS_THROUGH`（16.6.5 无锁敌，故无 `DROP`）。`ROTATE_CAMERA` 时：

```java
float effectivePitch = CameraTurnDecision.effectivePitch(pitch, mc.gameSettings.invertMouse);
renderEngine.setCameraRotation(effectivePitch, yaw);
```

（`setCameraRotation(pitchDelta, yawDelta)` 对应 EF `MixinMouseHelper`，内部乘 0.15。）`PASS_THROUGH` 时若 `renderEngine.isPlayerRotationLocked()` 则调用 `renderEngine.unlockRotation(player)` 后返回 false，交由 ControlFlex 写入玩家转向。

## 构建

| 项 | 值 |
|---|---|
| MC / Forge / Java | 1.16.5 / 36.2.42 / 8 |
| 模组版本 | `0.8.8` + `build_id=1`（dev 产物 `0.8.8.1`，release 省略 build id） |
| 构建插件 | UniMined 1.4.1，Gradle 8.8 wrapper（`org.gradle.java.home` 为 JDK 21，工具链 Java 8） |
| 映射 | `mcp('snapshot', '20210309-1.16.5')`；`defaultRemapJar = true`（MCP → SRG） |
| 依赖 | `com.github.ControlFlexMC:control-flex-api:0.9.3`；`curse.maven:epicfight-405076:4867904`；JUnit 5.10.2 |
| Mixin | `cfx-compat-epicfight.mixins.json`，`JAVA_8`，`remap=false`；无注解处理器（UniMined 注入 remap 引用） |
| `mods.toml` | `loaderVersion="[36,)"`，Forge `[36,)`，controlflex `[0.9.1,)`，epicfight `[16.6,)` |
| `pack.mcmeta` | `pack_format: 6` |
| `tools/build-forge.sh` | 环境变量 `MC_1_16_5_FORGE_PATH` 部署到 `<instance>/mods`；`--release` 省略 build id 并使用 `RELEASE_DEPLOY_PATH` |

Java 8 约束：手动实现 SHA-1 十六进制（`HexFormat` 是 Java 17 才有）、手工 `InputStream` 缓冲循环（`readAllBytes` 是 Java 9+）、不使用 `var`/record。

## 测试

`./gradlew build` 运行 39 个单测：

- `AttackPressControllerTest`（4）
- `BattleModeTrackerTest`（4）
- `CameraTurnDecisionTest`（4）
- `CompatConfigInstallerTest`（9）
- `GuardUseInjectionTest`（10）
- `WeaponSkillPressControllerTest`（8）

依赖 Minecraft/Epic Fight 类的胶水逻辑留在客户端类中；纯状态机与纯判定均有单测。
