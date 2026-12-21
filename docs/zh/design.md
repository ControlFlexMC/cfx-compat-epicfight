# 方案设计

## 问题

Epic Fight 1.19.2（`19.5.26`）**没有控制器模组抽象**：不存在 `IEpicFightControllerMod`、`ControllerBinding`、`PlayerInputState`、`EpicFightInputAction`。它的客户端输入都在 `ControllEngine`：

- 战斗按键来自 Forge `InputEvent.Key` / `InputEvent.MouseButton`，经 `KeyMappingLookup` 路由到各按键处理函数；
- 按住状态与一次性按键读取 `KeyMapping.isDown()` 与 `KeyMapping.consumeClick()`；
- 移动读原版 `LocalPlayer.input`（`MovementInputUpdateEvent`）。

因此 1.20.1 的做法（注册 controller mod、`@Overwrite controllerBinding()`、提供 `PlayerInputState`）在 1.19.2 上没有任何挂点，已整体移除。

ControlFlex 0.9.x 为动态模组按键提供 compat **派发通道**（compat JSON 的 `channels`）：`keyMapping` 写 `KeyMapping` 按下状态与 `clickCount`，`eventBus` 投递 Forge `InputEvent.Key` / `InputEvent.MouseButton.Pre`。两者合起来恰好覆盖 Epic Fight 1.19.2 的读取点：

| 通道 | ControlFlex 行为 | Epic Fight 1.19.2 读取点 |
|---|---|---|
| `keyMapping` | `KeyMapping` 置 down + `clickCount++` | `ControllEngine.isKeyDown()`、`consumeClick()` |
| `eventBus` | `ForgeHooksClient.onKeyInput` / `InputEvent.MouseButton.Pre` | `ControllEngine` 的 `mouseEvent` / `keyboardEvent` |

移动不需要桥接：ControlFlex 把自己的 `DualInput` 装成 `LocalPlayer.input`，Epic Fight 的 `inputTick` 天然消费它。

还有两项能力需要代码：

- **战斗模式状态**：19.5.26 没有 `ChangePlayerModeEvent`，模式由 `PlayerPatch.toBattleMode/toMiningMode` 直接翻转（指令、自动切换、网络包）。ControlFlex 的 `playerState` 条件需要桥接模组推送 `epicfight:battle_mode`。
- **相机转向接管**：`MixinMouseHandler` 重定向 `LocalPlayer.turn(yRot, xRot)` — `turningLocked()` 时调用 `RenderEngine.rotateCameraByMouseInput(xRotDelta, yRotDelta)`；锁敌时丢弃转向。ControlFlex 的直连/平滑直连视角直接写玩家 yaw/pitch，绕过了该重定向。桥接模组用 `ICameraLookConsumer` 复刻同一判定。

## 架构

```
手柄 → ControlFlex 0.9.1
   ├─ inGameKeys（keyMapping + eventBus）──→ Epic Fight ControllEngine
   ├─ DualInput（player.input）────────────→ Epic Fight MovementInputUpdateEvent
   ├─ screenKeys（keyMapping）─────────────→ ItemTooltipEvent（武器固有技能提示）
   └─ ICameraLookConsumer
         → EpicFightCameraBridge → CameraTurnDecision
              ├─ ROTATE_CAMERA → RenderEngine.rotateCameraByMouseInput(pitch, yaw)
              ├─ DROP          → 吞掉本帧（锁敌）
              └─ PASS_THROUGH  → ControlFlex 写玩家转向

CfxEpicFightMod（ClientTickEvent.END）
   → CfxEpicFightPlugin.getStateBridge().tick()
        → EpicFightStateBridge → BattleModeTracker → IPlayerStateRegistry("epicfight:battle_mode")
```

## 组件职责

### CfxEpicFightMod — Forge 入口

仅客户端的 `@Mod`。注册到 Forge 事件总线，在 `ClientTickEvent.Phase.END` 调 `CfxEpicFightPlugin.getStateBridge().tick()`。

### CfxEpicFightPlugin — ControlFlex SPI 插件

- `onInstallCompatConfigs` → 将打包的 `epicfight.json` 按 SHA-1 对齐到 `config/controlflex/compat/mods/`（仅在字节不同或缺失时写入），并删除遗留的 `epicfight_keys.json`；不触碰 `compat/user/`。
- `cameraLookConsumer()` → 返回 `EpicFightCameraBridge::tryConsumeCameraTurn`。
- `onControlFlexReady` → 校验 API ≥ `0.9.2.5`（编译依赖 0.9.3），初始化状态桥并记录当前 `battle_mode`。
- 不覆写 `onInstallGuideAssets`：ControlFlex 0.9.x 忽略 `config/controlflex/guides/mods/`，旧指南 JSON 格式（`categories`/`trigger`）已废弃。

### CompatConfigInstaller — MC 无关工具

SHA-1 计算、字节差异门控、遗留文件删除，不依赖 Minecraft 即可单测。

### EpicFightStateBridge + BattleModeTracker

每客户端 tick 查询 `EpicFightCapabilities.getEntityPatch(player, LocalPlayerPatch.class).isBattleMode()`，仅变化时通过 `IPlayerStateRegistry.setState` 推送 `epicfight:battle_mode`（首次观测必推，含 `false`）。注册表暂不可用时下 tick 重试。

### EpicFightWeaponSkillSupport + WeaponSkillDispatch + ControllEngineMixin

EF 19.5.26 默认把 `WEAPON_INNATE_SKILL` 与 `ATTACK` 绑在同一键（鼠标键 0）。按下后 `ControllEngine.attackKeyPressed` 会执行 `KeyMapping.set(MOUSE 0, false)`，把 ControlFlex 刚给 `WEAPON_INNATE_SKILL` 置上的按下状态清掉；随后的长按判定依赖 `GLFW.glfwGetMouseButton` —— 对手柄恒为 false。结果手柄按该动作会退化成轻攻击逻辑。

修复（键鼠原生物理输入完全不受影响 —— 所有钩子都以 ControlFlex 报告 `epicfight:key.epicfight.weapon_innate_skill` 激活为前提）：

| 钩子 | 效果 |
|---|---|
| `ControllEngine.isKeyDown(KeyMapping)` HEAD | ControlFlex 按住动作期间对 `WEAPON_INNATE_SKILL` 返回 `true`（覆盖长按/蓄力松手判定） |
| `ControllEngine.weaponInnateSkillKeyPressed` HEAD | 取消共享键空操作、清除 `weaponInnatePressToggle`，改走 EF 自己的独立键分支：`sendExecuteRequest(WEAPON_INNATE)` + `shouldReserverKey()` 时 `reserveKey` 重试 |

`WeaponSkillDispatch.shouldIntercept(sharedKey, actionPressed, controlFlexActionActive)` 为纯判定（有单测）。若玩家在 EF 按键设置里把该键改绑到别的键，`sharedKey` 为 false，Mixin 直接放行给 EF 原生路径。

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

## Compat JSON（`epicfight.json`，EF 19.5.26）

| 段 | 内容 | 理由 |
|---|---|---|
| `inGameKeys.channels` | `["keyMapping", "eventBus"]` | EF `ControllEngine` 需要 `InputEvent` 触发 + `isDown`/`consumeClick` |
| `inGameKeys` | `switch_mode`、`attack`、`dodge`、`weapon_innate_skill`、`mover_skill`、`lock_on`、`skill_gui` | 19.5.26 全部可操作按键（`guard` 未注册；`lock_on_shift_*` 仅 20.x 有） |
| `screenKeys.channels` | `["keyMapping"]` | 提示判断在 GUI 内读取 `KeyMapping.isDown()` |
| `screenKeys` | `show_tooltip` | `ItemTooltipEvent` 只在界面/浮层打开时触发 |
| `ignoreKeys` | `config` | 无默认绑定的配置键 |
| `tips` | `weapon_innate_skill`、`mover_skill` | 独立键触发固有技能提示 / 与跳跃共用键的机动技能提示 |
| `dependencies` | `cfx_compat_epicfight` | 未装本桥接模组时配置不激活 |

`mod_versions[0].version = ""` 匹配任意已装 Epic Fight 版本；版本下限由本模组 `mods.toml` 的 `[19.5,)` 约束。

## 依赖与版本口径

| 项 | 值 |
|---|---|
| MC / Forge | 1.19.2 / 43.5.2（`forge_version_range=[43,)`，`loader_version_range=[43,)`） |
| ControlFlex 运行时 / API | ≥ 0.9.1 / 编译 `com.github.ControlFlexMC:control-flex-api:0.9.3`；运行时 API 下限 `0.9.2.5` |
| Epic Fight | ≥ 19.5 / 编译 `curse.maven:epicfight-405076:5593321`（19.5.26） |
| mod_version | 0.9.1（产物 `cfx-compat-epicfight-0.9.1[.build]-mc1.19.2-forge.jar`） |
| `pack_format` | 9 |

## 已知限制

- `mover_skill` 需与 ControlFlex 内置 Jump 共用同一手柄键，才能复现 EF 的点按跳跃 / 长按机动技能。
- `weapon_innate_skill` 的修复仅在 EF 保持默认共享绑定时生效；玩家手动改绑到独立键后 Mixin 放行，由 EF 原生独立键路径处理。
- 锁敌期间直连/平滑直连视角被丢弃（EF 相机锁定目标），与 EF 自己的鼠标处理一致。
- 不提供指南 HUD 条目：ControlFlex 0.9.x 不再读取 `guides/mods/`。
