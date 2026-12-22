# 方案设计

## 问题

Epic Fight 1.18.2（`18.5.26`）**没有控制器模组抽象**：不存在 `IEpicFightControllerMod`、`ControllerBinding`、`PlayerInputState`、`EpicFightInputAction`。它的客户端输入都在 `ControllEngine`：

- 战斗按键来自 Forge `InputEvent.Key` / `InputEvent.MouseButton`，经 `KeyMappingLookup` 路由到各按键处理函数；
- 按住状态与一次性按键读取 `KeyMapping.isDown()` 与 `KeyMapping.consumeClick()`；
- 移动读原版 `LocalPlayer.input`（`MovementInputUpdateEvent`）。

因此 1.20.1 的做法（注册 controller mod、`@Overwrite controllerBinding()`、提供 `PlayerInputState`）在 1.18.2 上没有任何挂点，已整体移除。

ControlFlex 0.9.x 为动态模组按键提供 compat **派发通道**（compat JSON 的 `channels`）：`keyMapping` 写 `KeyMapping` 按下状态与 `clickCount`，`eventBus` 投递 Forge `InputEvent.Key` / `InputEvent.MouseButton.Pre`。两者合起来恰好覆盖 Epic Fight 1.18.2 的读取点：

| 通道 | ControlFlex 行为 | Epic Fight 1.18.2 读取点 |
|---|---|---|
| `keyMapping` | `KeyMapping` 置 down + `clickCount++` | `ControllEngine.isKeyDown()`、`consumeClick()` |
| `eventBus` | `ForgeHooksClient.onKeyInput` / `InputEvent.MouseButton.Pre` | `ControllEngine` 的 `mouseEvent` / `keyboardEvent` |

移动不需要桥接：ControlFlex 把自己的 `DualInput` 装成 `LocalPlayer.input`，Epic Fight 的 `inputTick` 天然消费它。

还有两项能力需要代码：

- **战斗模式状态**：18.5.26 没有 `ChangePlayerModeEvent`，模式由 `PlayerPatch.toBattleMode/toMiningMode` 直接翻转（指令、自动切换、网络包）。ControlFlex 的 `playerState` 条件需要桥接模组推送 `epicfight:battle_mode`。
- **相机转向接管**：`MixinMouseHandler` 重定向 `LocalPlayer.turn(yRot, xRot)` — `turningLocked()` 时调用 `RenderEngine.rotateCameraByMouseInput(xRotDelta, yRotDelta)`；锁敌时丢弃转向。ControlFlex 的直连/平滑直连视角直接写玩家 yaw/pitch，绕过了该重定向。桥接模组用 `ICameraLookConsumer` 复刻同一判定。

## 架构

```
手柄 → ControlFlex 0.9.1
   ├─ inGameKeys（keyMapping + eventBus）──→ Epic Fight ControllEngine
   ├─ weapon_innate_skill（仅 keyMapping）→ EpicFightWeaponSkillBridge → sendExecuteRequest
   ├─ cfx_compat_epicfight:guard（原生动作）→ EpicFightGuardBridge → 按住原版 keyUse → GuardSkill
   ├─ DualInput（player.input）────────────→ Epic Fight MovementInputUpdateEvent
   ├─ screenKeys（keyMapping）─────────────→ ItemTooltipEvent（武器固有技能提示）
   └─ ICameraLookConsumer
         → EpicFightCameraBridge → CameraTurnDecision
              ├─ ROTATE_CAMERA → RenderEngine.rotateCameraByMouseInput(pitch, yaw)
              ├─ DROP          → 吞掉本帧（锁敌）
              └─ PASS_THROUGH  → ControlFlex 写玩家转向

CfxEpicFightMod（ClientTickEvent.END）
   ├─ CfxEpicFightPlugin.getStateBridge().tick()
   │     → EpicFightStateBridge → BattleModeTracker → IPlayerStateRegistry("epicfight:battle_mode")
   ├─ CfxEpicFightPlugin.getWeaponSkillBridge().tick()
   └─ CfxEpicFightPlugin.getGuardBridge().tick()
```

## 组件职责

### CfxEpicFightMod — Forge 入口

仅客户端的 `@Mod`。注册到 Forge 事件总线，在 `ClientTickEvent.Phase.END` 依次调插件的状态桥、武器技能桥与格挡桥 tick。

### CfxEpicFightPlugin — ControlFlex SPI 插件

- `onInstallCompatConfigs` → 将打包的 `epicfight.json` 按 SHA-1 对齐到 `config/controlflex/compat/mods/`（仅在字节不同或缺失时写入），并删除遗留的 `epicfight_keys.json`；不触碰 `compat/user/`。
- `onRegisterActions` → 注册 ControlFlex 原生动作 `cfx_compat_epicfight:guard`（仅游戏内层，不设默认绑定；compat 配置的 `cfxActions` 将其归属到 Epic Fight 卡片）。
- `cameraLookConsumer()` → 返回 `EpicFightCameraBridge::tryConsumeCameraTurn`。
- `onControlFlexReady` → 校验 API ≥ `0.9.2.5`（编译依赖 0.9.3），初始化状态桥并记录当前 `battle_mode`。
- 不覆写 `onInstallGuideAssets`：ControlFlex 0.9.x 忽略 `config/controlflex/guides/mods/`，旧指南 JSON 格式（`categories`/`trigger`）已废弃。

### CompatConfigInstaller — MC 无关工具

SHA-1 计算、字节差异门控、遗留文件删除，不依赖 Minecraft 即可单测。

### EpicFightStateBridge + BattleModeTracker

每客户端 tick 查询 `EpicFightCapabilities.getEntityPatch(player, LocalPlayerPatch.class).isBattleMode()`，仅变化时通过 `IPlayerStateRegistry.setState` 推送 `epicfight:battle_mode`（首次观测必推，含 `false`）。注册表暂不可用时下 tick 重试。

### EpicFightGuardBridge + GuardUseInjection

EF 1.18.2 没有可用的格挡按键：`EpicFightKeyMappings.GUARD` 存在但 `registerKeys` 从未注册它，`ControllEngine.guardPressed` 是空实现；格挡实际由原版使用键触发（`GuardSkill` 监听来自 `PlayerInteractEvent.RightClickItem` 的 `CLIENT_ITEM_USE_EVENT`/`SERVER_ITEM_USE_EVENT`，通过 `startUsingItem(MAIN_HAND)` 进入格挡）。

桥接层不伪造 `KeyMapping`，而是暴露 ControlFlex 原生动作 `cfx_compat_epicfight:guard`。动作激活且环境安全（`player != null`、`level != null`、`screen == null`）时，`EpicFightGuardBridge` 通过 `KeyMapping.set(key, true)` 按住 `options.keyUse`，原版 `Minecraft.handleKeybinds()` 随即走 `startUseItem()` → `GuardSkill` 开始格挡；动作结束（或打开界面）时释放该键，除非 ControlFlex 自己的内置 `use` 动作仍在按住（此时所有权交给它）。

`GuardUseInjection` 是 MC 无关的所有权状态机：输出 `PRESS`/`RELEASE`/`NONE`；外部已按住时只借用不接管；自己按住期间被清掉会重新按下；释放时绝不打断其它仍按着的外部持有者。有单测。

### EpicFightWeaponSkillBridge + WeaponSkillPressController + ControllEngineMixin

EF 18.5.26 默认把 `WEAPON_INNATE_SKILL` 与 `ATTACK` 绑在同一键（鼠标键 0）。此前让该动作走 `eventBus` 会广播左键 Forge 事件：`ControllEngine.attackKeyPressed` 也会被执行（它用 `KeyMapping.set(MOUSE 0, false)` 清掉所有 MOUSE 0 映射的按下状态，并与动作处理竞争 `weaponInnatePressToggle`，顺序还受 `KeyMapping.resetMapping()` 的 HashMap 顺序影响），同时其它监听左键的模组也会响应。表现为误入轻攻击/挖掘分支、长按施放不稳定。

现在 compat 配置里 `key.epicfight.weapon_innate_skill` **只走 `keyMapping` 通道**（取消 `eventBus`）：不再广播左键 Forge 事件，EF 的共享键 `attackKeyPressed` 不会因此执行。桥接层自己驱动技能：

| 组件 | 职责 |
|---|---|
| `EpicFightWeaponSkillBridge` | 每客户端 tick 轮询 `IActionStateProvider.isGameActionActive("epicfight:key.epicfight.weapon_innate_skill")`；按下沿调用 EF 自己的 `SkillContainer.sendExecuteRequest(patch, controllEngine)`（即 EF 独立键分支），不可执行时按 EF 的 reserve 语义重试 8 tick。跳过旁观者与已在蓄力该技能的情况。 |
| `WeaponSkillPressController` | MC 无关状态机：上升沿检测、战斗模式门控、重试预算（首次尝试 + 8 tick 重试），可执行/取消则清零，玩家/世界不可用时 `reset()`。有单测。 |
| `ControllEngineMixin`（仅一个 `isKeyDown` 的 `@Inject`） | ControlFlex 报告动作按住且 EF 仍为共享默认键时，让 `isKeyDown(WEAPON_INNATE_SKILL)` 返回 true：即使共享 MOUSE 0 的按下状态被其它动作清掉，蓄力也能持续，松手走 EF 原蓄力分支释放。 |
| `EpicFightWeaponSkillSupport` | 共享只读判定（`isSharedDefaultKey`、`isControlFlexActionActive`、`isHeldByControlFlex`）。 |

物理键鼠不受影响：ControlFlex 动作未激活时桥接层不动作，EF 原生鼠标路径（含 GLFW 原始按键长按判定）照旧。生存模式仍消耗 EF 的武器固有能量（普攻命中积攒），创造模式绕过资源检查。

### EpicFightCameraBridge + CameraTurnDecision

`CameraTurnDecision.decide(turningLocked, ridingJumpable, targetLockedOn)` 对齐 EF 的分支顺序：

| turningLocked | ridingJumpable | targetLockedOn | 动作 |
|---|---|---|---|
| false | 任意 | false | PASS_THROUGH |
| false | 任意 | true | DROP |
| true | true | false | PASS_THROUGH |
| true | true | true | DROP |
| true | false | 任意 | ROTATE_CAMERA |

`ROTATE_CAMERA` 时先按 `invertYMouse` 取反 pitch（EF 的鼠标重定向拿到的已是原版取反后的 pitch，而 CF 的消费回调早于其自身取反），再调 `RenderEngine.rotateCameraByMouseInput(pitch, yaw)`。任何异常都返回 `false`，让 ControlFlex 走原路径。

## Compat JSON（`epicfight.json`，EF 18.5.26）

| 段 | 内容 | 理由 |
|---|---|---|
| `inGameKeys.channels` | `["keyMapping", "eventBus"]` | 其余动作需要（EF `ControllEngine` 的 `InputEvent` 触发 + `isDown`/`consumeClick`） |
| `inGameKeys["key.epicfight.weapon_innate_skill"]` | `{ "channels": ["keyMapping"] }` | 不广播共享左键 Forge 事件；由桥接层直接驱动该技能 |
| `inGameKeys` | `switch_mode`、`attack`、`dodge`、`weapon_innate_skill`、`mover_skill`、`lock_on`、`skill_gui` | 18.5.26 全部可操作按键（`guard` 从未注册，故格挡改用原生动作 `cfx_compat_epicfight:guard`；`lock_on_shift_*` 仅 20.x 有） |
| `cfxActions` | `cfx_compat_epicfight:guard` | 将原生格挡动作归属到 Epic Fight 卡片（仅归属，动作本身仍可见于所有全局列表） |
| `screenKeys.channels` | `["keyMapping"]` | 提示判断在 GUI 内读取 `KeyMapping.isDown()` |
| `screenKeys` | `show_tooltip` | `ItemTooltipEvent` 只在界面/浮层打开时触发 |
| `ignoreKeys` | `config` | 无默认绑定的配置键 |
| `tips` | `weapon_innate_skill`、`mover_skill` | 独立触发 + 武器固有能量说明 / 与跳跃共用键的机动技能提示 |
| `dependencies` | `cfx_compat_epicfight` | 未装本桥接模组时配置不激活 |

`mod_versions[0].version = ""` 匹配任意已装 Epic Fight 版本；版本下限由本模组 `mods.toml` 的 `[18.5,)` 约束。

## 依赖与版本口径

| 项 | 值 |
|---|---|
| MC / Forge | 1.18.2 / 40.3.12（`forge_version_range=[40.0.0,)`，`loader_version_range=[40,)`） |
| ControlFlex 运行时 / API | ≥ 0.9.1 / 编译 `com.github.ControlFlexMC:control-flex-api:0.9.3`；运行时 API 下限 `0.9.2.5` |
| Epic Fight | ≥ 18.5 / 编译 `curse.maven:epicfight-405076:5593312`（18.5.26） |
| mod_version | 0.8.8（产物 `cfx-compat-epicfight-0.8.8[.build]-mc1.18.2-forge.jar`） |
| `pack_format` | 8 |

## 已知限制

- `mover_skill` 需与 ControlFlex 内置 Jump 共用同一手柄键，才能复现 EF 的点按跳跃 / 长按机动技能。
- `weapon_innate_skill` 由桥接层在按下沿触发并按 EF 语义重试；仍需 EF 的武器固有能量（战斗模式下普攻命中积攒，创造模式无视）。
- `cfx_compat_epicfight:guard` 走 EF 原生使用键链路：需手持带格挡能力的武器且处于可执行状态，只有 HOLD/TOGGLE 类绑定能持续格挡（PRESS 绑定只是一次使用点击）；该动作不会出现在原版按键设置中。
- 锁敌期间直连/平滑直连视角被丢弃（EF 相机锁定目标），与 EF 自己的鼠标处理一致。
- 不提供指南 HUD 条目：ControlFlex 0.9.x 不再读取 `guides/mods/`。
