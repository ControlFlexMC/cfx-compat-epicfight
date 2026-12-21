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
| `attack` | `keyMapping` + `eventBus`（默认绑 MOUSE 0，走 `MouseButton`） | `ControllEngine.attackKeyPressed`（经 `keyHash.getAll(MOUSE 0)`） |
| `weapon_innate_skill` | `keyMapping` + `eventBus`（默认 MOUSE 0，走 `MouseButton`） | `ControllEngine.weaponInnateSkillKeyPressed`，由桥接 Mixin 改走 EF 的独立键分支 |
| `dodge`、`lock_on`、`switch_mode` | 同上（默认键盘键，走 `InputEvent.Key`） | `dodgeKeyPressed`、`lockonPressed`、`switchModeKeyPressed` |
| `mover_skill` | 同上（默认 `InputEvent.Key` SPACE） | `moverKeyPressed` → `moverPressToggle`，在 `inputTick` 中读原版 `options.keyJump.isDown()` 结算 |
| `skill_gui` | `keyMapping`（`clickCount++`） | `ControllEngine.tick()` 中的 `EpicFightKeyMappings.SKILL_EDIT.consumeClick()` |
| `show_tooltip` | `screenKeys` → `keyMapping` | `RenderEngine.itemTooltip` → `controllEngine.isKeyDown(WEAPON_INNATE_SKILL_TOOLTIP)` |

要点：

- 必须带 `eventBus`：EF 1.19.2 的动作由 Forge 输入事件触发，不看 `KeyMapping` 轮询。
- `mover_skill`：EF 比较按键与 `options.keyJump` 的绑定键；点按跳跃，按过 `longPressCount` 执行机动技能。与 ControlFlex 内置 Jump 绑同一手柄键即可让 `keyJump.isDown()` 在按住时为真。
- `weapon_innate_skill` 默认绑鼠标键 0（与 `attack` 同键）；手柄派发的修复见下一节，键鼠行为不变。

## 武器固有技能修复（ControllEngineMixin）

在 EF 19.5.26 上的根因：`WEAPON_INNATE_SKILL` 与 `ATTACK` 默认共享鼠标键 0。`ControllEngine.attackKeyPressed` 会执行 `KeyMapping.set(options.keyAttack.getKey(), false)`，把绑定在 MOUSE 0 上的所有映射（含 ControlFlex 刚按下的 `WEAPON_INNATE_SKILL`）的 `isDown` 清掉，然后置 `weaponInnatePressToggle = true`。下一 tick `isKeyDown(WEAPON_INNATE_SKILL)` 判定 `isDown || GLFW.glfwGetMouseButton(window, 0) > 0`：前者已被清、后者对手柄恒为 false → 被当成轻点（`attackLightPressToggle`）而不是长按。

Mixin 以 `remap = false` 注入 `yesman.epicfight.client.events.engine.ControllEngine`，每个钩子都以 ControlFlex 动作激活（`ControlFlexApi.getActionStateProvider().isGameActionActive("epicfight:key.epicfight.weapon_innate_skill")`）且 EF 仍为默认共享绑定（`WEAPON_INNATE_SKILL.getKey().equals(ATTACK.getKey())`）为前提：

```java
@Inject(method = "isKeyDown", at = @At("HEAD"), cancellable = true, remap = false)
private void cfx$weaponInnateHeldByControlFlex(KeyMapping key, CallbackInfoReturnable<Boolean> cir) {
    if (EpicFightWeaponSkillSupport.isHeldByControlFlex(key)) cir.setReturnValue(true);
}

@Inject(method = "weaponInnateSkillKeyPressed", at = @At("HEAD"), cancellable = true, remap = false)
private void cfx$weaponInnateDedicatedTrigger(KeyMapping key, int action, CallbackInfo ci) {
    if (key != EpicFightKeyMappings.WEAPON_INNATE_SKILL) return;
    if (!EpicFightWeaponSkillSupport.shouldInterceptPress(action)) return;
    ci.cancel();                       // 跳过共享键空实现
    this.weaponInnatePressToggle = false;   // 取消 attackKeyPressed 设下的"轻点转轻攻击"
    this.weaponInnatePressCounter = 0;
    if (this.playerpatch == null || this.player == null) return;
    if (!this.playerpatch.isBattleMode() || this.currentChargingKey == key) return;
    ControllEngine engine = (ControllEngine) (Object) this;
    if (this.playerpatch.getSkill(SkillSlots.WEAPON_INNATE)
            .sendExecuteRequest(this.playerpatch, engine).shouldReserverKey()) {
        if (!this.player.isSpectator()) this.reserveKey(SkillSlots.WEAPON_INNATE, key);
    }
}
```

行为：

- 按下（HOLD/PRESS 绑定）：事件派发时动作已在 `ActionStateTracker` 激活（BindingMapper 先 `addActiveGameAction` 再 flush Forge 事件）→ 走 EF 自己的独立键分支：立即 `sendExecuteRequest`，`shouldReserverKey()` 时用 EF 的 `reserveKey` 重试。
- 按住：ControlFlex 动作保持期间 `isKeyDown(WEAPON_INNATE_SKILL)` 返回 true → 可蓄力技能（如 Steel Whirlwind）持续蓄力，松手走 EF 原蓄力分支释放。
- 物理键鼠：ControlFlex 动作未激活 → 两个钩子都放行 EF 原逻辑。
- 玩家在 EF 按键设置里改绑独立键后 `sharedKey=false` → Mixin 不介入，ControlFlex `eventBus` 的按键事件直接走 EF 原生独立键路径。
- `WeaponSkillDispatch.shouldIntercept(sharedKey, actionPressed, controlFlexActionActive)` 承载纯判定并有单测。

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
- 测试：`CompatConfigInstallerTest`、`CameraTurnDecisionTest`、`BattleModeTrackerTest`、`WeaponSkillDispatchTest`（全部 MC 无关；依赖游戏的逻辑留在胶水与 Mixin 类）。
