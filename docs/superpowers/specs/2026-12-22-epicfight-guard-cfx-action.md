# Epic Fight 1.19.2 独立格挡动作 `cfx_compat_epicfight:guard`

日期：2026-12-22

## 背景

Epic Fight 19.5.26 没有可用的格挡键位动作：

- `EpicFightKeyMappings.GUARD` 常量存在（默认左 Alt，与 DODGE 同键），但 `registerKeys` 中的 `event.register(GUARD)` 被注释掉 → 不进入游戏按键注册表，不出现在按键设置，也不会被 ControlFlex 扫描成 `epicfight:key.epicfight.guard`；
- `ControllEngine.keyFunctions` 里 `GUARD → guardPressed` 是空实现；
- 实际格挡由原版「使用 / 右键」（`options.keyUse`）触发：`PlayerInteractEvent.RightClickItem` → EF `CLIENT_ITEM_USE_EVENT`/`SERVER_ITEM_USE_EVENT` → `GuardSkill` 调用 `startUsingItem(MAIN_HAND)`，`HURT_EVENT_PRE` 在 `isUsingItem()` 时结算格挡。

需求：给格挡一个独立于 Use 的手柄键，采用 ControlFlex 原生动作 `cfx_compat_epicfight:guard`，通过 compat 配置的 `cfxActions` 归属到 Epic Fight 卡片（参考 spookydoors 的做法）。

## 方案

1. **注册原生动作**（`CfxEpicFightPlugin.onRegisterActions`）
   - `ActionRegistration.builder("cfx_compat_epicfight:guard").nameKey("key.cfx_compat_epicfight.guard").layer(ActionLayer.IN_GAME).build()`
   - 不设默认绑定、不设 `groupModId`（保持全局可见、玩家自行绑定），与 spookydoors 相同约定。
   - 至少需要 API `0.9.2.2`（本模组现有下限 `0.9.2.5` 已满足）。
2. **compat 归属**：`epicfight.json` 的 `mod_versions[0]` 增加 `"cfxActions": ["cfx_compat_epicfight:guard"]`。
3. **语言资源**：`assets/cfx_compat_epicfight/lang/en_us.json`（`Guard (Epic Fight)`）、`zh_cn.json`（`格挡（Epic Fight）`）。
4. **运行时驱动**（`EpicFightGuardBridge.tick()`，每 client tick）
   - 读取句柄 `isActive()`；`GuardUseInjection` 纯状态机决定 `PRESS`/`RELEASE`/`NONE`：
     - 激活、无界面、玩家/世界存在且 `options.keyUse` 未按下 → `KeyMapping.set(key, true)` 并标记所有权；
     - 释放时若 ControlFlex 内置 `use` 动作仍激活则不移除按键，否则 `KeyMapping.set(key, false)`；
     - 外部已按住时只借用不占有；外部中途松开而格挡仍按住则接管；
     - 打开界面 / 玩家不可用 / 动作结束 → 释放自己的注入，避免点击 GUI 或残留按下状态。
   - 后续走原版链路：`Minecraft.handleKeybinds()` → `startUseItem()` → `RightClickItem` → `GuardSkill.startUsingItem`；松手后原版 `releaseUsingItem` 结束格挡。
   - 不注册 `KeyMapping`、不广播 Forge 事件、不写入原版按键设置。

## 验证

- 新增 `GuardUseInjectionTest`（10 项）覆盖状态机：首次按下、保持、释放、借用外部按住、外部中途松手接管、按住期间被清掉重新按下、界面阻止注入与恢复、reset。
- `./gradlew clean build` 全绿（39 项单测）。
- 产物 jar 已核对：新类与 lang/`cfxActions` 打包正确，reobf 后 `Options.keyUse → f_92095_`、`KeyMapping.isDown → m_90857_`、`KeyMapping.set → m_90837_`、`Minecraft.getInstance → m_91087_`。
- 已覆盖部署到 Prism `1.19.2-forge` 实例，待进游戏实测。

## 已知限制

- 仅 HOLD/TOGGLE 类绑定可持续格挡；PRESS 绑定只是一次右键使用。
- 需要手持带 `GUARD` 能力的武器且不处于硬直状态（EF 原生条件）。
- 动作只在 ControlFlex 的绑定界面可见，不会出现在原版按键设置；Switch 键位/冲突管理仍在 ControlFlex 侧。
