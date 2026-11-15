# Civil Adventure 1.5.0 — 地缘政治、敌对攻城反扑与城镇引擎代码审查报告
# Code Architecture & Review Specification for Gemini 4

> **模块定位**：Minecraft 1.20.1 Forge / NeoForge 兼容地缘政治与动态领地引擎  
> **审查对象**：`civil_adventure 1.5.0-alpha` 阶段研发成果及后续 2.0 路线图  
> **打包时间**：2026-11-15  
> **审查目标**：评估并发线程安全、世界区块性能、空间探针与动作管线设计合理性、非方块脱离结构城镇机制、以及后续联邦与弹性经济路线的可行性。

---

## 目录
1. [项目背景与设计哲学](#一项目背景与设计哲学)
2. [已落地第一阶段核心架构 (Phase 1 Architecture)](#二已落地第一阶段核心架构)
   - 2.1 空间感知探针系统 (Spatial Probes)
   - 2.2 原生结构放置引擎 (`place_structure` 与 `StructurePositioner`)
   - 2.3 结构脱离型自定义城镇存储 (`CustomTerritoryStorage` & `SavedData`)
   - 2.4 警戒张力与攻城事件状态机 (`HostileTerritoryNode` & `Debounce`)
   - 2.5 核心 Bug 修复与区块聚类候选注入 (`rebuildClusters` 闭环)
3. [待审查的后续路线图 (Phases 2 ~ 4 Roadmap)](#三待审查的后续路线图)
   - 3.1 模块二：市政方碑与城镇阶位演进 (`TownHallMonolithBlock`)
   - 3.2 模块三：联邦治理网络与防垫分机制
   - 3.3 模块四：动态旅客实体、3D 弹性供需交易与声望飞轮
4. [给 Gemini 4 的专项技术审查清单 (Review Questions)](#四给-gemini-4-的专项技术审查清单)
5. [测试与验证指南 (In-Game Verification Guide)](#五测试与验证指南)

---

## 一、项目背景与设计哲学

`civil_adventure` 是基于 Minecraft 1.20.1 Forge 开发的宏观地缘政治与危险度平衡模组，衍生并深度重塑了 Civillis 算法。模组核心机制包括：
1. **宏观聚类算法 (Macro Clustering)**：根据区块危险度/文明分实时聚类成战略势力区，在 Xaero's Minimap / WorldMap 上绘制动态势力范围与战术标。
2. **压制核心机制 (Suppression Core)**：玩家放置压制仪，向周边区域发射定向压制波，削减敌对威胁分以收复失地。
3. **双重开源/专有许可证机制**：核心算法与地缘代码保留所有权利，数据包与资产使用 MIT 许可。

在 1.5.0 版本中，我们引入了**非被动、动态响应的敌对据点生态**：敌对势力不再只是死板的分数背景板，而是具备**警戒张力反扑 (Siege Engine)**、**地缘探针感知 (Spatial Probes)**、**智能结构扩张 (Smart Structure Placement)** 以及**脱离实体方块绑定的独立城镇 (Detached Custom Towns)**。

---

## 二、已落地第一阶段核心架构

### 2.1 空间感知探针系统 (`civil_adventure.siege.probe`)
为让攻城反扑与敌对扩张具备“战术智慧”，设计了无副作用、只读评估的探针系统：
* **`ProbeContext` & `ProbeResult`**：传递世界上下文与聚类中心，输出评估布尔值及动态宏占位符（如 `{probe.nearest_suppressor_x}`, `{probe.nearest_player_name}` 等）。
* **已实现的 6 类探针**：
  1. `SuppressorProbe`：扫描指定半径内的压制核心，返回最近压制器坐标与活跃状态。
  2. `PlayerThreatProbe`：统计玩家数量、最近玩家坐标、最低血量及是否处于飞行/鞘翅状态。
  3. `ForceBalanceProbe`：评估领地内友军 vs 敌军/玩家数量比例，计算兵力均衡度。
  4. `MacroZoneProbe`：扫描周边宏观聚类，计算邻近势力类型、震中距离及归属。
  5. `CivilizationRadarProbe`：检测是否逼近人类/文明领地，提供蚕食扩张倾向。
  6. `GeoBlockProbe`：测量地表平均 Y 高度、露天光照及指定危险方块数量。

### 2.2 原生结构放置引擎 (`place_structure` 与 `StructurePositioner`)
完全淘汰高延迟、不可控的 `/place` 原版指令，采用纯 Java NBT 级底层结构放置：
* **`StructurePositioner` 智能定位算法**：
  - `forward_expansion`：沿聚类前进矢量前突（如母巢向文明区推移）；
  - `surface_snap`：自动利用高度图 (`Heightmap.Types.MOTION_BLOCKING_NO_LEAVES`) 贴合地表；
  - `radial_ring`：围绕中心据点按指定步进和半径环形布设前哨哨塔；
  - `near_probe`：直接锚定在探针探测到的战术点（如压制仪旁、玩家落脚点）。
  - **平整地形光线投射**：内置 $3\times 3$ 采样平整度方差校验，避开垂直峭壁与深海坑洼。
* **`PlaceStructureAction` 放置特性**：
  - 通过 `StructureTemplateManager.getOrCreate()` 高速加载 `.nbt` 结构。
  - 支持 `BlockRotProcessor(integrity)` 实现侵蚀破损度。
  - 自动清理覆盖植被 (`isAir() || isReplaceable()`)，避免草叶阻挡方块生成。
  - **自动注入地缘分**：结构放置成功后，自动根据结构长宽高计算威胁分，直接调用 `AdventureScoreService.addRawScore()` 注入对应区块，形成地缘闭环。

### 2.3 结构脱离型自定义城镇存储 (`CustomTerritoryStorage`)
传统 Civillis 强依赖地面的特定物理方块（如母巢方块或村庄钟），无法凭空划分领地。
* **`CustomTerritoryRecord`**：记录唯一 `id`、归属派系 `faction`、中心 `center (BlockPos)`、覆盖半径 `radiusChunks`、基础权重分 `baseScore`、创建时间与元数据。
* **`CustomTerritoryStorage` (`SavedData`)**：
  - 随世界持久化存储在 `data/civil_adventure_custom_territories.dat`。
  - 提供 `AdventureAPI.createTown()`、`removeTown()`、`getAllTowns()`。
  - **圆形欧几里得覆盖判断**：`dx * dx + dz * dz <= r * r`，相比方形切片更自然。
* **指令接口**：
  - `/civil_adventure town create <faction> <name> [pos] [radius] [score]`（采用 `ResourceLocationArgument.id()`，支持派系 Tab 补全）。
  - `/civil_adventure town delete <name>`。
  - `/civil_adventure town list`。

### 2.4 警戒张力与攻城事件状态机 (`HostileTerritoryNode` & `Debounce`)
* **`HostileTerritoryNode`**：依附于宏观聚类质心的轻量级逻辑对象。
  - 阶位评估：Tier 1 ($<500$ 分)、Tier 2 ($500 \sim 2000$ 分)、Tier 3 ($>2000$ 分)。
  - **张力累积模型**：玩家通过压制仪扣除威胁分时，触发 `accumulateTension(scoreDeducted * multiplier)`。
  - **防抖锁死期 (Debounce Lockout)**：触发反扑后，张力清零，进入 3600 ~ 6000 ticks (3~5分钟) 强制冷却，杜绝连环刷怪雪崩。
* **数据包驱动**：
  - 路径：`data/<namespace>/adventure_siege_events/*.json`。
  - 支持前置探针条件（`conditions`）与复合动作管线（`actions`）。
  - 内置提供真菌母巢爆发、前哨扩张、反压制突袭、灾厄集结 4 套预设。

### 2.5 核心 Bug 修复与区块聚类候选注入 (`rebuildClusters` 闭环)
* **现场问题**：用户通过指令创建虚拟城镇后，底图和探测器无法识别该区域（显示“荒野/无统治”）。
* **根因定位**：`AdventureScoreService.rebuildClusters` 原逻辑只遍历物理有方块的 `rawMap`。如果是在空旷平原创建城镇，该区域区块从未在 `rawMap` 登记过，聚类计算直接跳过了这些区块。
* **解决方案**：在 `rebuildClusters()` 启动时，主动查询 `CustomTerritoryStorage.get(level).getAll()`，根据覆盖半径将所有圆形范围内的区块注入 `rawMap`（占位空浮点数组），确保聚类引擎计算有效分数并同步给 Xaero 地图渲染。

---

## 三、待审查的后续路线图 (Phases 2 ~ 4 Roadmap)

### 3.1 模块二：市政方碑与城镇阶位演进 (`TownHallMonolithBlock`)
* **市政方碑方块实体**：作为人类/中立城镇的核心图腾。
* **三级进阶机制**：
  - Tier 1（定居点）：半径 4 区块，提供村民 10% 交易折扣；
  - Tier 2（繁荣镇区）：半径 8 区块，20% 折扣，吸引初级流浪旅客；
  - Tier 3（邦联首府）：半径 16 区块，30% 折扣，解锁高级旅客与防务哨兵。
* **村民地缘联动**：利用 Forge `VillagerTradesEvent` 或 `PlayerInteractEvent.EntityInteract`，动态应用基于当前区块文明阶位的价格乘数。

### 3.2 模块三：联邦治理网络与防垫分机制
* **多方碑互联 (Federation Graph)**：相邻文明据点可通过“结盟契约”建立联邦，共享防御 Buff 与视野。
* **防刷分/防膨胀衰减公式**：
  为避免玩家通过密集堆砌建筑/压制仪无限刷高文明分，引入双曲饱和函数：
  $$S_{effective} = S_{raw} \cdot \left(1 - \alpha \cdot \frac{N_{nodes}}{N_{nodes} + K}\right)$$
* **动态赎买 (Dynamic Buyout)**：中立城镇允许玩家耗费特定稀有资产建立特许权，和平吞并为联邦领地。

### 3.3 模块四：动态旅客实体、3D 弹性供需交易与声望飞轮
* **`TravelerEntity`**：程序化生成的探险旅行商人，携带个性化旅行外观、背包与需求清单。
* **3D 自定义交易 GUI**：
  - 动态渲染旅客 3D 模型；
  - 展示三大核心需求条：财富需求（矿物/金币）、生存补给（熟食/药水）、异域特产；
  - **弹性供需曲线 (Elastic Pricing Curve)**：
    当玩家单日大量抛售同一种物品时，满意度递减，价格从 300% 溢价跌落至 50% 甚至拒收。
* **声望正向飞轮 (Reputation Flywheel)**：
  - 满足全部需求触发“大满贯”，给予城镇大量联邦声望；
  - 旅客在领地内若被怪物杀害，严重扣除领地声望并触发数天冷清期（安保责任机制）。

---

## 四、给 Gemini 4 的专项技术审查清单

请 Gemini 4 针对本代码包进行全面审查，重点关注以下 5 个维度：

### 1. 并发与线程安全性 (Concurrency & Thread Safety)
- `AdventureScoreService` 在主线程与异步任务间的数据共享：`chunkScores` 采用 `ConcurrentHashMap<ResourceLocation, ConcurrentHashMap<Long, float[]>>`，但在 `rebuildClusters` 中注入自定义城镇区块时是否存在竞态？
- `CustomTerritoryStorage` 继承自 `SavedData`，在主线程读写时的锁粒度是否充足？

### 2. 区块加载与世界生成边缘安全 (World Safety & Unloaded Chunks)
- `PlaceStructureAction` 中调用 `template.placeInWorld(level, targetPos, ...)` 时，若计算出的目标点位于未加载区块，是否会触发阻塞式主线程卡顿（Chunk Loading Deadlock）？
- `StructurePositioner` 的平整度地表探测是否需要显式检查 `level.isLoaded(pos)`？

### 3. 性能损耗评估 (Performance & Tick Throttling)
- 探针系统（如 `GeoBlockProbe` 和 `PlayerThreatProbe`）若在高频压制扣分下被多次触发，是否存在实体/方块迭代开销过大的问题？目前的防抖锁（Debounce Lockout）是否足以消除性能毛刺？
- `AdventureScoreService.rebuildClusters` 遍历所有自定义城镇并进行圆形距离计算的复杂度是否在超大地图（几百个城镇）下保持可接受？

### 4. 游戏机制与反作弊/防作死 (Game Balance & Edge Cases)
- 玩家是否可以通过快速反复放置/拆卸压制仪，频繁触发张力计算造成事件风暴？（如何强化防刷机制？）
- 跨维度城镇支持：当玩家在下界或末地执行 `/civil_adventure town create` 时，坐标与地图渲染是否天然隔离无污染？

### 5. 架构可扩展性与代码品味 (Architecture & Code Quality)
- 动作管线 `ActionRegistry` 与探针管线 `ProbeRegistry` 是否具备足够的解耦度？
- 与 KubeJS、CraftTweaker 或数据包外部扩展的契合度是否足够自然？

---

## 五、测试与验证指南

### 1. 编译命令 (离线构建)
```powershell
./gradlew.bat build --offline
```
构建产物位于：`build/libs/civil_adventure-1.4.0.jar`。

### 2. 游戏内快捷测试流程
1. 进入测试世界，执行创建自定义中立/敌对城镇：
   ```mcfunction
   /civil_adventure town create civil_adventure:fungal "Alpha_Hive" ~ ~ ~ 8 6000
   ```
2. 查看当前列表：
   ```mcfunction
   /civil_adventure town list
   ```
3. 打开 Xaero's 小地图与大地图：
   - 观察当前坐标是否立即渲染出半径为 8 个区块的真菌暗紫/猩红势力圈。
   - 手持地缘探测器（Detector）右键地面，验证威胁分是否正确显示为 $6000$ 且归属 `civil_adventure:fungal`。
4. 在该城镇附近放置压制仪，加入压制燃料开始脉冲压制：
   - 观察压制波扣除分数时，后台是否输出 `[HostileTerritoryNode] Alert tension accumulated`。
   - 当张力累积至 100% 时，观察是否触发对应攻城事件或前哨结构生成，并进入冷却防抖。
