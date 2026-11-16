# Civil Adventure 1.5.0 — Phase 2 & Phase 3 技术架构与审查全景报告

> **审查定位**：专供架构师、专家评审（如 Gemini 4 / 资深 Minecraft Forge 模组开发者）审阅使用  
> **审查范围**：
> 1. **Phase 2 联邦生态**：市政方碑（`town_hall_monolith`）、村庄共存与 A+B+C 自立门槛、文礼讲台扫描合并、多城镇中心距离豁免、去中心化联邦增益网络。
> 2. **Phase 3 旅客与弹性经济**：远方旅客实体（`TravelerEntity`）、3D 交互式 GUI、三大需求浮动汇率经济模型、大满贯奖励与安保死亡惩罚声望飞轮。
> 3. **视觉与交互重构**：顶部轻量级 HUD 横幅（`DominanceHudOverlay`）、攻城标题迁移、完全杜绝遮挡准星的原版全屏大标题。
> 4. **调试套件**：全功能 `/civil_adventure debug` 工具集与全量诊断导出（Dump）。

---

## 目录
1. [一、 整体架构拓扑与数据流图](#一-整体架构拓扑与数据流图)
2. [二、 Phase 2：联邦生态与村庄共存自立](#二-phase-2联邦生态与村庄共存自立)
3. [三、 Phase 3：远方旅客与弹性需求经济](#三-phase-3远方旅客与弹性需求经济)
4. [四、 视觉与交互重构：顶部极简 HUD 横幅](#四-视觉与交互重构顶部极简-hud-横幅)
5. [五、 深度调试套件与快照导出](#五-深度调试套件与快照导出)
6. [六、 重点评审问题与安全/并发考量 (For Reviewers)](#六-重点评审问题与安全并发考量)

---

## 一、 整体架构拓扑与数据流图

```mermaid
flowchart TD
    subgraph NaturalVillage ["原版与模组自然聚落 (Village)"]
        POI["村民 / 床位 / 工作站 / 钟"] --> BaseCivScore["文礼原生文明分 (自然村庄常态 100.0)"]
        TC["Civillis 讲台城镇中心<br/>(基层行政与供奉)"]
    end

    subgraph Phase2 ["Phase 2: 市政方碑与联邦治理 (Federation)"]
        Monolith["市政方碑 (TownHallMonolithBlock)<br/>记录 baselineCivilScore"]
        
        Monolith --> CoexistCheck{"自立条件三轨校验 (A+B+C)"}
        CoexistCheck -- "① 村民 >= 3 人 (非死城)<br/>② 合并讲台 >= 1 座<br/>③ 繁荣分增量 >= +15.0" --> AnnexOk["宣布立宪自治 (+100 声望)<br/>确立文明领地保护区"]
        CoexistCheck -- "未满足增量" --> Buyout["资金赎买自立 (绿宝石)<br/>工位上限锁12 / 空村5折折旧"]
        
        AnnexOk --> FedNet["自由联邦网络 (FederationStorage)<br/>总文明分 + 总声望驱动影响力"]
        TC -.->|96格自动扫描合并| Monolith
        Monolith -->|Buff聚合池全域共享| FedNet
        FedNet --> SpacingExempt["多讲台城镇中心距离豁免<br/>(严格限定于联邦有效领地内)"]
    end

    subgraph Phase3 ["Phase 3: 远方旅客与弹性经济 (Traveler)"]
        FedNet --> RepScore["联邦总声望 (Reputation)"]
        RepScore -->|声望越高生成越频繁| Spawner["旅客调度器 (TravelerSpawner)"]
        Spawner --> Traveler["远方旅客实体 (TravelerEntity)<br/>4大职业 / 随机外观与品味"]
        
        Traveler --> GUI["3D 交互面板 (TravelerScreen)<br/>左侧 3D 模型 + 3 弹性需求条<br/>右侧 2x2 宽幅商品橱窗 + 翻页"]
        GUI --> ElasticCurve["弹性供需浮动汇率<br/>极度匮乏 300% 溢价 -> 饱和平价 100% -> 过剩压价 50%"]
        
        GUI --> Satisfy{"三大需求全部 100%?"}
        Satisfy -- "是 (大满贯)" --> TripleBonus["+100 联邦声望 + 欢呼信物<br/>(飞轮正向加速)"]
        
        Traveler --> DeathEvent{"遭遇意外遇害死亡?"}
        DeathEvent -- "是" --> DeathPenalty["-100 联邦声望 (安保高压线失速)"]
    end

    subgraph UX ["交互与通知体验 (UX/HUD)"]
        Dominance["地缘易帜 / 霸权确立 / 攻城事件"] --> HUD["顶部极简 HUD 横幅 (DominanceHudOverlay)<br/>双侧主题色自适应标尺 + 平滑缓动展开<br/>彻底取代原版全屏大标题"]
    end
```

---

## 二、 Phase 2：联邦生态与村庄共存自立

### 1. 自然村庄自带 100.0 分的缺陷修复与 A+B+C 门槛
- **问题根因**：Civillis 模组将任何原版村庄结构区块的文明分直接赋为 `1.0`（即 100.0 分）。在旧逻辑下，检测 `civilScore >= 12.0` 会导致任何自然村落（甚至 0 村民的空村）在第 1 天就“已达标”瞬间自立；同时 47 个模组工位又将赎买金拉高到 70 绿宝石，逻辑严重割裂。
- **三轨整合方案 (A + B + C)**：
  1. **方案 A（基线增量制）**：
     - 方碑首次绑定未自立村庄时，持久化记录 `baselineCivilScore`。
     - 共建自立要求：`civilScore >= baselineCivilScore + 15.0`。
  2. **方案 B（讲台行政核心前置）**：
     - 共建自立要求聚落内必须已放置并激活至少 1 座 Civillis 讲台城镇中心（`linkedTcCount >= 1`），让基层讲台行政与宏观方碑治理深度绑定。
  3. **方案 C（常住人口与赎买金防虚高平抑）**：
     - 人口门槛：必须有常住村民 `villagerCount >= 3`。若为 0，UI 直接亮红标 `🥀 荒芜死城 / 无常住村民 (无法自立)`。
     - 赎买金平抑：工位与床位计价上限锁定为 12；无村民空村享受 50% 资产折旧补贴（由 70 绿宝石降至合理的 17 绿宝石）。

### 2. Civillis 讲台扫描合并体系
- 方碑方块实体定期在 96 格半径内扫描 `TownCenterTracker`。
- 自动合并周边所有讲台已激活的 Buff，全量注入本城 Buff 池，并由联邦全域广播。
- 市政阶位由周边最高讲台阶位决定，**方碑本身零升级费**。

### 3. 多城镇中心距离豁免严格限定
- 通过 Mixin 拦截 Civillis 的城镇中心放置与有效性检测。
- 豁免逻辑严格绑定：仅当新旧城镇中心坐标均位于已收编自立的联邦有效势力圈内时，方可豁免距离限制；荒野与未加盟区域严格遵守防刷间距。

### 4. 自由联邦去中心化治理网络
- 联邦抛弃传统中央集权等级制，影响力半径直接由全联邦子城镇的文明分总和与声望总和联合计算。
- 提供子城镇远程接管、跨村庄瞬移监管与全域增益辐射。

---

## 三、 Phase 3：远方旅客与弹性需求经济

### 1. 旅客实体与生成调度
- `TravelerEntity`：继承 `PathfinderMob`，归类于 `MISC`，具备闲逛、向市政方碑靠拢的自主 AI。
- 预设 4 大职业：帝国博学者、行商旅者、宫廷老饕、军火调试者，各自具有偏好的奢侈品回收需求。
- `TravelerSpawner`：服务端 Tick 级调度，根据村落声望等级动态调整来访周期与造访人数（上限 3 人）。

### 2. 3D 交互式 GUI
- 彻底重构为宽幅双栏排版：
  - **左栏**：动态 3D 实体模型，下方垂直排列三大需求条（财富、食物、专属奢侈品），实时显示当前满足百分比与浮动收购倍率。
  - **右栏**：2x2 宽幅商品兑换橱窗，支持翻页（`◀ 1/2 ▶`）、物品提交投递槽、可用积分与玩家背包。
- 完整同步 `SyncedTrade(item, cost, stock)`，杜绝网络幽灵商品。

### 3. 弹性浮动汇率模型
- 依据需求满足度动态浮动收购汇率：
  - `0% ~ 20%` 紧缺：**300% 极度紧缺溢价收购**（飞轮加速启动）
  - `21% ~ 50%` 匮乏：**200% 匮乏求购**
  - `51% ~ 80%` 平稳：**100% 平价收购**
  - `81% ~ 100%` 饱和：**50% 饱和压价/拒收**
- 实现天然的经济弹性调节，杜绝单一物资无限倾销刷分。

### 4. 声望正向飞轮与安保责任
- **大满贯奖赏 (Triple 100%)**：三大需求同时达到 100% 时，触发大满贯通报，+100 联邦声望，并赠予专属信物 `traveler_token`。
- **安保高压线 (Death Penalty)**：旅客若在领地内被怪物击杀或遇害，立即遭受 **-100 联邦声望** 严厉制裁，声望飞轮减速，强化领地安保责任。

---

## 四、 视觉与交互重构：顶部极简 HUD 横幅

### 1. 告别遮挡准星的全屏大标题
- 彻底废除原版 `ClientboundSetTitleTextPacket`。
- 引入专属顶部横幅 `DominanceHudOverlay` 与网络包 `AdventureNotificationPayload`。

### 2. 视觉设计细节
- **屏幕位置**：顶部安全区（`y = 28`），避开十字准星与 Boss 血条。
- **自适应色标**：双侧垂直彩色标尺（仿 Civillis 风格），颜色随派系自适应（感染紫 `#D055FF`、突袭红 `#E53935`、荒野灰 `#9E9E9E` 等）。
- **微动效**：500ms 入场时双侧标尺平滑向外展开 6 像素（`easeOutCubic` 缓动）并淡入；离场 600ms 平滑淡出。
- **半透明胶囊底衬**：35% 透明度极简暗色胶囊，保证在雪原、高亮天空背景下文字高对比清晰可读。
- **统一接入**：地缘易帜广播与攻城突袭脚本 `TitleAction` 均已统一接入此 HUD。

---

## 五、 深度调试套件与快照导出

已注册全套调试指令 `/civil_adventure debug <subcommand>`：
1. `/civil_adventure debug cluster`：实时探查当前区块聚类 ID、统治派系、威胁总分。
2. `/civil_adventure debug siege <trigger|tension <val>>`：调试警戒张力与攻城事件。
3. `/civil_adventure debug town`：诊断最近城镇的基础设施、文明分、基线分、讲台数、赎买金。
4. `/civil_adventure debug federation`：全联邦网络汇总、子城镇状态与全域 Buff 池。
5. `/civil_adventure debug reputation <set|add> <amount>`：调整城镇与联邦声望。
6. `/civil_adventure debug civil_score set <amount>`：设置文明分。
7. `/civil_adventure debug traveler <spawn|triple|kill|clear|points>`：全套旅客生命周期与经济调试。
8. `/civil_adventure debug hud [title] [subtitle]`：一键预览顶部 HUD 横幅。
9. `/civil_adventure debug dump`：**一键导出全量诊断快照至 `logs/civil_adventure_debug_report.md`**，供审查包直接提取。

---

## 六、 重点评审问题与安全/并发考量 (For Reviewers)

请专家在评审时重点审阅以下关键架构与实现点：

1. **A+B+C 门槛的并发与状态一致性**：
   - 在 `TownHallMonolithBlockEntity.scanVillage()` 中，`baselineCivilScore` 的首次初始化是否会在高频多玩家交互或服务端快速重载时产生竞态？
   - 当前的持久化方案在世界维度切换或卸载时能否 100% 保证增量目标不被重置？
2. **多城镇中心距离豁免 (Mixin) 边界安全性**：
   - `FederationSpacingMixin` 拦截 Civillis 讲台距离判定时，如果玩家在联邦边界边缘放置讲台，是否会因坐标取整或边界模糊导致非联邦地块被意外豁免？
3. **旅客网络同步包的带宽与内存开销**：
   - `TravelerSyncPayload` 将完整的 `SyncedTrade`（包含 ItemStack、NBT、库存、价格）下发到客户端，在高频刷新或多玩家同时查看同一商客时，是否有潜在网络负载压力？当前的 `Action.BUY_TRADE` 扣除与服务端校验是否防刷完备？
4. **顶部 HUD 渲染与 Minecraft 帧率平滑度**：
   - `DominanceHudOverlay` 采用基于 `System.currentTimeMillis()` 的绝对时间缓动计算，是否比基于客户端 Tick 的计算更能适应不同的高刷显示器（120Hz/144Hz）？是否存在时钟跳变导致的闪烁风险？
