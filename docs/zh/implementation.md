# 技术实现

## 生命周期

1. Forge 构造 `CfxEpicFightMod`；仅在 `Dist.CLIENT` 注册到 `MinecraftForge.EVENT_BUS`。
2. ControlFlex 启动、初始化 API 后发现 `IControlFlexPlugin` 服务实现（`CfxEpicFightPlugin`）：
   - 先执行 `onInstallCompatConfigs`：读取打包资源 `/assets/cfx_compat_epicfight/compat/epicfight.json`，与 `config/controlflex/compat/mods/epicfight.json` 比对 SHA-1，仅在文件缺失或字节不同时调用 `ICompatAssetInstaller.install(...)`，随后删除该目录下遗留的 `epicfight_keys.json`。
   - `cameraLookConsumer()` 被 ControlFlex 的 `CameraLookConsumerRegistry` 登记，每个直连 / 平滑直连相机帧都会咨询它。
   - `onControlFlexReady` 校验 `requireApiVersion("0.9.2.5")` 并调用 `stateBridge.initialize()`。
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
    "cfxActions": ["cfx_compat_epicfight:guard"],
    "inGameKeys": {
      "channels": ["keyMapping", "eventBus"],
      "key.epicfight.switch_mode": {},
      "key.epicfight.attack": {},
      "key.epicfight.dodge": {},
      "key.epicfight.weapon_innate_skill": { "channels": ["keyMapping"] },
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
| `attack` | `keyMapping` + `eventBus`（默认绑 MOUSE 0，走 `MouseButton`） | `ControllEngine.attackKeyPressed`（经 `keyHash.getAll(MOUSE 0)`） |
| `weapon_innate_skill` | 仅 `keyMapping`（单键覆盖） | 不走 Forge 事件；由 `EpicFightWeaponSkillBridge` 在按下沿直接驱动 |
| `dodge`、`lock_on`、`switch_mode` | 同上（默认键盘键，走 `InputEvent.Key`） | `dodgeKeyPressed`、`lockonPressed`、`switchModeKeyPressed` |
| `mover_skill` | 同上（默认 `InputEvent.Key` SPACE） | `moverKeyPressed` → `moverPressToggle`，在 `inputTick` 中读原版 `options.keyJump.isDown()` 结算 |
| `skill_gui` | `keyMapping`（`clickCount++`） | `ControllEngine.tick()` 中的 `EpicFightKeyMappings.SKILL_EDIT.consumeClick()` |
| `show_tooltip` | `screenKeys` → `keyMapping` | `RenderEngine.itemTooltip` → `controllEngine.isKeyDown(WEAPON_INNATE_SKILL_TOOLTIP)` |
| `cfx_compat_epicfight:guard` | ControlFlex 原生动作（非 `KeyMapping`；在 `onRegisterActions` 注册，经 `cfxActions` 归属卡片） | `EpicFightGuardBridge` 按住原版 `options.keyUse` → `GuardSkill`（`startUsingItem` / `HURT_EVENT_PRE` 格挡） |

要点：

- 必须带 `eventBus`：EF 1.19.2 的动作由 Forge 输入事件触发，不看 `KeyMapping` 轮询。
- `mover_skill`：EF 比较按键与 `options.keyJump` 的绑定键；点按跳跃，按过 `longPressCount` 执行机动技能。与 ControlFlex 内置 Jump 绑同一手柄键即可让 `keyJump.isDown()` 在按住时为真。
- `weapon_innate_skill` 默认绑鼠标键 0（与 `attack` 同键）。给它保留 `eventBus` 会广播左键 Forge 事件，从而同时触发 EF 共享键的 `attackKeyPressed` 以及其它监听左键的模组（TACZ、JEI 等）；单键通道覆盖去掉该广播，改由桥接层直接驱动（见下一节）。
- 生存模式施放需要 EF 的武器固有能量（`Resource.WEAPON_INNATE_ENERGY`，`stack >= 1`，战斗模式下普攻命中积攒）才能通过 `canExecute`；创造模式绕过资源判定。

## 武器固有技能桥

此前长按不稳定的根因：`key.epicfight.weapon_innate_skill` 开启 `eventBus` 后，按下会广播 `InputEvent.MouseButton.Pre(button 0)`。EF `ControllEngine.Events.mouseEvent` 用 `keyHash.getAll(MOUSE 0)` 同时调用 `attackKeyPressed(ATTACK)` 与 `weaponInnateSkillKeyPressed(WEAPON_INNATE_SKILL)`。`attackKeyPressed` 执行 `KeyMapping.set(options.keyAttack.getKey(), false)`（清掉所有 MOUSE 0 映射的按下状态，含 ControlFlex 刚按下的那个），并因两键同为鼠标键 0 而置 `weaponInnatePressToggle = true`。`KeyMappingLookup` 中两 handler 的顺序依赖 HashMap 顺序——只要触发 `KeyMapping.resetMapping()`（原版按键设置页、ControlFlex 的 `ActionDetailModal`）就会变化，所以"在第二个 handler 里清 toggle"存在竞争：`attackKeyPressed` 后执行时会再次置位，随后进入共享键分支（看方块时变成挖掘攻击，否则提前 `sendExecuteRequest`/重置蓄力导致异常）。其它监听左键的模组也会误响应。

修复：

1. compat JSON 单键覆盖：`"key.epicfight.weapon_innate_skill": { "channels": ["keyMapping"] }` —— 不广播 `eventBus`。按下/松手仍由 ControlFlex 的 `keyMapping` 通道写该 KeyMapping 状态；EF 的 `attackKeyPressed` 不会因这个键执行。
2. `EpicFightWeaponSkillBridge.tick()`（由 `CfxEpicFightMod` 每 `ClientTickEvent.END` 调用）：

```java
boolean active = provider.isGameActionActive("epicfight:key.epicfight.weapon_innate_skill");
if (!controller.beginTick(active, patch.isBattleMode())) return;
if (player.isSpectator() || isAlreadyChargingWeaponInnate(patch)) { controller.onAttemptResult(false, true); return; }
SkillContainer skill = patch.getSkill(SkillSlots.WEAPON_INNATE);
if (skill == null || skill.getSkill() == null) { controller.onAttemptResult(false, true); return; }
SkillExecuteEvent event = skill.sendExecuteRequest(patch, engine);
controller.onAttemptResult(event.isExecutable(), event.isCanceled());
```

这就是 EF 自己的独立键分支（`WEAPON_INNATE_SKILL` 与 `ATTACK` 键不同时 `weaponInnateSkillKeyPressed` 的行为），包含 `shouldReserverKey()` 重试：`WeaponSkillPressController` 在 ControlFlex 动作上升沿（且战斗模式）尝试一次，此后不可执行且未被取消时再重试 8 tick，对齐 `ControllEngine.reserveKey`（`reserveCounter = 8`）。成功/取消清零预算；玩家/能力/API 不可用时 `reset()`。
3. `ControllEngineMixin` 只保留一个 `@Inject(method = "isKeyDown", at = @At("HEAD"))`：ControlFlex 报告动作按住且 EF 仍为共享默认键时让 `isKeyDown(WEAPON_INNATE_SKILL)` 返回 true，保证按住期间持续蓄力、松手经 EF 正常 `chargeKeyUnpressed` 分支结算，即使共享 MOUSE 0 的按下状态被其它动作清掉。

行为：

- 按下：上升沿发起请求（可蓄力技能发 `CHARGING_START`，瞬时技能发 `ACTIVATE`）；包经 `ControllEngine.addPacketToSend` 由 EF 下一次 END flush 发出。
- 按住：mixin 保持 `isKeyDown(WEAPON_INNATE_SKILL)` 为 true，蓄力 tick 累积；松手变 false，EF 按已蓄力时长（至少 `minChargingTicks`）施放。
- 不可执行（能量为空、动作动画中、冷却）：重试 8 tick；期间变为可执行则只发一次请求并停止重试。
- 物理键鼠：ControlFlex 动作未激活 → 桥接不动作、Mixin 放行 → EF 原生行为（含 GLFW 原始鼠标按住判定）不变。
- 在 EF 按键设置里改绑 `weapon_innate_skill` 后也正常：桥接层不依赖键位驱动技能，且独立键不再被攻击路径清状态，Mixin 可不介入。

## 格挡动作（`cfx_compat_epicfight:guard`）

EF 19.5.26 从不注册 `key.epicfight.guard`（`registerKeys` 里 `event.register(GUARD)` 被注释），`ControllEngine.guardPressed` 也是空实现，因此没有可绑定的 EF 格挡按键。格挡本身由原版使用键驱动：`GuardSkill.onInitiate` 监听 `CLIENT_ITEM_USE_EVENT` / `SERVER_ITEM_USE_EVENT`（由 `PlayerInteractEvent.RightClickItem` 触发），检查可格挡武器与可执行状态后调用 `startUsingItem(MAIN_HAND)`；`HURT_EVENT_PRE` 里在 `isUsingItem()` 时完成格挡。

因此桥接层注册的是 ControlFlex 原生动作而非 `KeyMapping`：

- `CfxEpicFightPlugin.onRegisterActions` → `ActionRegistration.builder("cfx_compat_epicfight:guard").nameKey("key.cfx_compat_epicfight.guard").layer(ActionLayer.IN_GAME).build()` —— 不设默认绑定、不设 `groupModId`，由玩家自行绑定，并在所有全局列表中可见。显示名翻译：`assets/cfx_compat_epicfight/lang/{en_us,zh_cn}.json`。
- `epicfight.json` → `"cfxActions": ["cfx_compat_epicfight:guard"]` 把该动作归属到 Epic Fight 卡片。
- `EpicFightGuardBridge.tick()`（每客户端 tick，`ClientTickEvent.END`）读取句柄 `isActive()` 并驱动 `GuardUseInjection`：
  - 动作激活、无界面、玩家/世界存在且 `options.keyUse` 未按下 → `KeyMapping.set(keyUse.getKey(), true)`（`PRESS`，归本桥所有）；
  - 动作结束或打开界面 → `KeyMapping.set(..., false)`（`RELEASE`），除非 ControlFlex 内置 `use` 动作此刻仍激活；
  - 键本来就被外部按住 → 只借用不接管；若外部中途松开而格挡仍按住 → 接管按下。
- 其余交给原版链路：`Minecraft.handleKeybinds()` 看到 `keyUse.isDown()` → `startUseItem()` → `RightClickItem` → `GuardSkill.startUsingItem`；松开 `keyUse` 后原版调用 `releaseUsingItem`。

测试：`GuardUseInjectionTest` 覆盖上述所有权状态机。

## 状态桥

```java
// EpicFightStateBridge.tick()
boolean mode = queryCurrentMode();      // LocalPlayerPatch.isBattleMode()；玩家/patch 为空按 false
boolean changed = tracker.update(mode); // 首次调用必为 true
if (changed || !pushed) {
    pushed = pushState(mode);           // IPlayerStateRegistry.setState("epicfight:battle_mode", mode)
}
```

`BattleModeTracker` 去重，ControlFlex 只会在真实切换时收到状态通知；`pushed` 用于注册表暂不可用时下 tick 重试。能力查询异常按 WARN 记录并视为 `false`。API 下限为 `0.9.2.5`（ControlFlex 0.9.1 实际发布的 API 版本），编译依赖为 `0.9.3`。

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
- Mixin 配置 `cfx-compat-epicfight.mixins.json`（client 列表：`ControllEngineMixin`）+ 注解处理器 `org.spongepowered:mixin:0.8.5:processor`；所有注入目标均为 `remap = false` 的 EF 类且 MC 类名在 Forge SRG 下稳定，因此生成的 refmap 为空。jar manifest 声明 `MixinConfigs`。
- `tools/build-forge.sh [--release] [--clean]`：设置 `MC_1_19_2_FORGE_PATH` 时部署到该实例；`--release` 时复制到 `RELEASE_DEPLOY_PATH`。
- 测试：`CompatConfigInstallerTest`、`CameraTurnDecisionTest`、`BattleModeTrackerTest`、`WeaponSkillPressControllerTest`、`GuardUseInjectionTest`（全部 MC 无关；依赖游戏的逻辑留在胶水与 Mixin 类）。
