# Changelog

## 1.5.0alpha — 2026-12-27 核心架构瘦身、世界战术终端与压制核心重构

本轮主题：**架构精简 + 世界战术情报终端 + 战术压制核心重构 + 16 像素战术图钉 + 非阻塞性能加固**。

### ✨ 新增功能

#### 1. 世界战术情报终端 (`civil_adventure:world_terminal`)
- 新增服务端权威持久化的共享情报终端方块与存储（`WorldTerminalStorage`），支持团队共享已探明区块与敌对城镇情报。
- 新增 **Xaero 大地图终端模式**（`WorldTerminalMapOverlay` / `WorldTerminalSession`）：在大地图直接切换浏览共享情报层与压制干扰范围圈。
- 新增 **32KB 安全分片增量同步**（`WorldTerminalActionPayload` / `WorldTerminalSyncPayload`），规避大世界封包超限。
- 新增 **16 种像素风格战术图钉图标**（`TacticalPinIcons`）与图钉编辑界面（`TacticalPinEditorScreen`）。

#### 2. 战术压制核心重构 (`civil_adventure:adventure_suppressor`)
- 由“持续燃煤耗材”重构为**按效果一次性消耗 + 调谐启动**机制：默认消耗 `minecraft:amethyst_shard`（每条镇压增幅 `2` 个，封锁蔓延 `4` 个），调谐启动时长 `200` tick（10 秒）后持续维持干扰场。
- 新增专属配置界面（`SuppressorScreen`），自动侦测 `6` 区块（96 格）内的敌对城镇增幅条目并支持自定义勾选镇压目标与封锁蔓延。
- 在 Xaero 大地图上实时绘制活跃压制核心的干扰范围圈。

#### 3. 敌对城镇体系与创造模式物品栏
- 独立解耦的敌对城镇生命周期、锚点规格、方向定义、增幅条目与分值触发器；自然结构默认不再自动确立敌对城镇，避免野外刷出过量城镇。
- 新增专属创造模式物品栏标签页 `civil_adventure_tab`。

### 🔧 优化与修复

- **性能加固 (`1b6cdeb`)**：将 `onChunkLoad` 扫描延迟至 `ServerTick` 分帧处理，结构查询改为非阻塞，消除跑图与进服主线程卡顿。
- **审计修复 (`253aed2`, `fa0f039`)**：修复压制器复制漏洞、锚点安全性、32KB 分片同步、Layer-1 合并、`WorldTerminal` 与 `ZonePolicyMixin` 边界问题。
- **扫描链修复 (`SCAN-01`)**：`AdventureBlockLoader` 正式接入 `AdventureScanner.scanChunkFactions`，修复 `adventure_blocks/*.json` 不计入区块分的断链问题。
- **CityWorld 桥接加固 (`CW-01`)**：4×4 街区探针支持区块卸载自动回收，并使用 `ConcurrentHashMap` 原子操作消除跨线程竞态。
- **大地图 UI 与通知优化**：移除巨型 `DANGER!` 弹窗，改为战术四角括号、菱形图钉与悬停信息卡；移除刷屏聊天广播与吵闹提示音，新增进服 5 秒静默保护期与单玩家 10 秒 HUD 冷却；小地图/大地图默认改为柔和半透明（`alpha = 115`，`map_overlay_opacity = 0.45`）。
- **核心瘦身**：将旧版市政方碑（`TownHall*`）、自由联邦（`federation/*`）、远方旅客（`Traveler*`）与冰封活城（`CityWorldCityStorage`）共 47 个文件完整剥离并归档至独立分支 `archive/v1.4.0-frozen-modules` 与外部目录。

---

## 1.4.0 — 2026-11-15 架构重构与压制特化终审正式版

本轮主题：**全域宏观领地聚类 + 战争迷雾与 CoreShader 战术雷达 + 突击前哨波前扩散 + 形态学抗裂隙闭运算**。

### ✨ 新增核心机制

#### 1. 突击前哨站与同心圆波前扩散（Concentric Wavefront）
- **突击前哨战术定位**：中心区块（$dist = 0$）获得 **$3.0\times$ 压制聚焦倍率**（随距离向外平滑衰减），深入敌后插下即可迅速建立安全立足点。
- **波前扩张推进**：采用欧氏距离同心圆截断（$dist \le R_{wave}$），按 1B 阵地战节奏（每 20 秒外扩 1 个区块），历时 70~90 秒平滑推开展开至最大 4 区块安全庇护所。
- **全域肃清判定对齐**：波前达最大半径且全域无威胁时，才切换为 RUNNING 动画与比较器满格 15 信号。

#### 2. 空间形态学抗裂隙闭运算（Anti-Fissure Gap Infill）
- **根除平行结界墙对峙**：对自然低分河道/空地进行对向夹击或 8-邻域同派系环绕桥接，将其无缝桥接为一个宏观领地，消灭 1 区块宽峡谷裂隙与双重平行结界墙。
- **安全泡排他豁免**：活跃压制核心的安全空腔享有排他保护，严禁被桥接回填。

#### 3. 优雅倒灌回弹（Graceful Inward Rebound / DecayWave）
- **渐进倒灌**：断电、熄火、耗尽燃料或被挖掘拆除时，由服务端接管 `DecayWave`，每 2 秒自外向内平滑收缩 1 圈（历时 8~10 秒）。
- **无缝接管与账目 100% 守恒**：倒灌期重新开机时无缝中断倒灌，完整接管剩余压制量与波前半径，账目绝不泄漏。

#### 4. 战争迷雾与 Xaero 战术渲染联动
- **三层式战争迷雾**：未探明纯黑遮罩 + 动态外边框 + 已探明半透明战术标牌。
- **CoreShader 故障风动效**：自适应着色器驱动动态文字扰动、扫光与故障风效果。
- **宏观连通域聚类**：8-连通成王败寇裁决，众数投票防抖与领地统治更替事件。

### 🔧 性能与底层边界加固
- 底层 4 参数 `setBlock` 拦截与 `ThreadLocal<ArrayDeque>` 容器零分配复用。
- 纯荒野空 Region 短路优化，杜绝无意义渲染轮询。
- 完善区块卸载 (`onChunkUnloaded`) 与纯结构区独立压制。

---

## 1.3.0a — 2026-08-09 开发轮次

本轮主题：**冒险区压制方块（Adventure Suppressor）+ GeckoLib 动画集成**。

### ✨ 新增

#### 冒险区压制方块
- 新方块 `civil_adventure:adventure_suppressor`（冒险区压制方块），手持燃料右键充能、空手右键切换启用/停用
- **燃料系统**（`AdventureFuelLoader`，数据驱动）：
  - 绿宝石 → 1200 tick
  - 绿宝石块 → 12000 tick
  - 燃料表由 `adventure_suppressor_fuel/defaults.json` 配置，支持数据包扩展
- **红石控制**：仅信号变化时覆盖启用状态（右键切换优先，避免反复翻转）；放置时已有信号则立即启用
- **计时器**：启用后倒计时，归零自动停用（计时保留，不丢失）
- **分数压制**：启用期间每隔 `SUPPRESS_INTERVAL`(100) tick 对半径 `SUPPRESS_RADIUS`(4) 区块内的冒险区原始分进行压制（削减 1% + 固定 3.0 分）
- **释放回弹**：停用/方块被移除时，立即回弹该方块贡献的所有压制量（按区块键追踪 `localSuppression`）
- 3/4 格高碰撞箱（对应模型形状）；`getOcclusionShape` 返回空以保留底下方块上表面渲染
- 方块被破坏时掉落本体（loot table），移除时自动释放压制

#### GeckoLib 动画
- 集成 GeckoLib 4.8.4（`build.gradle` + `mods.toml` 前置依赖声明）
- 动画状态机（`AnimTarget`）：
  - 停用 → `idle`（待机）
  - 启用未完全压制 → `overload`（超负荷，快速旋转）
  - 启用已完全压制 → `running`（运转，慢速旋转）
  - 停用→启用：`start` + `running` 过渡动画后进入目标状态
  - 启用→停用：`running` + `start` 过渡动画后回到 `idle`
- 仅状态变化时调用 `setAnimation`（防止每 tick 重置导致抽搐）；`getTick` 在 level 为空时返回缓存值（防止动画时间跳回 0 反复重播）
- 物品栏渲染：`SuppressorBlockItem` 实现 `GeoItem` + BEWLR，方块与物品共用同一动画
- 音效事件占位注册（idle/overload/running/start/close，ogg 待美术提供）

#### 配置项（`suppressor` 分组）
- `percent`（每次压制削减百分比，默认 0.01）
- `fixed`（每次压制削减固定分数，默认 3.0）
- `interval_ticks`（压制动作间隔，默认 100）
- `radius_chunks`（压制影响半径，默认 4）

### 🔧 修复

- 动画文件路径修正：GeckoLib `DefaultedBlockGeoModel` 要求 `animations/block/` 子目录
- 动画键名改为短名（`idle`/`overload`/`running`/`start`/`close`），匹配 GeckoLib `thenPlay` 的精确键匹配
- 关键帧格式扁平化：Blockbench 导出的 `{"post":[...],"lerp_mode":"catmullrom"}` 与 GeckoLib 不兼容，已拍平为纯坐标数组（33 个通道）
- 模型 `visible_bounds` 扩大到 32×20×32，修复视野剔除（frustum culling）导致的闪烁
- 移除 `DetectorItemMixin`（探索器兼容逻辑已由 `AdventureZoneScanner`/`ZonePolicy` 注入取代）

### 🐛 已知问题

- 渲染时出现「静止完整模型 + 动画模型」叠加闪烁：已排查可见包围盒、关键帧格式、动画时间缓存、状态机重置，疑似与模型纹理半透明（约 30% 半透明像素）有关，待用不透明纹理验证
