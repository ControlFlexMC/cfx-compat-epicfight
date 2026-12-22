# cfx-compat-epicfight

ControlFlex ↔ Epic Fight 1.18.2 桥接模组 — 通过 ControlFlex 的 compat 通道把手柄绑定路由给 Epic Fight 18.5.26，同步 Epic Fight 战斗模式为玩家状态，并镜像 Epic Fight 的"鼠标转向→渲染相机"重定向。

[English](README.md)

## 为什么需要这个模组？

Epic Fight 1.18.2（18.5.26）没有 controller-mod SPI。它的 `ControllEngine` 监听 Forge `InputEvent.Key` / `InputEvent.MouseButton` 并读取 `KeyMapping.isDown()` / `consumeClick()`；移动读原版 `LocalPlayer.input`。ControlFlex 1.18.2 能喂到这两条路径，但它内置的 `default/epicfight.json` 仍按 Epic Fight 20.x 编写（键集过时、只开了 `keyMapping` 通道），战斗按键不会触发。

**仅靠 JSON 还剩两个缺口：**

- Epic Fight 的战斗/挖掘模式是内部状态 — ControlFlex 的 `playerState` 条件（`epicfight:battle_mode`）需要桥接模组推送。
- Epic Fight 在动作锁转向时把原版鼠标转向转给渲染相机（`MixinMouseHandler` → `RenderEngine.rotateCameraByMouseInput`），锁敌时丢弃转向。ControlFlex 的直连/平滑直连视角写入会绕过它，因此桥接模组注册 `ICameraLookConsumer` 复刻同一判定。

## 这个模组做了什么？

| 功能 | 实现方式 |
|------|----------|
| **Epic Fight 按键手柄化** | 将 `epicfight.json` 部署到 `config/controlflex/compat/mods/`（整份覆盖 20.x 内置配置），含 18.5.26 键集与 `keyMapping + eventBus` 通道。 |
| **战斗模式状态同步** | 每客户端 tick 轮询 `LocalPlayerPatch.isBattleMode()`，仅变化时推送 `epicfight:battle_mode` 到 ControlFlex。 |
| **相机转向接管** | 实现 `ICameraLookConsumer`：锁转向动作 → 旋转 Epic Fight 渲染相机；锁敌 → 吞掉转向；其余 → 走 ControlFlex 原玩家转向。 |

## 工作原理

```
控制器硬件
  → ControlFlex（原始输入 + 动作绑定，内置 DualInput 移动）
    → compat epicfight.json（keyMapping + eventBus 通道 + screenKeys）
      → Epic Fight 18.5.26（ControllEngine、战斗、移动、技能）
        ↕ battle_mode 玩家状态 / 相机视角消费方
      → cfx-compat-epicfight
```

按键路由本身**不需要 Mixin**。`key.epicfight.weapon_innate_skill` **只走 `keyMapping` 通道**（不勾选 `eventBus`）：按下对应手柄键不会再广播左键的 Forge 鼠标事件，因此不会同时触发 Attack 或其他监听左键的模组。桥接层每 tick 轮询 ControlFlex 动作状态，按下沿直接发起 Epic Fight 的独立键请求（`sendExecuteRequest`），并按 EF 的 reserve 语义重试 8 tick；仅保留一个很小的 `ControllEngine.isKeyDown` Mixin，在蓄力按住期间即使共享鼠标键 0 的按下状态被其他动作清掉也能维持"按住"。物理键鼠（ControlFlex 动作未激活）完全不受影响。

## 前置模组

- **Minecraft** 1.18.2、**Forge** ≥ 40
- **ControlFlex** ≥ 0.9.1（编译期公共 API 0.9.3；运行时接受 API ≥ 0.9.2.5）
- **Epic Fight** ≥ 18.5（按 18.5.26 编译）

## 安装

将模组 JAR 放入 `mods/`，与 ControlFlex 和 Epic Fight 并列。每次启动都会把打包的 `epicfight.json` 按 SHA-1 对齐到 `config/controlflex/compat/mods/`（该目录下手改会被覆盖；本地覆盖请拷到 `compat/user/`）。`compat/mods/` 中残留的 `epicfight_keys.json` 会被删除。

## 绑定提示

- **机动技能**（`key.epicfight.mover_skill`，默认空格）：与**跳跃绑同一手柄键** — 点按跳跃，长按触发机动技能。
- **武器固有技能**（`key.epicfight.weapon_innate_skill`）：绑定任意手柄键（推荐 HOLD 模式）—— 按下即发起武器固有技能请求（可蓄力技能按住蓄力、松手释放）。EF 的战斗模式能量规则仍然生效：生存模式下需要靠普攻命中积攒武器固有能量（创造模式无视）。
- **格挡**（`cfx_compat_epicfight:guard`，ControlFlex 原生动作，列在 Epic Fight 卡片下）：绑定任意手柄键（HOLD；TOGGLE 可切换保持）即可独立于「使用」键进行格挡。EF 1.18.2 从未注册 `key.epicfight.guard`，其 `guardPressed` 也是空实现；动作激活期间桥接层按住原版 `options.keyUse`，走 EF 原生的 `GuardSkill` 格挡链路。需手持带格挡能力的武器（剑/大剑/太刀/长刀/斧等）且不处于硬直状态。
- **技能编辑**（`key.epicfight.skill_gui`）在游戏内可用；**配置键** 已隐藏（`ignoreKeys`）。
- 不提供指南 HUD 清单：ControlFlex 0.9.x 忽略 `config/controlflex/guides/mods/`，并改用新的 `guideHud` 格式。

## 文档

| 文档 | 内容 |
|------|------|
| [方案设计](docs/zh/design.md) | 架构、通道模型、组件职责 |
| [技术实现](docs/zh/implementation.md) | compat JSON 细节、状态桥、相机桥与构建 |

## 许可证

[MIT](LICENSE)
