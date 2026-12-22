# 武器固有技能通道隔离与桥接驱动（修正 2026-12-21 方案）

日期：2026-12-22
分支：`1.19.2`
取代：`2026-12-21-weapon-innate-skill-fix.md` 的 Mixin 事件拦截方案

## 现象

上一版修复后，`weapon_innate_skill` 长按仍经常放不出来；玩家观察到该动作的 compat 投递通道勾选了 `keyMapping + eventBus`，与 Attack（同为鼠标左键）存在冲突；1.20.1 桥接配置里该组按键只勾了 `keyMapping`。

## 根因

1. `eventBus` 通道对 `key.epicfight.weapon_innate_skill` 广播 `InputEvent.MouseButton.Pre(0, …)`。EF `ControllEngine.Events.mouseEvent` 对 `keyHash.getAll(MOUSE 0)` 逐个调用 handler：`attackKeyPressed(ATTACK)` 与 `weaponInnateSkillKeyPressed(WEAPON_INNATE_SKILL)`。
2. `attackKeyPressed` 因 `options.keyAttack.getKey() == ATTACK.getKey()` 执行 `KeyMapping.set(MOUSE 0, false)`，清掉 MOUSE 0 上全部映射的 `isDown`（含刚由 ControlFlex `keyMapping` 通道按下的 `WEAPON_INNATE_SKILL`），并因两键同为 MOUSE 0 置 `weaponInnatePressToggle = true`。
3. `KeyMappingLookup` 列表顺序取决于 `KeyMapping.ALL`（HashMap）经 `KeyMapping.resetMapping()` 重建时的桶序（原版按键设置页、ControlFlex `ActionDetailModal` 都会触发重置）。当 `WEAPON_INNATE_SKILL` 排在 `ATTACK` 之前（例如表容量 256 时桶位 126 < 227），上一版 Mixin 在 `weaponInnateSkillKeyPressed` 里清掉的 toggle 会被随后执行的 `attackKeyPressed` 重新置 true：下一 tick 进入 EF 共享键分支（3 tick 后），看着方块时转成挖掘攻击并残留按下状态，否则提前/重复调用 `sendExecuteRequest`，导致蓄力被重置或客户端 `currentChargingKey` 卡死（后续按下因 `currentChargingKey == key` 被跳过）。
4. 此外，左键 Forge 事件也会被其它模组（TACZ、JEI 等）接收。
5. 能量机制仍按 EF 原设计：武器固有技能消耗 `Resource.WEAPON_INNATE_ENERGY`（`stack >= 1`，战斗模式普攻命中积攒），生存模式下能量为空时 `canExecute` 失败；创造模式绕过资源判定。

## 修复

1. **compat JSON 单键通道覆盖**：`"key.epicfight.weapon_innate_skill": { "channels": ["keyMapping"] }`。不再广播 `eventBus` 鼠标事件，EF `attackKeyPressed` 与第三方左键监听不再被该动作触发。
2. **`EpicFightWeaponSkillBridge`**（`CfxEpicFightMod` 每 `ClientTickEvent.END` 调用）：轮询 `IActionStateProvider.isGameActionActive("epicfight:key.epicfight.weapon_innate_skill")`，按下沿走 EF 独立键分支 `SkillContainer.sendExecuteRequest(patch, controllEngine)`；跳过旁观者与正在蓄力该技能的情况。
3. **`WeaponSkillPressController`**（MC 无关，纯状态机 + 单测）：上升沿 + 战斗模式门控；失败（不可执行且未取消）保留 8 tick 重试预算，对齐 EF `reserveKey` 的 `reserveCounter = 8`；成功/取消清零；玩家/接口不可用 `reset()`。
4. **`ControllEngineMixin` 精简**：只保留 `isKeyDown` HEAD 注入（不再注入 `weaponInnateSkillKeyPressed`、无 `@Shadow`）。ControlFlex 报告动作按住且 EF 仍为共享默认键时让 `isKeyDown(WEAPON_INNATE_SKILL)` 为 true，保证蓄力持续与松手结算不受其它动作清 `isDown` 影响。
5. 旧 `WeaponSkillDispatch` / `WeaponSkillDispatchTest` 删除，由 `WeaponSkillPressController` / `WeaponSkillPressControllerTest` 取代。

## 行为与兼容

- 手柄：按下即发起技能请求（可蓄力技能进入蓄力，按住蓄力、松手释放）；不可执行时重试 8 tick。
- 物理键鼠：ControlFlex 动作未激活时桥接不动作、Mixin 放行，EF 原生鼠标行为（含 GLFW 原始长按判定）不变。
- 手动改绑 EF 键位后桥接仍生效，且混合键位下不再被攻击路径清状态。
- 仍受 EF 战斗模式与武器固有能量约束（创造模式无视能量）。
