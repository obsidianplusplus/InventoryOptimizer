# InventoryOptimizer 2.1.0 代码审查

[返回使用指南](../README.md) · [实现原理](PRINCIPLES.md) · [审查基线 f89de02](https://github.com/obsidianplusplus/InventoryOptimizer/tree/f89de02f4100e2e6ae9803b848294f33ed8ad66b)

本次审查覆盖 2.1.0 的全部 13 个生产 Java 文件、6 个测试类、配置、构建流程与说明页。原始复现使用隔离环境与临时玩家数据。文中带行号的源码链接固定指向审查基线。

## 2.1.1 修复记录

2.1.1 已处理下列 11 项问题。后文保留 2.1.0 的原始现象和验收条件，便于将来复查。现行行为见[实现原理](PRINCIPLES.md)。

| 优先级 | 修复结果 | 回归检查 |
| --- | --- | --- |
| P1 | [存档解码](../src/main/java/cn/panda/inventoryoptimizer/data/ProfileCodec.java)拒绝错误类型、越界值、未知字段和重复键，损坏文件保持原样。 | [DataManagerTest](../src/test/java/cn/panda/inventoryoptimizer/data/DataManagerTest.java) 覆盖非法字段、旧档迁移、重复槽号及失败后重连。 |
| P1 | [拾取批次](../src/main/java/cn/panda/inventoryoptimizer/PickupBatch.java)核对完整新增堆与原格的物品特征，执行前再次确认。 | [PickupBatchTest](../src/test/java/cn/panda/inventoryoptimizer/PickupBatchTest.java) 覆盖合并、同刻多次拾取、歧义、消失及替换。 |
| P2 | 预览、写回和撤销共用实际内容变化判断。 | [SlotMovesTest](../src/test/java/cn/panda/inventoryoptimizer/SlotMovesTest.java) 验证第 11 格保持为空且没有写入。 |
| P2 | 无关拾取不重置到期刻，相关拾取共用一个任务，最长等待三倍延迟。 | [PickupBatchTest](../src/test/java/cn/panda/inventoryoptimizer/PickupBatchTest.java) 检查正常到期与连续拾取上限。 |
| P2 | 配置越界先限幅再转型，错误开关默认关闭，日志记录字段与采用值。 | [SettingsTest](../src/test/java/cn/panda/inventoryoptimizer/SettingsTest.java) 覆盖错误类型、超大整数、语法和重复键。 |
| P2 | 载入和采样时更新学习完成标记，状态查询只读。 | [PlayerDataTest](../src/test/java/cn/panda/inventoryoptimizer/data/PlayerDataTest.java) 与持久化测试覆盖提高门槛和主动重置。 |
| P2 | 登录时后台读取，主线程只接管当前会话的已完成结果。 | [DataManagerTest](../src/test/java/cn/panda/inventoryoptimizer/data/DataManagerTest.java) 检查慢读、重连、写入积压与停服。 |
| P3 | 自动模式遇到受阻绑定时重试受限分配。 | [InventoryPlannerTest](../src/test/java/cn/panda/inventoryoptimizer/algorithm/InventoryPlannerTest.java) 验证三堆冲突、锁定、交换链和重复材质。 |
| P3 | 食物分类使用 Bukkit 可食用属性。 | 分类用例验证腐肉、热带鱼、鱼桶、药水和方块。 |
| P3 | 「整理前」主按钮只切回结果，不能直接应用。 | Paper 模拟玩家先检查真实背包未变，再从结果页确认。 |
| P3 | 首页标注时间采样点。预览和布局页显示数量、款式与耐久、附魔摘要。 | [MenuPageTest](../src/test/java/cn/panda/inventoryoptimizer/gui/MenuPageTest.java) 覆盖实际数量、款式和附魔文本。 |

**2.1.1 本地回归结果**

- 按仓库构建矩阵逐版运行 `clean verify`，8 个 Spigot API 版本各 93 项测试通过，零失败、零跳过。1.21.11 使用 JDK 21，26.x 使用 JDK 25。
- 用 1.21.11 API 构建的同一 JAR 在 Paper 1.21.11 build 133 和 26.4.1 build 74 各通过 64 次模拟玩家断言。复现中 3 颗绿宝石归位到第 25 格，32 颗奖励仍在第 21 格。第 11 格的空位锁允许撤销，第 10 格的有效锁仍阻止撤销。无关拾取没有延长等待，「整理前」主按钮没有写入物品。
- [离线演示](../three.html)与插件计算的两个目标格在 832 组输入下全部一致。

**验证边界**　仓库单元测试使用可控数据，另行运行的 Paper 检查使用模拟玩家、合成事件和服务端背包。未做真人客户端或多人压力测试。物品追踪不添加标记，无法识别两次检查之间在原格发生的完全相同、等量的替换。

## 2.1.0 结论与修复顺序

最先处理两件事。**读取失败时不要覆盖玩家原有偏好，自动归位时不要移动来源不明的物品。** 本次模拟没有发现物品复制或丢失。误移动和学习数据被改写是不同风险，验收时也要分别检查。

| 优先级 | 发现 | 直接影响 | 证据 |
| --- | --- | --- | --- |
| P1 | [部分错误存档可以被覆盖](#存档字段校验) | 旧偏好、锁定或开关可能被改写 | 两端 API 临时存档 |
| P1 | [自动归位无法区分同材质来源](#自动归位的来源判断) | 奖励物品可能替代真实拾取物被移动 | 两端 Paper 模拟玩家 |
| P2 | [空格可能阻止撤销](#撤销与实际写入) | 锁定未变化的空格后无法撤销 | 两端 Paper 模拟玩家 |
| P2 | [无关拾取延长等待](#连续拾取与任务重排) | 持续收集时归位可能一直不执行 | 两端 Paper 与调度器替身 |
| P2 | [错误的配置值可能反向生效](#配置读取) | 想默认关闭，结果仍开启 | 两端 API 配置解析 |
| P2 | [状态查询改变完成标记](#学习完成标记) | 更换门槛后，同样的样本有不同结果 | 两端 API 保存与重载 |
| P2 | [登录时同步读档](#登录读档与延迟) | 大档案集中登录可能增加主线程延迟 | 静态路径与局部计时 |
| P3 | [匹配、分类和预览细节](#匹配与界面细节) | 实际结果与玩家预期可能不同 | 算法用例、Paper 与代码检查 |

P1 建议先修再扩大自动归位的使用范围。P2 适合下一次维护迭代。P3 建议先明确产品行为，再决定是否增加复杂度。

## 存档字段校验

**证据**　[DataManager L52–65](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/data/DataManager.java#L52-L65)、[DataManager L117–164](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/data/DataManager.java#L117-L164)、[DataManager L193–198](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/data/DataManager.java#L193-L198)。

读取器能拒绝损坏的 YAML、非法锁格、未知模式和异常绑定。但部分学习字段只检查了外层结构。类型不匹配时，读取方法会返回默认值，正常保存又会根据内存状态重新生成文件。即使替换文件的步骤是原子的，也无法恢复读取时已经漏掉的数据。

**复现**　只在测试目录中准备一份临时 UUID 文件。下面故意把数字和布尔值写成字符串。

```yaml
samples: '80'
learningComplete: 'true'
itemUsage: {STONE: '45'}
slotPreference: {STONE: {'9': '18'}}
```

读取后 `available()` 仍为真，样本数、石头使用分、下标 9 的偏好均为 0。切换一次锁定再关闭管理器，原始分数消失，达标标记写为 `false`。另一个用例连续写入两行同名的 `lockedSlots`，分别为 `[1, 2, 3]` 和 `[4]`，解析后只保留后者。

**建议**　把“字段缺失的旧档”和“已存在但类型错误的字段”分开处理。在转换为 `int` 前检查原始值、类型及上下界，在 YAML 解析时拒绝重复键。无法确定含义时走现有暂停路径，日志标明字段路径。继续兼容旧档中缺少 `samples` 和跨版本的新材质名。

**验收**　异常档经历加载、改设置、退出和停服后原文件字节不变，日志指出问题。缺少新字段的合法旧档仍可迁移。补充字符串数值、超范围整数、重复键和非法子节点用例。

## 自动归位的来源判断

**证据**　[InventoryService L92–127](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/InventoryService.java#L92-L127)、[InventoryService L176–199](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/InventoryService.java#L176-L199)、[InventoryPlanner L77–91](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/algorithm/InventoryPlanner.java#L77-L91)。

1. 让绿宝石的目标为第 25 格，第 20、21、25 格起初均为空。
2. 触发拾取事件，将 3 颗绿宝石放进第 20 格。第 3 刻模拟其他插件向第 21 格发放 32 颗绿宝石。两堆的自定义名称和持久数据标记不同。
3. 等到第 10 刻的整理任务完成。第 25 格是奖励堆，第 20 格仍有刚捡到的 3 颗。两堆数量和标记均保留。

批次只记录首次占用的格号和出现过的材质。两个原空格都满足条件，同等位置优先级下，选择器偏向数量更大的堆。指定材质绑定也不能区分这两堆。

**建议**　记录事件物品的相似性信息和预计实际拾取量。下一刻按新增格和数量变化识别候选，执行前再确认来源格没有被替换。遇到合并、同刻多来源或其他歧义时，本轮保留原样。只在有归位意图时进行这些检查，避免每次拾取都复制整个背包。

**验收**　奖励堆保持原位，真实拾取堆可以归位或在无法证明来源时跳过。再覆盖完全同名同组件、多次拾取、部分入包和原有堆增加数量，逐项核对数量、组件及位置。

## 撤销与实际写入

**证据**　[InventoryService L202–225](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/InventoryService.java#L202-L225)、[SlotMoves L26–44](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/SlotMoves.java#L26-L44)。

主背包只在第 12 格放一堆泥土。整理后泥土到第 10 格，第 11 格始终为空。执行 `/optimize lock 11` 后立即撤销，收到锁定冲突。解锁第 11 格并在时限内重试，撤销成功。

排列把不同的空格也视为不同来源。撤销门禁用 `inverse[i] != i` 判断变化，但写入器会跳过空对空。第 11 格在逆排列中换过来源，实际不需要写入。

**建议**　提取共享的“是否需要写入”判断，计划验证、撤销锁检查和真正的写入使用一致的规则。保留 36 格内容比较和完整排列校验。

**验收**　锁住第 11 格仍可撤销，锁住确实要改动的第 10 或第 12 格仍应拒绝。撤销过程不能写入第 11 格。

## 连续拾取与任务重排

**证据**　[InventoryService L93–127](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/InventoryService.java#L93-L127)、[PreferenceMatcher L39–45](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/algorithm/PreferenceMatcher.java#L39-L45)。

已达到学习门槛时，第 0 刻捡到有偏好的绿宝石，等待设为 10 刻。第 6、12、18、24 刻分别拾取没有位置偏好的泥土。第 28 刻仍未归位，第 39 刻检查已完成。独立调度器替身中，一次相关拾取接上 1,000 次无关拾取，总共创建 1,001 个任务，最后只有一个等待执行。

原因是已有待执行任务时，会跳过 `canAutoPlace` 初筛。取消旧任务可以避免重复执行，但仍会持续创建新任务，无关材质也会重置计时。

**建议**　分别维护“本批新占用的格子”和“需要归位的材质”。仅相关拾取延长等待。每名玩家保留一个任务和到期刻，任务醒来时检查是否需续约，给持续有相关物品的批次设置最大等待时长。仍须保护没有偏好的新物品。

**验收**　无关拾取不改变原到期刻。连续相关拾取会合并且有明确的最晚执行时间。操作背包、进入战斗、关闭自动或退出后，旧任务不能再写入。

## 配置读取

**证据**　[Settings L7–15](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/Settings.java#L7-L15)。

在临时 `YamlConfiguration` 中令 `auto.enabled-by-default` 为字符串 `'false'`，实际得到 `true`。把 `learning_threshold` 设成 `4294967296`，实际得到 1。前者使用默认值，后者先窄化为整数，再被限制到最小值。

**建议**　读取原始节点后严格校验布尔值和整数。先判断是否超出允许范围，再转换为目标类型。配置错误应提示字段名和采用值，尤其不要在服主意图不明时静默开启自动行为。

**验收**　不带引号的 `false` 始终生效。对带引号的布尔值、浮点数和超大整数给出可定位的提示。旧配置缺项仍使用默认值。

## 学习完成标记

**证据**　[PlayerData L119–125](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/data/PlayerData.java#L119-L125)、[OptimizeCommand L80–85](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/command/OptimizeCommand.java#L80-L85)、[InventoryMenu L190–195](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/gui/InventoryMenu.java#L190-L195)。

两个新档各记录 40 个相同样本，自动开启，期间没有触发拾取。只对 A 调用一次 `ready(40)`，这也是查询状态时的调用路径。保存后以 100 为门槛重新加载。A 达标，B 未达标。查询方法会把完成标记改为真并标记待保存，采样本身没有执行这一操作。

**建议**　若产品希望保留历史达标资格，在载入档案和写入样本时统一判定，查询只读取。若希望提高门槛后所有人重新达标，则应明确迁移策略。前一种更符合当前版本的旧档兼容承诺。

**验收**　查看状态、打开统计页、直接离线三条路径在提高门槛后结果一致。主动重置学习时仍可清除完成标记。

## 登录读档与延迟

**证据**　[InventoryListener L44–47](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/listener/InventoryListener.java#L44-L47)、[InventoryOptimizer L16–31](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/InventoryOptimizer.java#L16-L31)、[DataManager L48–65](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/data/DataManager.java#L48-L65)。

保存使用后台线程，首次加载仍由调用线程执行文件读取和 YAML 解析。登录事件会直接调用 `get`，启用插件时还会遍历已在线玩家。

合成 500 种材质，每种在 4 格各记录一次放置，生成 31,472 字节的 YAML。对同一文件先预热 20 次，再重复 80 次加载与卸载。仅统计 `get`，结果按耗时排序取第 40 和第 76 个样本。

| 独立运行环境 | 中位附近 | P95 |
| --- | ---: | ---: |
| JDK 21、Spigot API 1.21.11 | 4.17 ms | 5.75 ms |
| JDK 25、Spigot API 26.4.1 | 3.31 ms | 5.02 ms |

这是本机重复读取同一文件的局部测量，不能推算实服 TPS，也不能据此比较两个版本的整体性能。

**建议**　先采集真实档案大小、并发登录量与主线程耗时。若登录高峰出现明显阻塞，再引入异步预读。后台只读文件并生成独立快照，主线程按 UUID 和登录会话核对后接管。未加载完成前暂停整理，优先使用较新的待写快照。

**验收**　覆盖慢读后离线、快速重连、读取失败和停服四种竞争时序。过期结果不能覆盖当前会话的锁定或绑定。

## 匹配与界面细节

| 观察 | 复现或原因 | 改进与验收 |
| --- | --- | --- |
| 自动模式可能放弃可行交换 | 同批第 10、11、12 格分别为面包、绿宝石、胡萝卜。绿宝石绑定 10，面包和胡萝卜对 11 各有 6、9 分。先选胡萝卜后，移动链被面包挡住，三格均不动。移除胡萝卜后，面包和绿宝石可交换。见 [InventoryPlanner L51–65](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/algorithm/InventoryPlanner.java#L51-L65)。 | 先保留保守行为并说明边界。若加入回退，仅在不挤走无关物品时尝试满足明确绑定，回归验证三格用例。 |
| 分类对部分食物不准确 | 分类模式下，腐肉与热带鱼排到石头之后。[InventoryPlanner L124–146](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/algorithm/InventoryPlanner.java#L124-L146) 依靠名称及后缀判断。 | 在 Bukkit 适配层传入可食用属性，保留显式例外。测试食物、鱼桶、药水和方块。 |
| 对比页的按钮含义不够明确 | 切到「整理前」后仍可点「应用整理」，会执行新方案。[InventoryMenu L113–137](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/gui/InventoryMenu.java#L113-L137)。 | 原布局页将按钮改为「查看整理后」，或明确写「应用新方案」。 |
| 图标与剩余时间是简化显示 | [InventoryMenu L57–79](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/gui/InventoryMenu.java#L57-L79) 在打开首页时读取剩余时间。[MenuPage L94–103](https://github.com/obsidianplusplus/InventoryOptimizer/blob/f89de02f4100e2e6ae9803b848294f33ed8ad66b/src/main/java/cn/panda/inventoryoptimizer/gui/MenuPage.java#L94-L103) 将图标数量限制在 1–64，附魔、耐久和自定义组件不会完整呈现。 | 标注时间采样时点。对同材质物品补充关键差异和实际数量，不把真实物品放进可交互菜单。 |

## 2.1.0 验证范围和原始回归计划

- **仓库内测试**　按 [Maven 工作流](../.github/workflows/maven.yml) 的 8 个 Spigot API 版本分别执行本地 `clean verify`，每版 42 个测试通过，零失败、零跳过。包括 200 个小矩阵与穷举对照、500 组随机背包、偏好存储、回滚和菜单格号映射。每个版本重新编译，不能等同于八次真实服务端启动。
- **隔离运行**　将以 1.21.11 API 构建的同一 JAR 加载到 Paper 1.21.11 build 133 和 26.4.1 build 74。使用真实服务端背包、模拟玩家与菜单视图、合成事件复现来源判断、空格撤销、延迟重排及对比页操作。临时配置将学习门槛设为 2，等待 10 刻，冷却 1 秒。这些是观察当前行为的场景，未进行真人客户端或多人压力测试。
- **独立检查**　临时目录中的异常 YAML、调度器替身与读档计时不在现有 42 个测试内。上述复现使用测试数据，切勿直接修改生产玩家存档。
- **交互示例**　用本次构建的 JAR 调用 `InventoryPlanner.plan`，对照 [离线演示](../three.html) 的两个目标格。铁镐次选分取 0–12，面包分取 0–15，再组合自动开关与第 21 格锁定状态。共 832 组输入，两个目标格的归属全部一致。这个比较不涵盖其他背包布局。

下一轮建议把每项“验收”转成持续回归。优先给 [DataManagerTest](../src/test/java/cn/panda/inventoryoptimizer/data/DataManagerTest.java) 补齐字段校验，再为 `InventoryService` 引入可控时钟和调度器，覆盖拾取、撤销与权限变化。保留两端 Paper 的人工验收，重点检查 GUI 关闭后的回调、过期预览、带自定义数据的同材质奖励和快速重连。

[返回 README](../README.md) · [阅读原理](PRINCIPLES.md)
