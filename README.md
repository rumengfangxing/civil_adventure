# Civil Adventure (文礼·地缘对抗生态引擎)

[![Minecraft](https://img.shields.io/badge/Minecraft-1.20.1-brightgreen.svg)](https://minecraft.net/)
[![Forge](https://img.shields.io/badge/Forge-47.2.0+-blue.svg)](https://files.minecraftforge.net/)
[![Java](https://img.shields.io/badge/Java-17-orange.svg)](https://www.oracle.com/java/)
[![Version](https://img.shields.io/badge/Version-1.5.0alpha-orange.svg)](https://github.com/rumengfangxing/civil_adventure/releases)
[![Civillis](https://img.shields.io/badge/Requires-Civillis_2.0.1+-purple.svg)](https://www.curseforge.com/minecraft/mc-mods/civillis)
[![Mod License](https://img.shields.io/badge/Mod-ARR-red.svg)](LICENSE.txt)
[![Datapacks License](https://img.shields.io/badge/Datapacks-MIT-brightgreen.svg)](https://opensource.org/licenses/MIT)

> **Civil Adventure** 是一款针对 Minecraft 1.20.1 Forge 平台的高性能**多派系地缘对抗、敌对城镇与战术情报引擎**。  
> 本模组在 **Civillis (文礼)** 的基础上重构升级为完全数据驱动的生态割据系统，提供 8-连通宏观领地聚类、解耦式敌对城镇生命周期、战术干扰压制核心、世界战术情报终端以及 Xaero's 地图战术覆层与 16 种像素图标图钉。

> **1.5.0alpha 测试版提示**：本版本已完成核心架构瘦身（专注冒险区与敌对城镇主线，移除并归档旧版联邦/市政方碑/远方旅客模块），并新增世界情报终端、战术压制核心配置界面与大地图终端模式。欢迎反馈兼容性与数值平衡建议。

---

## 📖 官方文档与配置 Wiki / Documentation & Wiki

本模组提供中英文双语配置与数据包开发手册：

- 🌐 **[GitHub 官方 Wiki 主页 (Official Wiki)](https://github.com/rumengfangxing/civil_adventure/wiki)**
- 🇨🇳 **[中文版深度配置手册](./wiki/CONFIGURATION_GUIDE_ZH.md)**
- 🇬🇧 **[English In-Depth Configuration Guide](./wiki/CONFIGURATION_GUIDE_EN.md)**
- 📝 **[更新日志 (CHANGELOG.md)](./CHANGELOG.md)**

---

## 🌟 核心特性（1.5.0alpha）

### 1. 🌐 多派系地缘割据与 8-连通宏观领地 (Multi-Faction Geopolitics)
- **数据驱动多派系对抗**：内置真菌感染（`fungal`，兼容 Spore / Biomancy）与灾厄诡厄（`illager`，兼容 Goety 等）派系配置，支持通过数据包自由新增派系。
- **8-连通域泛洪聚类 (8-Connected BFS)**：相邻危险方块与结构自动聚合为统一宏观领地，按总分裁决主导派系，未被污染的荒野与海洋自然隔离。
- **每结构独立分值与永久肃清**：结构分值独立追踪并存入世界 `SavedData`；肃清后不再产生“僵尸冒险区”。
- **全局方块权重扫描**：统一接入 `adventure_factions/*.json` 与 `adventure_blocks/*.json` 权重，破坏/放置危险方块后经防抖冷却自动重算。

### 2. 🏰 解耦式敌对城镇与事件系统 (Hostile Towns & Siege Events)
- **独立城镇记录与生命周期**：支持自定义城镇锚点（`TownAnchor`）、方向定义（`TownDirectionDef`）、增幅条目（`TownBuffEntry`）与分值触发器（`TownScoreTrigger`）。
- **自然结构不自动立城**：`1.5.0alpha` 起自然生成结构默认不会自动建立敌对城镇，避免野外刷出过量城镇；可通过指令 `/civil_adventure town` 或事件脚本按需创建与管理。
- **多探针与动作引擎**：内置空间探针（`siege/probe/`）与 12 类可执行动作（刷怪、特效、药水、放置结构、命令、KubeJS 事件等）。

### 3. 🛡️ 战术压制核心 (Tactical Adventure Suppressor)
- **按效果一次性消耗 + 调谐启动**：`civil_adventure:adventure_suppressor` 现改为**按选定镇压条目一次性扣除消耗品**（默认 `minecraft:amethyst_shard`），经过调谐启动时长（默认 `200` tick / 10 秒）后持续维持干扰场，不再按时间持续燃烧燃料。
- **专属配置界面 (`SuppressorScreen`)**：右键打开界面，自动侦测半径内（默认 `6` 区块 / 96 格）的敌对城镇增幅条目，可自由勾选要镇压的目标增幅以及开关“封锁蔓延”。
- **大地图干扰范围圈与 GeckoLib 4 动画**：在 Xaero 大地图上实时显示压制干扰半径圈，方块与物品共用 GeckoLib 4 动画模型。

### 4. 🖥️ 世界战术情报终端与 Xaero 地图终端模式 (World Terminal)
- **新增功能方块 (`civil_adventure:world_terminal`)**：服务端权威持久化的共享情报终端（`WorldTerminalStorage`），支持多人/团队协同录入与同步探索情报。
- **32KB 安全分片增量同步**：客户端录入本地情报与下载远端数据时按批分片传输，规避大世界封包上限问题。
- **Xaero 大地图终端模式 (`WorldTerminalMapOverlay`)**：直接在大地图上以战术覆层浏览已录入区块、敌对城镇、压制器范围圈，并配备 **16 种像素风格战术图钉图标**（`TacticalPinIcons` + `TacticalPinEditorScreen`）。

### 5. 🛰️ Xaero's 地图战术渲染与克制 HUD 提示
- **清爽战术视觉**：移除旧版遮挡视野的巨型 `DANGER!` 弹窗，改为战术四角括号、菱形图钉、悬停信息提示卡与柔和半透明遮罩（默认小地图 `alpha = 115`，大地图 `map_overlay_opacity = 0.45`）。
- **静默克制通知**：移除刷屏聊天广播与吵闹提示音，新增进服 5 秒静默保护期与单玩家 10 秒 HUD 冷却。
- **专属创造模式物品栏**：新增独立创造标签页 `civil_adventure_tab`。

### 6. ⚡ 性能与稳定性加固
- **非阻塞区块加载调度**：将 `onChunkLoad` 扫描延迟至 `ServerTick` 分帧执行，结构查询全程非阻塞，杜绝进服/跑图卡死。
- **调色板快筛与防抖聚合**：基于 `LevelChunkSection.maybeHas(...)` 快速跳过空白切片，配合 `ChunkCoordPacker` 无对象打包与 `recalc_cooldown_ticks` 防抖。
- **并发与卸载清理**：CityWorld 4×4 街区探针采用原子 `ConcurrentHashMap` 更新并在区块卸载时自动回收内存。

---

## 🛠️ 安装与环境依赖

| 组件 | 最低要求 | 推荐配置 | 说明 |
| :--- | :--- | :--- | :--- |
| **Minecraft** | `1.20.1` | `1.20.1` | 稳定正式版 |
| **Minecraft Forge** | `47.2.0` | `47.2.0`+ | 模组加载器 |
| **Java** | `Java 17` | `Java 17 (64-bit)` | 运行环境 |
| **Civillis (文礼)** | `2.0.1` | 最新稳定版 | **必须核心前置** |
| **GeckoLib 4** | `4.8.x` | 最新 1.20.1 版 | **必须前置**（压制核心动画渲染） |
| **Xaero's Minimap** | 推荐安装 | 最新版 | 软前置，提供独立派系色块雷达 |
| **Xaero's World Map** | 推荐安装 | 最新版 | 软前置，提供战术覆层、终端模式与像素图钉 |
| **CityWorld** | 可选 | CityWorld-ReForged | 软前置，提供 4×4 废墟街区探针联动 |
| **KubeJS** | 可选 | 6.x | 软前置，监听地缘与围攻事件 |

---

## 💻 常用指令与开发者 API

### 常用指令
- `/civil_adventure town create|list|delete` — 创建、查看或删除敌对城镇
- `/civil_adventure debug cluster|siege|dump|hud` — 调试宏观聚类、围攻事件、区块数据与 HUD 表现

### KubeJS / Java 事件与 API
```javascript
// kubejs/server_scripts/geopolitics.js
ForgeEvents.onEvent('civil_adventure.faction.event.FactionDominanceChangeEvent', event => {
    let level = event.getLevel();
    let chunkPos = event.getChunkPos();
    let newDom = event.getNewDominantIndex();
    if (newDom === -1) {
        level.tell(`§e[战报] 坐标 (${chunkPos.x * 16}, ${chunkPos.z * 16}) 的敌对生态已被肃清！`);
    }
});
```

```javascript
let api = Java.loadClass('civil_adventure.api.AdventureAPI');
let cluster = api.getClusterAt(player.level, player.blockPosition());
if (cluster != null && cluster.hasDominance()) {
    player.tell(`当前身处 [${cluster.getDominantFaction().id()}] 领地`);
}
```

---

## 📂 代码架构简览

```text
src/main/java/civil_adventure/
├── CivilAdventureMod.java               // 模组主类、网络通道、事件总线、创造标签页
├── api/AdventureAPI.java                // 对外公开 API
├── block/
│   ├── AdventureSuppressorBlock*.java   // 战术压制核心方块、实体与 GeckoLib 物品
│   └── WorldTerminalBlock*.java         // 世界战术情报终端方块与实体
├── client/
│   ├── AdaptiveMapOverlayRenderer.java  // Xaero 战术覆层、四角括号、图钉与悬停卡
│   ├── WorldTerminalSession.java        // 终端会话与同步状态
│   └── gui/                             // SuppressorScreen, WorldTerminalScreen, TacticalPinEditorScreen, DominanceHudOverlay
├── cluster/                             // MacroCluster & 8-方向 BFS 聚类管理器
├── compat/                              // CityWorldCompat & 4×4 非阻塞街区探针桥接
├── config/AdventureConfig.java          // Forge common 配置
├── core/ChunkCoordPacker.java           // 无对象 long <-> (cx, cz) 打包工具
├── data/                                // 独立实体权重与压制燃料加载器
├── entity/EntityFactionTagManager.java  // 生物地缘强化与防抖租约
├── faction/                             // 派系定义、城镇规格与事件
├── mixin/                               // Civillis 与 Xaero 地图注入
├── network/                             // 分片增量同步、压制配置、终端与 HUD 网络包
├── override/                            // 每结构分值追踪与永久肃清存储
├── score/                               // AdventureBlockLoader, Scanner & ScoreService
├── siege/                               // 敌对城镇生命周期、探针与 12 类围攻动作引擎
└── terminal/                            // WorldTerminalStorage & 16 种像素战术图钉
```

---

## 📜 许可证 (License)

* **模组核心代码与二进制 (Mod Code & Binaries)**：采用 **All Rights Reserved (ARR / 保留所有权利)**，详情参阅 [LICENSE.txt](LICENSE.txt)。
* **数据包配置与资产 (Datapack Assets & Configurations)**：采用 **[MIT License](https://opensource.org/licenses/MIT)** 开源，整合包作者可自由引用、修改与再分发 `adventure_factions`、`adventure_blocks`、`adventure_entities`、`adventure_siege_events`、`adventure_suppressor_fuel` 及 KubeJS 联动脚本。
