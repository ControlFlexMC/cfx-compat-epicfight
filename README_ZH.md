# cfx-compat-epicfight

ControlFlex ↔ Epic Fight 1.16.5 桥接模组 — 通过 ControlFlex 的 compat 通道把手柄绑定路由给 Epic Fight 16.6.5，同步战斗模式为玩家状态，并镜像 Epic Fight 的“鼠标转向→渲染相机”重定向。

[English](README.md)

## 为什么需要这个模组？

Epic Fight 16.6.5 没有 controller-mod SPI。它的 `ControllEngine` 监听 Forge `InputEvent.KeyInputEvent` / `InputEvent.MouseInputEvent`，并用 `ControllEngine.isKeyDown(KeyBinding)`（直接轮询 GLFW）判断按键状态；移动读原版 `player.input`。ControlFlex 内置的 `epicfight.json` 按 20.x 键集编写，因此在 16.6.5 上战斗按键与 tooltip 都无法用手柄触发。

**仅靠 compat JSON 还剩三个缺口：**

- **武器特殊技能**（`key.epicfight.weapon_special_skill`）默认与攻击共用鼠标键 0；Epic Fight 的 `SpecialAttackKeyMapping` 在 Forge 事件路径会拒绝这个共享输入，独立键分支也走不到。桥接层改为轮询 ControlFlex 动作并自行发起执行请求。
- **原始 GLFW 按键状态**：`ControllEngine.isKeyDown` 不读 `KeyBinding.isKeyDown()`，手柄的合成输入对它不可见（影响攻击长按、潜行闪避与武器特殊技能 tooltip）。一个单方法 Mixin 在对应 ControlFlex 动作激活时让它返回 true。
- **战斗模式与相机**：战斗/挖掘模式是 `PlayerPatch` 内部状态（需要推送 `epicfight:battle_mode` 给 ControlFlex 的 `playerState` 条件）；锁转向动作会把鼠标转向交给渲染相机（`MixinMouseHelper` → `RenderEngine.setCameraRotation`）。桥接层每 tick 变更时推送状态，并注册 `ICameraLookConsumer` 复刻这一重定向。

## 这个模组做了什么？

| 功能 | 实现方式 |
|------|----------|
| **Epic Fight 按键手柄化** | 将 `epicfight.json` 部署到 `config/controlflex/compat/mods/`（整份覆盖 20.x 内置配置），含 16.6.5 键集、单键通道与两条提示。 |
| **武器特殊技能** | `weapon_special_skill` 只用 `keyMapping`（不广播共享左键 Forge 事件）。桥接层轮询 ControlFlex 动作，按下沿调用 `SkillContainer.sendExecuteRequest(patch, packets)`，按 EF 的 `reserveCounter` 预算重试 8 tick，发送排队数据包并锁定快捷栏。 |
| **独立格挡动作** | `cfx_compat_epicfight:guard`（经 `cfxActions` 归属到 Epic Fight 卡片）激活时按住原版 `keyBindUseItem`，走 `startUseItem → RightClickItem → GuardSkill`；独立于使用键。 |
| **仅战斗模式的攻击动作** | `cfx_compat_epicfight:attack`（Epic Fight 卡片，仅战斗模式生效）在按下沿通过 Mixin Invoker 调用 EF 原生 `ControllEngine.attackKeyPressed`；按住期间 `isKeyDown` Mixin 报告攻击键按住，因此点按松手触发普通/空中攻击，共享键长按触发武器特殊技能；不广播 Forge 左键事件。 |
| **战斗模式状态** | 每客户端 tick 轮询 `LocalPlayerPatch.isBattleMode()`，变化时推送 `epicfight:battle_mode`。 |
| **相机支持** | `ICameraLookConsumer`：锁转向且未骑乘可跳坐骑 → `RenderEngine.setCameraRotation(pitch, yaw)`；其余情况若 EF 相机已锁定则解锁，并让 ControlFlex 转动玩家。 |
| **Tooltip** | `key.epicfight.show_tooltip` 放在 `screenKeys`；`isKeyDown` Mixin 在 ControlFlex GUI 动作激活时报告按住。 |

## 前置模组

- **Minecraft** 1.16.5、**Forge** ≥ 36（使用 UniMined 1.4.1 按 36.2.42 编译）
- **ControlFlex** ≥ 0.9.1（编译期公共 API 0.9.3，Java 8 字节码）
- **Epic Fight** ≥ 16.6（按 16.6.5 编译）

## 安装

将模组 JAR 放入 `mods/`，与 ControlFlex 和 Epic Fight 并列。每次启动都会把打包的 `epicfight.json` 按 SHA-1 对齐到 `config/controlflex/compat/mods/`（该目录下手改会被覆盖；本地覆盖请拷到 `compat/user/`）。`compat/mods/` 中残留的 `epicfight_keys.json` 会被删除。

## 绑定提示

- **切换战斗/挖掘模式 / 闪避 / 武器特殊技能**：绑定任意手柄键（默认通道 `keyMapping` + `eventBus`；武器特殊技能为 `keyMapping` + 桥接层）。
- **武器特殊技能**：绑定任意手柄键（推荐 HOLD）。技能保持默认共享键位时，战斗中长按攻击也会触发；独立手柄键由桥接层处理。
- **技能编辑**（`key.epicfight.skill_gui`）：仅 `keyMapping`；Epic Fight 通过 `consumeClick` 轮询。
- **格挡**（`cfx_compat_epicfight:guard`）：绑定任意手柄键（HOLD；TOGGLE 可切换保持）。需手持带格挡能力的武器（剑/大剑/太刀/长刀/斧等）且不处于硬直。
- **攻击**（`cfx_compat_epicfight:attack`）：仅战斗模式有效。绑定任意手柄键（推荐 HOLD）—— 点按松手触发普通/空中攻击，共享键长按触发武器特殊技能。不要与 ControlFlex 内置「攻击」绑在同一个手柄键上；挖矿模式与原版攻击请继续用内置 `attack`。
- **显示技能提示**（`key.epicfight.show_tooltip`）：屏幕层动作；在背包界面按住时显示武器特殊技能提示。
- Epic Fight 16.6.5 没有 `mover_skill`、`lock_on`、`weapon_innate_skill` 键位，因此不列出。
- 不提供指南 HUD 清单：ControlFlex 0.9.x 忽略 `guides/mods/`。

## 文档

| 文档 | 内容 |
|------|------|
| [方案设计](docs/zh/design.md) | 架构、通道模型、组件职责 |
| [技术实现](docs/zh/implementation.md) | compat JSON 细节、桥接层、Mixin 与构建 |

## 许可证

[MIT](LICENSE)
