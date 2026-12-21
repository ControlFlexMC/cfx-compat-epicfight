# 技术实现

## 生命周期

1. Forge 构造 `CfxEpicFightMod`；仅在 `Dist.CLIENT` 注册到 `MinecraftForge.EVENT_BUS`。
2. ControlFlex 启动、初始化 API 后发现 `IControlFlexPlugin` 服务实现（`CfxEpicFightPlugin`）：
   - 先执行 `onInstallCompatConfigs`：读取打包资源 `/assets/cfx_compat_epicfight/compat/epicfight.json`，与 `config/controlflex/compat/mods/epicfight.json` 比对 SHA-1，仅在文件缺失或字节不同时调用 `ICompatAssetInstaller.install(...)`，随后删除该目录下遗留的 `epicfight_keys.json`。
   - `cameraLookConsumer()` 被 ControlFlex 的 `CameraLookConsumerRegistry` 登记，每个直连 / 平滑直连相机帧都会咨询它。
   - `onControlFlexReady` 校验 `requireApiVersion("0.9.3")` 并调用 `stateBridge.initialize()`。
3. 每个 `ClientTickEvent.Phase.END`，`CfxEpicFightMod` 转发给 `EpicFightStateBridge.tick()`。

## Compat JSON 细节

`config/controlflex/compat/mods/epicfight.json` 属于 mods 层，整份覆盖 ControlFlex 内置的 `default/epicfight.json`（同 `mod_id`），因此必须自包含：

```json
{
  "mod_id": "epicfight",
  "mod_name": "Epic Fight",
  "dependencies": [{ "mod_id": "cfx_compat_epicfight", "mod_name": "Control Flex x Epic Fight", "home_pages": ["..."] }],
  "config_version": "1.0.0",
  "mod_versions": [{
    "version": "",
    "inGameKeys": {
      "channels": ["keyMapping", "eventBus"],
      "key.epicfight.switch_mode": {},
      "key.epicfight.attack": {},
      "key.epicfight.dodge": {},
      "key.epicfight.weapon_innate_skill": {},
      "key.epicfight.mover_skill": {},
      "key.epicfight.lock_on": {},
      "key.epicfight.skill_gui": {}
    },
    "screenKeys": {
      "channels": ["keyMapping"],
      "key.epicfight.show_tooltip": {}
    },
    "ignoreKeys": ["key.epicfight.config"],
    "tips": [/* weapon_innate_skill, mover_skill */]
  }]
}
```

各按键到达 Epic Fight 19.5.26 的路径：

| 按键 | ControlFlex 派发 | Epic Fight 处理 |
|---|---|---|
| `attack` / `weapon_innate_skill` | `keyMapping` + `eventBus`（默认绑 MOUSE 0，走 `MouseButton`） | `ControllEngine.attackKeyPressed` / `weaponInnateSkillKeyPressed`（经 `keyHash.getAll(MOUSE 0)`） |
| `dodge`、`lock_on`、`switch_mode` | 同上（默认键盘键，走 `InputEvent.Key`） | `dodgeKeyPressed`、`lockonPressed`、`switchModeKeyPressed` |
| `mover_skill` | 同上（默认 `InputEvent.Key` SPACE） | `moverKeyPressed` → `moverPressToggle`，在 `inputTick` 中读原版 `options.keyJump.isDown()` 结算 |
| `skill_gui` | `keyMapping`（`clickCount++`） | `ControllEngine.tick()` 中的 `EpicFightKeyMappings.SKILL_EDIT.consumeClick()` |
| `show_tooltip` | `screenKeys` → `keyMapping` | `RenderEngine.itemTooltip` → `controllEngine.isKeyDown(WEAPON_INNATE_SKILL_TOOLTIP)` |

要点：

- 必须带 `eventBus`：EF 1.19.2 的动作由 Forge 输入事件触发，不看 `KeyMapping` 轮询。
- `mover_skill`：EF 比较按键与 `options.keyJump` 的绑定键；点按跳跃，按过 `longPressCount` 执行机动技能。与 ControlFlex 内置 Jump 绑同一手柄键即可让 `keyJump.isDown()` 在按住时为真。
- `weapon_innate_skill` 与 `attack` 默认都绑鼠标键 0；两个手柄键分别触发需要在 Epic Fight 按键设置中改绑 `key.epicfight.weapon_innate_skill`。

## 状态桥

```java
// EpicFightStateBridge.tick()
boolean mode = queryCurrentMode();      // LocalPlayerPatch.isBattleMode()；玩家/patch 为空按 false
boolean changed = tracker.update(mode); // 首次调用必为 true
if (changed || !pushed) {
    pushed = pushState(mode);           // IPlayerStateRegistry.setState("epicfight:battle_mode", mode)
}
```

`BattleModeTracker` 去重，ControlFlex 只会在真实切换时收到状态通知；`pushed` 用于注册表暂不可用时下 tick 重试。能力查询异常按 WARN 记录并视为 `false`。

## 相机桥

`EpicFightCameraBridge.tryConsumeCameraTurn(yaw, pitch)` 只在 ControlFlex 的 `RAW_DIRECT` / `PLAYER_DIRECT` 视角模式被咨询（`SIMULATE` 已走原版 `MouseHandler` → EF `MixinMouseHandler`，不经过消费方）。

```java
LocalPlayerPatch patch = EpicFightCapabilities.getEntityPatch(player, LocalPlayerPatch.class);
Action action = CameraTurnDecision.decide(
        patch.getEntityState().turningLocked(),
        player.isRidingJumpable(),
        patch.isTargetLockedOn());
```

| 动作 | 效果 |
|---|---|
| `PASS_THROUGH` | 返回 `false`，ControlFlex 照常写玩家转向 |
| `DROP` | 返回 `true` 且不写任何值（锁敌时 EF 相机朝向目标） |
| `ROTATE_CAMERA` | 调 `RenderEngine.rotateCameraByMouseInput(effectivePitch, yaw)` 后返回 `true` |

参数顺序对齐 EF 的 `MixinMouseHandler`（`rotateCameraByMouseInput(xRotDelta, yRotDelta)`）：`yaw` 在后、pitch 在前。`effectivePitch` 在 `mc.options.invertYMouse().get()` 为真时取反 pitch —— EF 鼠标重定向收到的 pitch 已被原版取反，而 ControlFlex 的消费回调在其自身取反之前。

锁转向结束后由 EF 的 `RenderEngine.correctCamera` 解锁并把累计相机旋转写回玩家，桥接层无需额外动作。

## 构建

- ModDevGradle `net.neoforged.moddev.legacyforge` 2.0.141、Gradle 8.8、Java 17 工具链；`gradlew` 自动探测本机 JDK 17（可用 `ORG_GRADLE_JAVA_HOME` 覆盖）。
- 依赖：`compileOnly com.github.ControlFlexMC:control-flex-api:0.9.3`（JitPack）、`compileOnly curse.maven:epicfight-405076:5593321`（19.5.26，CurseMaven 重映射为命名映射）、JUnit 5。
- 无 Mixin 配置、无 refmap、无注解处理器。
- `tools/build-forge.sh [--release] [--clean]`：设置 `MC_1_19_2_FORGE_PATH` 时部署到该实例；`--release` 时复制到 `RELEASE_DEPLOY_PATH`。
- 测试：`CompatConfigInstallerTest`、`CameraTurnDecisionTest`、`BattleModeTrackerTest`（全部 MC 无关；依赖游戏的逻辑留在胶水类）。
