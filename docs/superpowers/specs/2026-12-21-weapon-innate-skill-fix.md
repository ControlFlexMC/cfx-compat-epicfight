# 武器固有技能（Weapon Innate Skill）手柄触发修复设计

日期：2026-12-21
分支：`1.19.2`

## 现象

玩家在 ControlFlex 里把 `epicfight:key.epicfight.weapon_innate_skill` 绑到手柄键（截图：△ / HOLD / main 层）。日志可见：

- compat 配置已生效：`epicfight: key.epicfight.weapon_innate_skill sections=[inGameKeys] channels=[KEY_MAPPING, EVENT_BUS]`；
- ControlFlex 正在激活该动作：`[ComboManager] ACTIVATE: epicfight:key.epicfight.weapon_innate_skill buttons=[buttonY]`；
- 但 Epic Fight 内技能不触发。

另外日志暴露桥接自身一处回归：`ControlFlex API 0.9.3+ required, found: 0.9.2.5 — state bridge disabled`（测试实例的 controlflex-0.9.1 打包的是 API 0.9.2.5）。

## 根因

Epic Fight 19.5.26 默认把 `EpicFightKeyMappings.WEAPON_INNATE_SKILL` 与 `ATTACK` 都绑到鼠标键 0（`InputConstants.Type.MOUSE.getOrCreate(0)` 同一缓存对象，`getKey() ==` 成立）。

按下共享键时 `ControllEngine` 的事件链：

1. `ControllEngine.Events.mouseEvent` 经 `keyHash.getAll(MOUSE 0)` 依次调用 `attackKeyPressed(ATTACK, 1)` 与 `weaponInnateSkillKeyPressed(WEAPON_INNATE_SKILL, 1)`。
2. `attackKeyPressed` 因 `options.keyAttack.getKey() == ATTACK.getKey()` 执行 `KeyMapping.set(MOUSE 0, false)`，把 ControlFlex 刚通过 `keyMapping` 通道置上的 `WEAPON_INNATE_SKILL.isDown = true` 清掉；因两键相同，进入 `weaponInnatePressToggle = true` 分支（非独立键路径）。
3. `weaponInnateSkillKeyPressed` 在共享键时整个方法为空操作。
4. 下一 tick `ControllEngine.tick()` 检查 `isKeyDown(WEAPON_INNATE_SKILL)`：`isDown || GLFW.glfwGetMouseButton(window, 0) > 0`。isDown 已被步骤 2 清零，GLFW 原始鼠标键对手柄恒为 0 → 判定为轻点，转入 `attackLightPressToggle = true`（下一 tick 变普通攻击/预约普通攻击），固有技能永远走不到长按分支。

物理鼠标按住时第 4 步靠 GLFW 原始状态为真，所以键鼠正常、手柄失效。

## 修复

新增 `ControllEngineMixin`（`@Mixin(value = ControllEngine.class, remap = false)`），所有钩子以
`EpicFightWeaponSkillSupport.isControlFlexActionActive()`（`"epicfight:key.epicfight.weapon_innate_skill"` 在 `IActionStateProvider` 中激活）且 EF 仍为共享默认键为前提，键鼠不受影响：

| 钩子 | 作用 |
|---|---|
| `isKeyDown(KeyMapping)` HEAD | ControlFlex 按住动作期间对 `WEAPON_INNATE_SKILL` 返回 `true`，修复长按与可蓄力技能（Steel Whirlwind）的按住/松手判定 |
| `weaponInnateSkillKeyPressed` HEAD | 取消方法，清 `weaponInnatePressToggle`/`weaponInnatePressCounter`，改走 EF 独立键分支：`getSkill(WEAPON_INNATE).sendExecuteRequest(...)`，`shouldReserverKey()` 时按 EF 原逻辑 `reserveKey(WEAPON_INNATE, key)`（非旁观者） |

独立键分支使专用手柄键按下即发起技能请求（可蓄力技能进入蓄力，松手由 EF 原蓄力分支释放），不再退化为轻点攻击；看着方块按住也不会误入挖掘分支。若玩家在 Epic Fight 按键设置中改绑为独立键，`sharedKey=false`，Mixin 全部放行给 EF 原生路径。

纯判定 `WeaponSkillDispatch.shouldIntercept(sharedKey, actionPressed, controlFlexActionActive)` 由 `WeaponSkillDispatchTest` 覆盖。

## API 下限修正

`CfxEpicFightPlugin.MIN_API_VERSION` 由 `0.9.3` 改为 `0.9.2.5`：编译仍用 0.9.3，但运行中的 ControlFlex 0.9.1 发布的是 0.9.2.5，所用 API 成员自 0.9.2.5 起均存在。修复后状态桥可正常初始化并推送 `epicfight:battle_mode`。

## 构建

重新引入混入所需最小配置：`build.gradle` 的 `mixin { ... }`、`annotationProcessor`、jar manifest `MixinConfigs`；`gradle.properties` `mixin_processor_version=0.8.5`；`cfx-compat-epicfight.mixins.json`（client：`ControllEngineMixin`）。由于全部注入均为 `remap=false` 且 MC 类名在 Forge SRG 下稳定，生成的 refmap 为空。
