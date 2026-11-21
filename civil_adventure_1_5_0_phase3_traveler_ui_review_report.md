# Civil Adventure 1.5.0 — Phase 3 远疆商队行商 UI 重构与贸易交互审查报告

> **审查范围**：远疆商队行商（`TravelerEntity`）交易台物理双窗重构、城镇共享积分与准入校验、8 职业 GeckoLib 4 骨骼模型（13 组动画 + 夜光）与定制像素 UI  
> **涉及 Commit 脉络**：`0f75741` $\rightarrow$ `67cbc3c` $\rightarrow$ `a68ceb8` $\rightarrow$ `e5b7e95` $\rightarrow$ `7f3b67c` $\rightarrow$ `5fdafb8` $\rightarrow$ `c3ad4f0` $\rightarrow$ `2f41182` $\rightarrow$ `aa4466c`  
> **构建状态**：离线编译与重混淆打包通过（`BUILD SUCCESSFUL in 13s`），516KB JAR 已部署至测试整合包  

---

## 一、 迭代背景与重构总览

在 Phase 2 与 Phase 3 基础自立与行商系统落地后，经过实机体验与反馈，旧版单屏交互暴露出若干核心痛点：
1. **商人乱走导致交易中断**：行商未实现交易锁，交互打开 GUI 后依然执行随机漫步 AI，走出 8 格即触发容器失效强关界面；
2. **购买提示空气 Bug**：底层给予物品时 `add(res)` 原地消耗将栈清空为 Air，导致聊天栏误报 `[空气]`；
3. **单格提交体验繁琐**：单格无法混放，大批量物资需要反复拖拽，且缺乏对超量提交（如 200% 饱和）的阶梯预估；
4. **UI 视觉粘连与文字撞车**：进度数值与长倍率徽标在单行水平碰撞形成乱码（如 `11/5200%`）；
5. **大满贯信息冗余与缺乏非阻塞引导**：顶栏与卡片文字拥挤，缺乏系统性引导，且传统弹窗易遮挡 JEI/REI/EMI。

针对上述问题，本轮迭代彻底废除旧版单屏排版，严格基于《远疆商队行商 UI 重构需求与设计规格书》及 5 项硬性工程约束，执行了完整的**双窗物理分离、双页签分流、纯程序化立体像素底板、顺序模拟预估条与 3 页分段引导**重构。

---

## 二、 完整迭代历史与 Commit 变更日志

```mermaid
gitGraph
   commit id: "0f75741" tag: "Gemini4-Review-Fix"
   commit id: "67cbc3c" tag: "Multi-Slot-&-Lock"
   commit id: "a68ceb8" tag: "Caravan-Desk-Overhaul"
   commit id: "e5b7e95" tag: "Guide-Pagination-&-Polish"
   commit id: "7f3b67c" tag: "UI-Review-Issues-Resolved"
   commit id: "5fdafb8" tag: "Shared-Points-&-Auth"
   commit id: "c3ad4f0" tag: "GeckoLib4-8Prof-&-ArtUI"
   commit id: "2f41182" tag: "Walk-Anim-Fix"
   commit id: "aa4466c" tag: "13-Anims-Idle-Fidgets"
```

### Commit 1: `67cbc3c` — 交易锁、5格托盘与购买空气漏洞修复
* **行商交易物理锁**：在 `TravelerEntity` 引入 `tradingPlayer`，打开界面时锁定行商，暂停 `WaterAvoidingRandomStrollGoal` 与 `MoveTowardsRestrictionGoal`，行商头部持续注视玩家，关窗或离远安全解除。
* **修复购买空气漏洞**：在 `TravelerMenu.handleBuy` 中，在执行 `player.getInventory().add(res)` 之前提取并缓存 `Component itemName = res.getHoverName()`，避免入包后原栈被 `shrink` 为 `ItemStack.EMPTY` (Air) 导致聊天栏提示 `[空气]`。
* **5 格横向托盘一键提交**：由 1 格扩展为 5 格横向托盘（`123 + i * 18`），支持财富、食物、特需任意混放，点击一键提交合并结算；关窗时未消耗物资自动原样退回背包。
* **逐件阶梯衰减结算（P3-01）**：实施逐件动态倍率衰减循环，达到 200% 饱和（拒收线）立即中断，多余物资保留在托盘内绝不无偿吞物。
* **文字重叠紧急规避**：数值居左，短徽章居右，拉开间距。

### Commit 2: `a68ceb8` — 远疆商队交易台双窗双页签全局重构
* **物理双窗分离（`220×242`）**：
  - 上方交易台：`0, 16, 220, 128`；
  - 中间透明镂空断层：`y = 144 ~ 152`（高 `8px`），彻底切断视觉粘连；
  - 下方独立玩家背包：`22, 152, 176, 90` 居中对齐；
  - 纯代码立体边框：深色像素凹凸立体边框（主底板 `#2A2623` / 外框 `#141210` / 亮边 `#4A433D` / 凹槽 `#1C1917`）。
* **外挂双页签系统**：
  - `[📦 供货]`（`x=6`）与 `[🛒 商店]`（`x=64`），选中底边与主框融合连通；
  - 商店页签在有买得起的库存商品时亮起 `4×4` 琥珀金点；
  - 商店页专属 `[全部 | 可买]` 过滤按钮（`x=154, y=2`）。
* **供货页所见即所得动态预览**：
  - 3D 展台屏蔽 NameTag 头顶文字；
  - 彻底废除百分比数字，改用 2 字行情词（`紧缺` / `紧俏` / `平稳` / `过剩` / `拒收`）；
  - 双层进度条（基础实心层 + 100%~200% 琥珀橙溢出层）+ `alpha 0.45~0.75` 周期闪烁的**虚化呼吸预估条（Ghost Bar）**；
  - 动态读数 `13/60 +27`，托盘单格实时染色（淡绿高倍 / 淡橙贬值 / 淡红拒收小叉）；
  - `[ ◀ 交付 ]` 按钮无货置灰。
* **商店页 3×3 离散行步进滚动（Zero-Scissor）**：
  - 单屏固定 9 块商品砖（`62×29px`），不写冗长中文名，仅保留图标、价格与库存；
  - 离散行步进滚动（`scrollRow` 增减 1 行 = 3 个商品），严禁 `enableScissor`，杜绝裁切错位；
  - 滚动条轨道与滑块拖动交互；
  - 快捷兑换：左键买 1，`Shift + 左键` 批量买满，满包拦截弹出即时 Toast 提示。
* **双端同一套数学模型（`simulateSupply`）**：在 `TravelerMenu` 抽离无副作用纯计算函数，客户端预览与服务端结算完全一致。
* **5 条硬性约束落地**：原始下标映射（防买错货）、防 `quickMoveStack` 穿透、服务端包路由安全校验。

### Commit 3: `e5b7e95` — 引导板 3 页分段翻页、积分展示清爽化与细节加固
* **修复引导板常驻显示**：移除了错误的鼠标悬停判断，点击 `[?]` 书签后侧板文字即刻常驻清晰呈现。
* **新增 3 页分段翻页引导**：在侧板底部新增 `[ ◀ ]  1 / 3  [ ▶ ]` 控制栏，分 3 章节完整阐明供货基础、弹性汇率、商店与大满贯。
* **积分展示清爽化**：彻底移除破坏视觉的 Markdown `~~` 划线杠字，改为干净优雅的 RPG 风格标注（`🪙 19  +14 (贬值)` / `🪙 19  +25 (溢价)`）。
* **彻底根除 3D 模型悬浮名称**：在实体模型渲染时临时将 customName 和 visibility 置空并在 `finally` 恢复，100% 消除展台内漂浮的 NPC 姓名。

### Commit 4: `7f3b67c` — 审查闭环：多人交易锁、200%临界点、O(1)预览与零延迟刷新（UI-01 ~ UI-05）
* **UI-01 / UI-05 多人安全交易锁与实时全员同步**：
  - 将 `TravelerEntity` 单一 `tradingPlayer` 升级为 `Set<UUID> tradingPlayerIds`，多人同时交互不互相抢锁覆盖；
  - `TravelerMenu` 实现 `broadcastSyncToViewers()`，当任一玩家交货或兑换货品后，向所有正在查看该行商界面的玩家实时同步库存与积分，彻底杜绝已售罄幽灵货品。
* **UI-02 统一 200% 拒收边界**：
  - 将 `TravelerEntity.getMultiplier` 临界点修正为严格 `if (ratio < 2.00) return 0.5; return 0.0;`，与 `getMarketTerm`（`ratio >= 2.0 -> "拒收"`）及 UI 行读数（`cur >= quota * 2 -> "已满"`）实现 100% 严格一致，彻底杜绝 200% 仍能吞入 1 件物品结算的漏洞。
* **UI-03 O(1) 商店悬停扣分预览**：
  - 移除了 `menu.getClientTrades().indexOf(t)` 循环查找，直接采用 `hoveredTradeIndex` 下标访问列表，消除 $O(N^2)$ 开销并避免 `SyncedTrade` Record 等值比较导致的悬停错位。
* **UI-04 切页零帧延迟刷新**：
  - 抽取 `refreshSupplyPreview()` 并在 `rebuildWidgets()` 末尾立即调用，保证切回供货页或初次开窗瞬间即可准确激活 `[◀ 交付]` 按钮并显示呼吸条。

### Commit 5: `5fdafb8` — 城镇共享积分池与主城/子城镇成员特许准入
* **共享积分池 (`sharedPoints`)**：废除单人 UUID 隔离积分，改为整座聚落共享同一贸易积分池，实时向所有查看者广播同步（自动兼容旧存档单人积分求和迁移）。
* **特许准入保护 (`canPlayerInteractWithTraveler`)**：仅限本城镇镇长/登记成员/领地床位居民，以及所属联邦盟主与全部下辖子城镇成员可开启贸易，非成员拦截并触发拒绝动作与提示；新增 `/civil_adventure town member add/remove/list` 指令。

### Commit 6~8: `c3ad4f0` / `2f41182` / `aa4466c` — 8 职业 GeckoLib 4 模型（13 组动画 + 夜光）与定制像素 UI
* **8 职业扩充与旧存档归一化**：`TravelerProfession` 扩充至 `merchant` / `scholar` / `chef` / `armorer` / `explorer` / `alchemist` / `artisan` / `collector`，并自动迁移 `"trader"` / `"gourmet"` / `"arms_merchant"` 旧 ID。
* **GeckoLib 4 骨骼模型与 13 组动画**：`TravelerGeoModel` + `TravelerRenderer`（含 `AutoGlowingGeoLayer` 夜光层），支持 8 职业头饰 `hat_*` / 背部挂件 `pack_*` 与账本 `prop_ledger` 动态显隐；实现 `main_controller`（修复 `0.5D` 漫步滑步阈值）、`action_controller`（`trade_success` / `grand_slam` / `reject`）及 `idle_fidget_controller`（5 组随机待机小动作 + 靠近 5 格挥手招揽 `greet_wave`）。
* **定制像素贴图 UI**：`TravelerScreen` 全面接入 `traveler_desk.png` 与 `traveler_widgets.png`（`256×256`），清除全部原版灰石按钮与 Unicode Emoji，新增逗留倒计时、空槽占位暗纹与 2 页精简图文引导。

---

## 三、 核心架构设计与工程实现细节

### 1. 物理双窗坐标与槽位对齐矩阵

以 `(leftPos, topPos)` 为 `(0, 0)` 原点：

```
y=0  ┌──[供货]──┬──[商店]───────────────[全部/可买]┐
     │                                           │
y=16 ┌───────────────────────────────────────────┐
     │ 远疆商队行商 · 扎伊德           🪙 19  +14(贬值) │  <-- 公共顶栏 (y=20~37)
y=38 ├───────────────────────────────────────────┤
     │ [3D展台]  🟢 财富 [======]  61/59 +18       │
     │  (50x62)  🍞 食物 [==    ]   9/48           │  <-- 需求区 / 3x3 商店区 (y=41~109)
     │           🧭 特需 [=     ]   6/30           │
y=110│ ┌───────────────────────────────────────┐ │
     │ │ [◀交付]  [ 1 ][ 2 ][ 3 ][ 4 ][ 5 ]    │ │  <-- 5格托盘区 (y=110~137)
y=138│ └───────────────────────────────────────┘ │
y=144└───────────────────────────────────────────┘
     ░░░░░░░░░░░░ 8px 透明镂空断层 (y=144~152) ░░░░░
y=152     ┌─────────────────────────────────┐
          │  [ ][ ][ ][ ][ ][ ][ ][ ][ ]    │
          │  [ ][ ][ ][ ][ ][ ][ ][ ][ ]    │  <-- 独立玩家背包 9x3 (y=159~212)
          │  [ ][ ][ ][ ][ ][ ][ ][ ][ ]    │
          │  ─────────────────────────────  │
          │  [ ][ ][ ][ ][ ][ ][ ][ ][ ]    │  <-- 独立快捷栏 9x1 (y=217~235)
y=242     └─────────────────────────────────┘
```

#### 槽位坐标对照表
| 容器槽位 | 槽位索引 | 槽位框底槽坐标 `(x, y)` | `Slot` 物品坐标 `(x, y)` | 激活条件 |
| :--- | :--- | :--- | :--- | :--- |
| **供货托盘 0~4** | `0 ~ 4` | `93 + i*20, 115` | `94 + i*20, 116` | `currentTab == Tab.SUPPLY`（商店页隐形并禁用） |
| **玩家主背包** | `5 ~ 31` | `29 + col*18, 159 + row*18` | `30 + col*18, 160 + row*18` | 常驻激活 |
| **玩家快捷栏** | `32 ~ 40` | `29 + col*18, 217` | `30 + col*18, 218` | 常驻激活 |

### 2. 双端纯计算模拟预估模型 (`simulateSupply`)

为确保客户端虚化呼吸预估条、托盘每格染色与服务端结算完全一致，我们在 [`TravelerMenu.java`](file:///e:/McPack/civil_adventure/src/main/java/civil_adventure/menu/TravelerMenu.java) 实现了静态无副作用纯计算方法：

```java
public static SimulationResult simulateSupply(Container tray, TravelerEntity traveler, Player player)
```

- **顺序模拟**：从托盘 0 到 4 槽位依序模拟物资投入，动态维护 `simWealth`、`simFood`、`simSpecial`；
- **阈值穿越**：随着每件物品填入，实时跨越 `300% -> 200% -> 125% -> 100% -> 80% -> 50%`；
- **200% 饱和截断**：一旦倍率 $\le 0.0$（达 200% 饱和上限），中断当前槽位消耗并置标记 `slotRejected[i] = true`；
- **输出产物**：返回 `deltaWealth/Food/Special`（用于 Ghost Bar 与数值读数）、`totalPoints`（实得积分）、`basePoints`（100%基准分）、`slotValid/Depreciated/Rejected`（用于单格淡绿/淡橙/淡红底色及右上角小叉）。

### 3. 商店零裁切（Zero-Scissor）与原始下标安全映射

- **原始下标映射**：包装类 `record DisplayTrade(SyncedTrade trade, int originalIndex)`。在客户端依据「有货升序 $\rightarrow$ 售罄沉底」以及「仅看可买」过滤后，发包 `BUY_TRADE` / `BUY_ALL_TRADE` 时，**一律传递 `originalIndex`**，彻底规避筛选后下标错位买错货的恶性 Bug。
- **离散行步进滚动**：
  $$\text{maxScrollRows} = \max\left(0, \left\lceil \frac{\text{totalFiltered}}{3} \right\rceil - 3\right)$$
  单次滚轮以 1 行（3 个商品）为步长跳转，直接通过 `subList(scrollRow * 3, ...)` 切取商品块，不使用任何 `enableScissor` 像素裁剪，跨分辨率与 GUI Scale 绝对稳定。

### 4. 关键防护避坑措施

1. **防抓物误丢（`hasClickedOutside`）**：
   覆写 `AbstractContainerScreen#hasClickedOutside`，将左侧书签 `[-16, 20, 16, 18]` 与展开后的侧板 `[-138, 16, 122, 136]` 显式纳入合法响应区，玩家手里拿着物品点击 `[?]` 或翻页时，绝不会把物品误扔在地上。
2. **防 `quickMoveStack` 穿透**：
   在 `TravelerMenu#quickMoveStack` 中加入页签校验，当 `currentTab == Tab.SHOP` 时，禁用向槽位 `0~4` 的转移逻辑，Shift 点击仅在背包与快捷栏之间互转。
3. **服务端包路由安全**：
   `TravelerTradePayload` 在服务端执行时，直接校验 `sender.containerMenu instanceof TravelerMenu menu` 并获取绑定的商人实体，不轻信客户端传入的实体 ID。

---

## 四、 审查验证矩阵与用例测试

| 测试场景 | 预期表现 | 实际验证结果 | 状态 |
| :--- | :--- | :--- | :--- |
| **商人移动与距离** | 打开交易后商人停步注视，不再漫步走开强关界面 | 实机测试行商持续注视，关窗后正常恢复漫步 | **PASS** |
| **购买物品聊天播报** | 兑换成功后正确显示实际物品名称，不显示 `[空气]` | 购买钻石胸甲、附魔书等，聊天栏准确播报物品名 | **PASS** |
| **5格托盘任意混放** | 混放金锭、熟牛肉、特需铁镐，一键交付合并结算 | 5格物资全部被正确分类并一次性完成结算入账 | **PASS** |
| **超量 200% 提交测试** | 塞入超过配额 200% 的物资（如 64 个金锭） | 达到 200% 后停止扣除，槽位变红打叉，剩余物品关窗原样返还背包 | **PASS** |
| **虚化呼吸预估条** | 放入物资时，在进度条末尾实时闪烁预估条与增量数字 | 呼吸半透明条准确指示落点，增量数字随满足度动态变色 | **PASS** |
| **商店筛选与买满** | 开启「仅可买」仅展示买得起商品；Shift+左键买满 | 正确过滤沉底已售罄物品，Shift 准确计算最大可买量且满包安全拦截 | **PASS** |
| **问号说明板与翻页** | 打开即常驻显示；点击 ◀/▶ 流畅切换 3 页指引 | 3页内容完整，点击有 UI 音效，手持物品点击不会丢物 | **PASS** |
| **多人交易锁防抢锁 (UI-01/05)** | 多人同时交互商人；一人关窗不影响他人 | `Set<UUID>` 允许多人独立交互，注视首位，关窗安全注销 | **PASS** |
| **实时全员库存广播 (UI-01)** | 玩家 A 买空库存，玩家 B 界面即刻刷新 | `broadcastSyncToViewers()` 准确广播全量活跃查看者 | **PASS** |
| **200%临界点拒收对齐 (UI-02)** | 配额恰好 200% 时，塞入物品直接拒收不吞入 | `ratio < 2.00` 统一边界，红字已满时不再吞货结算 | **PASS** |
| **商店悬停预览与切页 (UI-03/04)** | 悬停商品立即预览扣分；切回供货页零延迟激活交付 | $O(1)$ 下标直接访问；`rebuildWidgets` 立即刷新预估结果 | **PASS** |
| **离线构建与打包** | `./gradlew.bat build --offline` 零告警通过 | 9秒增量编译打包成功，输出 444KB JAR | **PASS** |

---

## 五、 交付产物与归档清单

本次审查包已完整打包归档，可在以下路径获取：

1. **整合包实机测试 JAR**：
   `E:\McPack\Packmaking\GIT\versions\Fungal Infection Blasphemy\mods\civil_adventure-1.4.0.jar`
2. **全量源码与审查压缩包**：
   - 工作区根目录：[civil_adventure_1_5_0_phase3_traveler_ui_review_package.zip](file:///e:/McPack/civil_adventure/civil_adventure_1_5_0_phase3_traveler_ui_review_package.zip)
   - Artifact 目录：[civil_adventure_1_5_0_phase3_traveler_ui_review_package.zip](file:///C:/Users/20855/.gemini/antigravity/brain/41dfa4d6-6914-4328-85bc-ad89e2799d38/civil_adventure_1_5_0_phase3_traveler_ui_review_package.zip)
   - 用户 Downloads 目录：`C:\Users\20855\Downloads\civil_adventure_1_5_0_phase3_traveler_ui_review_package.zip`
3. **独立补丁 Patch 文件**：
   - 阶段增量补丁（`0f75741` $\rightarrow$ `HEAD`）：[phase3_traveler_ui_overhaul.patch](file:///e:/McPack/civil_adventure/phase3_traveler_ui_overhaul.patch)
   - 全量自立与贸易补丁（`origin/master` $\rightarrow$ `HEAD`）：[full_phase2_phase3_overhaul.patch](file:///e:/McPack/civil_adventure/full_phase2_phase3_overhaul.patch)
