# Civil Adventure Wiki (文档与配置手册)

> **当前适用版本 / Target Version**：`civil_adventure 1.5.0alpha`

Welcome to the **Civil Adventure (文礼·地缘对抗生态引擎)** official documentation and configuration wiki.  
欢迎查阅 **Civil Adventure (文礼·地缘对抗生态引擎)** 官方文档与配置指南。

> 🌐 **推荐在线查阅 GitHub 官方 Wiki**：[https://github.com/rumengfangxing/civil_adventure/wiki](https://github.com/rumengfangxing/civil_adventure/wiki)

---

## 📖 Available Documentation / 可用文档

### 1. In-Depth Configuration Guide / 深度配置手册
Comprehensive documentation for Forge configuration, faction datapacks, tactical suppressor configuration, world terminal intelligence sharing, entity stat overrides, and KubeJS integration.  
包含 Forge 主配置、多派系数据包规格、战术压制核心、世界战术情报终端与像素图钉、独立实体数值重载以及 KubeJS 联动事件与 API 的说明。

- 🇨🇳 **[中文版配置手册 (CONFIGURATION_GUIDE_ZH.md)](./CONFIGURATION_GUIDE_ZH.md)**
- 🇬🇧 **[English Configuration Guide (CONFIGURATION_GUIDE_EN.md)](./CONFIGURATION_GUIDE_EN.md)**

---

## 🧭 Quick Navigation / 快速导航

| Section / 章节 | Chinese / 中文 | English / 英文 |
| :--- | :--- | :--- |
| **Forge Common Config** | [一、Forge 主配置文件](./CONFIGURATION_GUIDE_ZH.md#一forge-主配置文件) | [1. Forge Main Configuration](./CONFIGURATION_GUIDE_EN.md#1-forge-main-configuration) |
| **Faction Datapacks** | [二、派系数据包规格](./CONFIGURATION_GUIDE_ZH.md#二派系数据包规格) | [2. Faction Datapack Specification](./CONFIGURATION_GUIDE_EN.md#2-faction-datapack-specification) |
| **Entity Stat Overrides** | [三、独立实体数值数据包](./CONFIGURATION_GUIDE_ZH.md#三独立实体数值数据包) | [3. Independent Entity Attribute Datapack](./CONFIGURATION_GUIDE_EN.md#3-independent-entity-attribute-datapack) |
| **Suppressor & Fuel Data** | [四、压制核心与燃料数据包](./CONFIGURATION_GUIDE_ZH.md#四压制核心燃料数据包) | [4. Suppressor & Fuel Datapack](./CONFIGURATION_GUIDE_EN.md#4-suppressor-fuel-datapack) |
| **Tactical Map & Terminal** | [五、战术大地图 CoreShader 覆层预设](./CONFIGURATION_GUIDE_ZH.md#五战术大地图-coreshader-覆层预设) | [5. Tactical World Map CoreShader Overlay Profiles](./CONFIGURATION_GUIDE_EN.md#5-tactical-world-map-coreshader-overlay-profiles) |
| **KubeJS & API Scripts** | [六、KubeJS 与开发者 API 联动](./CONFIGURATION_GUIDE_ZH.md#六kubejs-与开发者-api-联动) | [6. KubeJS & Developer API Integration](./CONFIGURATION_GUIDE_EN.md#6-kubejs--developer-api-integration) |

---

## 🆕 1.5.0alpha Highlights / 1.5.0alpha 重点变更
- **World Terminal (`civil_adventure:world_terminal`)**：服务端权威持久化的共享战术情报终端，配合 Xaero 大地图终端模式、32KB 分片增量同步与 16 种像素战术图钉。
- **Tactical Suppressor (`civil_adventure:adventure_suppressor`)**：改为按自选镇压条目一次性消耗物品（默认紫水晶碎片），经调谐启动后持续干扰敌对城镇增幅并可在大地图查看范围圈。
- **Hostile Towns & Core Slimming**：精简移除旧版联邦/市政方碑/远方旅客模块（已归档），自然结构默认不再自动确立敌对城镇。
- **Performance & Quiet UX**：非阻塞延迟扫描、柔和半透明地图覆层、战术四角括号/悬停提示卡、无刷屏静默通知。

---

## 📜 License / 许可证说明
- **Mod Core / 模组二进制与代码**: All Rights Reserved (ARR / 保留所有权利)
- **Datapack Assets / 数据包与配置资产**: MIT License（整合包作者可自由引用、修改与定制）

For general gameplay overview, installation guides, and release highlights, visit the [Project README](../README.md) or [CHANGELOG.md](../CHANGELOG.md).  
关于模组的通用玩法介绍、安装指南与更新日志，请参阅 [项目 README](../README.md) 或 [CHANGELOG.md](../CHANGELOG.md)。
