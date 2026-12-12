# Create Shining Stage 摄像机与显示器系统静态审计报告

**审计日期** 2026-12-12　·　**分支** `1.21.1neoforge`　·　**状态** 静态审查完成，修复与运行验证待开展

审查范围覆盖当前工作区，包含未提交的录制距离、独立光照、远程观看及 Distant Horizons 兼容改动。源码链接已按分包后的路径和行号更新，后续以类名和方法名定位为准。相关设计见[摄像机与显示器使用说明](camera-monitor.md)和[Iris 兼容方案](iris-camera-compatibility.md)。

## 1. 结论与修复决策

**保留现有摄像机系统，分别补齐 Sodium 和原版的远程地形渲染。** 摄像机姿态、显示器拼接、区块订阅和图像缓冲可以继续共用。原版需要补充远程地形网格的管理能力。Sodium 也有独立的区块就绪通知缺口，装上 Sodium 不能作为远程地形已可用的依据。

建议先处理会中断游戏或拖慢整个服务端的问题，再处理远程地形和跨玩家的绑定一致性。优先级依据影响范围、触发条件和修复依赖划分。H4 应在开放多人动态结构改绑前解决，可以与远程渲染开发并行。

| 分级 | 数量 | 主要影响 | 详见 |
|---|---:|---|---|
| 高 | 6 | 线框崩溃、两种地形路径失效、动态改绑不同步、服务端全表刷新 | [H1–H6](#high) |
| 中 | 9 | 帧时间尖峰、重复扫描、区块状态不一致、放置回滚和身份冲突 | [M1–M9](#medium) |
| 低 | 5 | 选源、调度、材质、物品堆叠与副手交互 | [L1–L5](#low) |
| 待验证风险 | 4 | 世界引用、并发读取、雾色与可选模组版本兼容 | [R1–R4](#risks) |

[远程地形推荐设计](#backend) · [实施顺序与验收矩阵](#plan) · [依赖证据索引](#evidence)

### 审查方法与证据边界

- 逐段阅读方块、方块实体（BE）、物品与数据组件、墙体、移动结构、服务端跟踪、网络、客户端缓存、离屏渲染、着色器、Mixin 配置和资源。对关键调用核对了本地 Minecraft 1.21.1、NeoForge 21.1.235、Create 6.0.10-280、Veil 4.3.2 源码及 Sodium 0.8.13 字节码。
- **直接证据**指源码能够确定的调用顺序、数据写入、异常条件或计算次数。**条件性影响**指该路径在特定操作、渲染后端或模组组合下可能产生的表现。表中的 20 项包含可确定的性能成本及设计缺口，不代表 20 项都已在游戏中复现。
- 没有启动游戏、编译、运行测试、执行哈希校验或采集性能数据。下文的验收项均为后续建议。没有实测的 FPS、TPS、内存占用或网络吞吐结论。

### 需要保留的行为

1. 服务端按显示器身份、维度、距离和绑定授权。客户端只提交显示器身份。远程观看不应移动玩家、创建模拟玩家或主动要求区块生成。
2. 当前每人最多两路，屏幕远程订阅距离为 96 格。客户端每 10 tick 续订，服务端每 5 tick 更新姿态，超过 40 tick 未续订后释放。录制距离为 0 时停机，保留能够得知重新启动的控制路径。
3. 录制距离默认 4，最大 32。正值时普通区块半径为 `min(距离, 8) + 1`。默认每路最多 121 个区块，最大每路 361 个，两路不重叠时最多 722 个。超出普通区块覆盖范围的远景取决于客户端可用的 LOD 数据。
4. 相同来源与逻辑尺寸共享画面，各尺寸保留独立像素密度。双缓冲在一批拍摄结束后统一交换，副视角读取上一帧，避免递归拍摄。单行、单列沿用单屏模型，双轴均大于 1 时使用九宫格。
5. 当前 8,388,608 个目标像素按前后两套颜色、深度附件估算约 128 MiB。该预算只覆盖基础画面附件，远程区块、网格、实体、Veil 动态附件和第三方缓存需另行核算。

<a id="high"></a>

## 2. 高优先级发现

### H1　拆屏或卸载时，选屏线框可能对空形状取边界并崩溃

**位置**　[MonitorBindingOutliner.java 65–79](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorBindingOutliner.java#L65-L79) · [MonitorWall.java 59–71](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorWall.java#L59-L71) · [ClientCameraFeeds.java 152–161](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraFeeds.java#L152-L161) · [CreateShiningStageClient.java 39–47](../src/main/java/com/shiningstage/create_shining_stage/CreateShiningStageClient.java#L39-L47)

**触发与证据**　手持选中整墙的摄像机，保留被点击的成员，拆掉另一块屏。上一帧的墙体缓存可能仍包含刚变为空气的位置。线框在客户端 tick 结束时查询该缓存，缓存到下一次渲染帧开始时才清除。原版一帧可以处理多个 tick。对空形状调用 `VoxelShape.bounds()` 会抛出 `UnsupportedOperationException: No bounds for empty shape.`。线框路径没有处理该异常。

**推荐修复**　线框单独使用当前 tick 的拓扑结果。逐块确认区块可读、方块仍为同向显示器、形状非空。成员缺失时放弃这次整组绘制并让旧线框退出，下一 tick 重新分析。不要用捕获异常代替成员检查。

**验收**　手持已选摄像机，分别拆除非锚点、旋转成员、卸载相邻区块及快速补齐墙体。游戏持续运行，旧轮廓及时消失，恢复后只框住当前有效区域。

### H2　Sodium 可能收到了远程区块，却没有登记地形就绪状态

**位置**　[ClientChunkCacheMixin.java 62–77](../src/main/java/com/shiningstage/create_shining_stage/mixin/camera/ClientChunkCacheMixin.java#L62-L77) · [ClientCameraChunks.java 48–81](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraChunks.java#L48-L81) · [ClientCameraChunks.java 110–129](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraChunks.java#L110-L129)

**触发与证据**　摄像机区块从一开始就在玩家原版缓存环外。本模组在 `replaceWithPacketData` 的 HEAD 解码并提前返回。Sodium 0.8.13 把方块数据登记挂在原方法内部调用 `ClientLevel.onChunkLoaded` 的指令上。本模组在自己的回调中手动调用该方法、发布 NeoForge 加载事件，均绕过了原指令上的注入。光照登记走另一条路径。Sodium 的 `ChunkTracker.updateMerged` 要求本区块及周围 3×3 范围同时具备方块和光照状态。

**影响**　新收到的远程区块可能不进入网格构建队列。即使姿态和实体同步正常，仍可能只见天空、实体或局部地形。曾经经过玩家原版缓存的区块可能掩盖这一问题。

**推荐修复**　优先保留原版加载通知的实际执行路径。若远程缓存必须提前接管，增加按版本隔离的 Sodium 适配，在远程数据对查询可见后补发方块就绪状态。光照仍以实际收到为准。区分首次加载、内容刷新、缓存移交与最终释放，防止重复登记或过早删除。不要直接把 3×3 邻域标为就绪。

**验收**　关闭 DH，使用从未进入玩家缓存的已加载区域。依次检查完整区块到达、光照到达、邻域齐备、地形网格出现。再让玩家进入、离开该区域并取消最后一路订阅，确认无地形空洞和残留。

### H3　原版渲染器缺少远程视点专用的地形区段

**位置**　[ClientCameraFeeds.java 220–251](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraFeeds.java#L220-L251) · [ClientCameraChunks.java 23–46](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraChunks.java#L23-L46) · [ClientChunkCacheMixin.java 52–77](../src/main/java/com/shiningstage/create_shining_stage/mixin/camera/ClientChunkCacheMixin.java#L52-L77)

**触发与证据**　未安装 Sodium，摄像机超出玩家主视角 `ViewArea` 的地形覆盖范围。Veil 4.3.2 的原版副视角路径用现有 `ViewArea` 重算可见列表。原版渲染区段的实际原点围绕玩家布置，`getRenderSectionAt` 和 `setDirty` 对水平坐标取模。远程区块已经能被读取，也不会自动为远程坐标生成对应网格。

**影响**　远程区域可能缺地形，远程变化还可能让取模后恰好对应的本地区段重复重建。玩家视距内的摄像机正常工作，不能证明远程路径成立。

**推荐修复**　按活跃摄像机来源管理独立的原版地形区段、可见性与更新队列，详见[第 6 节](#backend)。先用单路静止镜头验证远程区段原点和网格，再扩展到移动、双路和资源重载。禁止每次拍摄把主视角的整套 `ViewArea` 来回搬动。

**验收**　在没有 Sodium 和 DH 的环境，玩家与摄像机相距约 2,000 格，目标由其他正常机制维持加载。远端独有地标、方块变化和光照正确，主视角区段原点不随镜头跳动。另选一个与本地区段取模相同的远程坐标检查脏标记隔离。

### H4　移动显示器改绑后，后来开始跟踪的玩家可能读到旧绑定

**位置**　[MonitorBinding.java 109–112](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorBinding.java#L109-L112) · [MonitorBinding.java 136–148](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorBinding.java#L136-L148) · [MonitorBinding.java 184–201](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorBinding.java#L184-L201) · [MonitorBindingClient.java 13–24](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorBindingClient.java#L13-L24) · [MonitorMovingInteractionBehaviour.java 27–39](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorMovingInteractionBehaviour.java#L27-L39)

**触发与证据**　显示器绑定 A 后装配到 Create 动态结构，移动中改绑 B。当前逻辑用 `entity.setBlock` 替换结构方块 NBT，再向现有跟踪者发自定义包。Create 6.0.10 的 `AbstractContraptionEntity.setBlock` 只更新 `blocks` 并广播状态。新玩家收到的结构出生数据由 `writeBlocksCompound(true)` 生成，优先读取装配时另存的 `updateTags`。存档也可以同时保存这两份数据。

**影响**　现有观看者显示 B，后来加入或重新进入跟踪范围的玩家仍可能使用 A。服务端可能给后者发送 B 的区块，客户端却在找 A。旧结构补生成显示器 UUID 时也有同类缺口。

**推荐修复**　把动态屏身份和绑定写入收敛到一个方法。在同次提交中更新实际结构 NBT、Create 的客户端更新标签和现有跟踪者的增量包。仅合并允许同步的字段，保留其他更新标签内容。兼容旧结构缺少更新标签的分支，私有访问限制在 Create 适配层内。

**验收**　玩家甲在线改绑，玩家乙随后加入，玩家丙离开跟踪范围再返回。三人均看到 B。保存并重载仍在移动的结构，再拆卸重装，确认 UUID 和绑定一致。另覆盖无旧 UUID 的结构。

### H5　稳定观看仍会按玩家遍历整个维度的实体跟踪表

**位置**　[CameraViewing.java 128–136](../src/main/java/com/shiningstage/create_shining_stage/camera/CameraViewing.java#L128-L136) · [CameraEntityTracking.java 15–27](../src/main/java/com/shiningstage/create_shining_stage/camera/CameraEntityTracking.java#L15-L27) · [CameraChunkMapMixin.java 28–31](../src/main/java/com/shiningstage/create_shining_stage/mixin/camera/CameraChunkMapMixin.java#L28-L31) · [ChunkMapTrackedEntityMixin.java 29–43](../src/main/java/com/shiningstage/create_shining_stage/mixin/camera/ChunkMapTrackedEntityMixin.java#L29-L43)

**触发与证据**　只要本轮或上一轮有活动姿态，服务端每 5 tick 都调用 `refresh`。实现遍历整个 `entityMap` 并逐个执行 `updatePlayer`。即使玩家、镜头和区块集合完全静止也成立。注入的 `canSee` 还会先计算 Sable 世界位置，未订阅的普通玩家也可能负担这一额外计算。

在稳定 20 TPS 下，仅这条轮询路径的调用次数约为 `4 × 观看人数 × 维度跟踪实体数`。多名玩家看同一摄像机时，姿态解析可以共享，实体刷新仍按观看者分别执行。

| 观看人数 | 跟踪实体数 | 每秒额外调用量级 |
|---:|---:|---:|
| 1 | 2,000 | 8,000 |
| 5 | 5,000 | 100,000 |
| 10 | 10,000 | 400,000 |
| 20 | 20,000 | 1,600,000 |

**推荐修复**　分别维护期望区块、已发出初始包的区块和已建立的远程实体配对。初始包发出后补做配对，撤订时先移除对应的远程可见性，再对曾配对实体重新执行原版判定，保留仍由玩家主视角或另一路镜头覆盖的实体，最后释放不再使用的区块。普通移动沿用原版跟踪，额外处理 Sable 投影跨区块的情况。无订阅时在坐标投影前返回。

**验收**　静止订阅稳定后，摄像机触发的周期性全表扫描应为零。初次发送、移动穿越边界、两路重叠、镜头停机和玩家离开时均无漏配对、重复生成或残留实体。

### H6　空订阅请求绕过限流，并在没有订阅时触发全量清理

**位置**　[CameraViewing.java 52–71](../src/main/java/com/shiningstage/create_shining_stage/camera/CameraViewing.java#L52-L71) · [CameraViewing.java 157–175](../src/main/java/com/shiningstage/create_shining_stage/camera/CameraViewing.java#L157-L175) · [CameraChunkMapMixin.java 28–31](../src/main/java/com/shiningstage/create_shining_stage/mixin/camera/CameraChunkMapMixin.java#L28-L31)

**触发与证据**　空列表在 5 tick 限流检查之前进入 `remove`。即使找不到对应的观看记录，代码仍会调用 `clear`，发送空快照并刷新全部跟踪实体。现有限流时间还会随观看记录一起删除。

**推荐修复**　取消订阅应幂等。仅在当前连接确有状态需要撤销时清理一次，将请求频率记录与观看记录分开。第一次有效停止应及时生效，重复空请求应直接返回。退出、换维度、复活和关服使用独立的强制清理入口，旧玩家实例不能清掉同 UUID 的新会话。

**验收**　无订阅时重复取消不会发送无意义快照或扫描实体。活动订阅首次取消后立即停止远程观看，正常重新订阅可恢复。换维度、重连和超时仍能完成清理。

<a id="medium"></a>

## 3. 中优先级发现

### M1　两个来源仍可在同一帧触发八次世界渲染

**位置**　[ClientCameraFeeds.java 47–53](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraFeeds.java#L47-L53) · [ClientCameraFeeds.java 171–217](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraFeeds.java#L171-L217) · [ClientCameraFeeds.java 241–268](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraFeeds.java#L241-L268) · [ClientCameraFeeds.java 339–343](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraFeeds.java#L339-L343)

**触发与影响**　画面键包含来源和逻辑宽高。一个镜头绑定八种尺寸时会有八份独立画面。每份单独限速至 20 FPS，使用同一个时间戳判断到期，首次更新或同步到期时可能集中在同一帧。稳定保留八份且渲染能力充足时，理论上限为每秒 160 次额外世界渲染。小屏减少的是像素工作量，世界遍历、实体绘制和状态切换依然存在。

**推荐修复**　引入跨画面的总调度预算。优先首次可见和等待最久的画面，分散到期时间，超出预算的画面继续显示上一张有效图。保留独立尺寸与双缓冲。把“单画面最高 20 FPS”和“全部画面每帧最多拍摄几次”分开配置或统计。首版可从每帧 1–2 次开始评估，最终值依据实测决定。

**验收**　同源八种尺寸及双源混合尺寸下，记录每帧世界渲染次数、最长画面等待时间及帧时间分位数。不得出现低优先级画面永久饥饿、尺寸串用或等待时反复闪黑。

### M2　每次 Sodium 拍摄前后都会遍历所有已加载渲染区域

**位置**　[SodiumCameraRenderState.java 50–79](../src/main/java/com/shiningstage/create_shining_stage/compat/sodium/SodiumCameraRenderState.java#L50-L79) · [SodiumCameraRenderState.java 109–135](../src/main/java/com/shiningstage/create_shining_stage/compat/sodium/SodiumCameraRenderState.java#L109-L135) · [SodiumCameraRenderState.java 185–197](../src/main/java/com/shiningstage/create_shining_stage/compat/sodium/SodiumCameraRenderState.java#L185-L197)

**触发与影响**　每次进入和退出拍摄都通过反射调用各区域的 `clearAllCachedBatches`，并要求重新计算可见列表。若 M1 的八份画面同帧到期，单帧可有 16 次全区域遍历。按每秒 160 次拍摄推算，上限为每秒 320 次遍历。这里统计的是绘制指令缓存失效，与地形网格重建是不同的工作。

**推荐修复**　先以 M1 减少拍摄次数，再统计实际访问的区域。评估按视角分离绘制批缓存，或只清理被前后视角接触的区域。现有逻辑用于防止地形闪烁和串画面，保留完整清理作为兼容回退。不要直接删除队列隔离或缓存失效。

**验收**　主视角与两个方向相反的镜头轮换，包含相同投影与不同尺寸。统计每次失效的区域数，同时确认无远处地形闪烁、网格缺失或主视角构建队列丢失。

### M3　动态摄像机索引把正常的查询未命中当作缓存失效

**位置**　[ClientCameraSources.java 45–54](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraSources.java#L45-L54) · [ClientCameraSources.java 104–125](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraSources.java#L104-L125)

**触发与影响**　查询目标 UUID 时，只要某个结构没有该摄像机，`findById` 就会删除这整个结构的索引并重新扫描方块表。目标已拆除、尚未同步或位于最后一个结构时，大量无关结构会反复重建索引。单帧姿态缓存只能消除该帧中同一来源的重复解析。

**推荐修复**　让索引与结构数据版本绑定，正常未命中直接返回。结构重新读取、捕获方块替换、身份修改时失效。对原本命中但 NBT 身份已经变化的条目做受控重建。复用项目中 [ContraptionMixin.java 30–45](../src/main/java/com/shiningstage/create_shining_stage/mixin/spotlight/ContraptionMixin.java#L30-L45) 的结构读入时机，并补上增量修改路径。

**验收**　多座静止结构中只有一台摄像机，分别查询存在与不存在的 UUID。预热后未变化的结构不再每帧重建，重新装配或替换摄像机后能恢复正确查找。

### M4　大屏幕墙整批加载时可能出现平方级拓扑计算

**位置**　[MonitorBlockEntity.java 36–45](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorBlockEntity.java#L36-L45) · [MonitorTopologyLifecycle.java 69–78](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorTopologyLifecycle.java#L69-L78) · [MonitorBlock.java 114–122](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorBlock.java#L114-L122) · [MonitorWall.java 73–146](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorWall.java#L73-L146)

**触发与影响**　每个成员加载或收到相邻变化时都可以按位置调度刷新。每个位置的刷新又会广度优先遍历整个连通分量，重算模型和绑定。若 N 个不同成员各执行一次完整刷新，成员访问量为 N²，尚未计入相邻方块读取、临时集合和同步开销。

| 整墙尺寸 | 成员数 | 各成员独立遍历一次时的成员访问量 |
|---|---:|---:|
| 10 × 10 | 100 | 10,000 |
| 32 × 32 | 1,024 | 1,048,576 |
| 64 × 64 | 4,096 | 16,777,216 |

**推荐修复**　按服务端维度收集待处理位置，tick 末统一分析。每完成一个连通分量就标记所有已访问成员，跳过同批次重复入口。拆屏时保留原位置四周可能分裂出的各组入口。未完整加载的区域保留原绑定和模型，边界恢复后重试。大批次可以分多个服务端 tick 处理，但单面墙的绑定决策需保持一致。

**验收**　整墙载入、连续扩展、中央拆分、旋转、跨区块卸载再恢复。记录每个分量每批次的实际分析次数，稳定情况下应为一次，分裂后的两侧都能刷新。

### M5　移动端点查找与选屏线框反复全局扫描

**位置**　[MonitorBinding.java 82–107](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorBinding.java#L82-L107) · [CameraViewing.java 184–212](../src/main/java/com/shiningstage/create_shining_stage/camera/CameraViewing.java#L184-L212) · [CameraBlockItem.java 27–45](../src/main/java/com/shiningstage/create_shining_stage/camera/CameraBlockItem.java#L27-L45) · [CameraBlock.java 72–96](../src/main/java/com/shiningstage/create_shining_stage/camera/CameraBlock.java#L72-L96) · [MonitorBindingOutliner.java 65–94](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorBindingOutliner.java#L65-L94) · [MonitorBindingOutliner.java 111–131](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorBindingOutliner.java#L111-L131)

**触发与影响**　查不到静态设备后，服务端会扫描维度内所有实体及有关结构的方块表。摄像机姿态已有同 tick 共享，但显示器查找仍会重复执行。放置预检和实际绑定各解析一遍，物品最多选择 256 组。客户端手持选屏物品时也会逐目标扫描显示器和动态结构。

**推荐修复**　短期在同一 tick 或同一放置操作内批量解析目标并复用有效结果，提交前复核身份。长期按维度维护 UUID 到静态 BE 或“结构实体与局部位置”的索引，记录结构换代和卸载。客户端与服务端独立维护，避免保存跨世界强引用。与 M3 共用结构变更通知。

**验收**　使用大量结构、多个观看者、无效选择及 256 组选择。稳定状态下，扫描次数不再随目标数量乘以整个世界的实体或方块数。装配、拆卸、失效后不命中旧设备。

### M6　部分只读查询仍可能创建临时票据或同步等待

**位置**　[MonitorWall.java 116–152](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorWall.java#L116-L152) · [MonitorBinding.java 67–79](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorBinding.java#L67-L79) · [CameraBlockEntity.java 100–107](../src/main/java/com/shiningstage/create_shining_stage/camera/CameraBlockEntity.java#L100-L107) · [CameraViewing.java 184–187](../src/main/java/com/shiningstage/create_shining_stage/camera/CameraViewing.java#L184-L187) · [MonitorBlockEntity.java 114–120](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorBlockEntity.java#L114-L120)

**触发与证据**　服务端的 `hasChunkAt` 可以在持有者票据等级符合要求、FULL 数据还没准备好时返回真。后续 `Level.getBlockState` 和 `getBlockEntity` 可能走要求区块存在的路径。原版缓存未命中时，`ServerChunkCache.getChunkFutureMainThread` 可添加 `TicketType.UNKNOWN` 并等待完成。风险集中在拓扑边界、旧绑定迁移和端点核对。订阅半径枚举本身已经使用 `getChunkNow`。

**推荐修复**　服务端只读助手先取得当前可读的 `LevelChunk`，再直接读取区块内状态和已有 BE。区块加载中、BE 尚未就绪或状态不明时推迟处理，不把它当作确定拆除。核对 NeoForge 的 `currentlyLoading` 分支。保留 Create 虚拟世界和 Sable 特有的读路径。正常写入仍使用正式方块更新接口。

**验收**　反复跨越加载边界，观察查询引起的票据与主线程等待。缺失边界只应暂停和重试，不应因观看或选屏生成区块、延长加载或覆盖已有绑定。

### M7　允许发送 FULL 区块，但后续增量更新与发送依赖没有同时补齐

**位置**　[CameraChunkMapMixin.java 33–55](../src/main/java/com/shiningstage/create_shining_stage/mixin/camera/CameraChunkMapMixin.java#L33-L55) · [CameraChunkSubscriptions.java 44–74](../src/main/java/com/shiningstage/create_shining_stage/camera/CameraChunkSubscriptions.java#L44-L74) · [CameraChunkSubscriptions.java 83–106](../src/main/java/com/shiningstage/create_shining_stage/camera/CameraChunkSubscriptions.java#L83-L106) · [CameraViewing.java 128–136](../src/main/java/com/shiningstage/create_shining_stage/camera/CameraViewing.java#L128-L136)

**触发与证据**　原版 `ChunkHolder.getChunkToSend` 在发送依赖未完成或区块未达到 ticking 时都可能返回空。当前全局回退只要有观看者需要该坐标，且 `getChunkNow` 返回光照正确的区块，就允许发送。光照正确标志不能证明所有发送依赖均已完成。原版 `blockChanged` 和 `sectionLightChanged` 又依赖 ticking 区块。仅向接收人列表加入观看者，无法补发从未被原版记录的变化。

**影响**　远程画面可能首次显示正常，随后停留在旧方块、BE 或光照状态。区块坐标集合未变化时，晋升为 ticking 也未必触发重新发送。全局回退还可能影响同一坐标的普通玩家发送路径。

**推荐修复**　区分“希望观看”“满足发送依赖”“初始包已发出”“可持续提供增量”四种条件。优先让原版正常发送，补充路径仅服务于对应的远程请求，保留发送依赖、批次和确认机制。若保留 FULL 静态快照，在区块进入 ticking 或重新就绪时补发一次权威快照。若暂时无法保证一致性，则延迟远程发送并明确其可用条件。先发送保留范围，再发送区块，初包发出后才允许增量和 H5 的实体配对。

**验收**　覆盖 FULL 停留、晋升、降级、光照待处理、卸载重载和原版视距重叠。首次出现及后续方块、BE、光照变化一致，普通玩家的发送等待条件没有被放宽。

<a id="low"></a>

## 4. 低优先级发现

### L1　合并屏幕时，失效的旧来源可能覆盖可用绑定

**位置**　[MonitorWall.java 97–112](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorWall.java#L97-L112)

**触发与影响**　合并时按左下角开始的顺序选择第一份非空位置记录。若该镜头已经拆除，后面的可用绑定会被覆盖。镜头暂时卸载、已装配移走时也可能在旧位置找不到它。

**推荐修复**　区分已确认可用、暂不可判定和已确认失效。保留确定性顺序，不能仅凭旧位置为空判死。无法可靠判断且存在冲突时，推迟破坏性覆盖或保留各成员来源供重新绑定。

**验收**　分别把已拆除、已卸载、装配移走的左侧来源与有效右侧来源合并，确认不误删可恢复绑定，最终选择符合明确规则。

### L2　订阅和绘制对两个来源名额采用不同排序

**位置**　[ClientCameraViewing.java 31–61](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraViewing.java#L31-L61) · [ClientCameraFeeds.java 111–127](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraFeeds.java#L111-L127) · [ClientCameraFeeds.java 171–184](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraFeeds.java#L171-L184)

**触发与影响**　订阅按运行状态和屏幕距离决定，绘制按上一帧请求插入顺序选取前两个有效来源。三路以上同时可见时，可能传输了未绘制的来源，或优先绘制较远的本地画面。

**推荐修复**　共享候选来源及排序规则，以 UUID 为主要身份，旧存档才回退到位置。分别处理可立即绘制、等待远程数据、已停机以及仅可本地观看的来源。保留远程恢复探测和稳定的同分排序。

**验收**　三路以上混合本地与远程镜头，缓慢转动视角。可用近屏优先，远端停机后可恢复，稳定可见时不因方块绘制顺序持续换源。

### L3　Iris XHFP 裁剪透明度固定为 0.1

**位置**　[SodiumFeedShaderCompat.java 22–30](../src/main/java/com/shiningstage/create_shining_stage/compat/sodium/SodiumFeedShaderCompat.java#L22-L30) · [SodiumFeedShaderCompat.java 77–95](../src/main/java/com/shiningstage/create_shining_stage/compat/sodium/SodiumFeedShaderCompat.java#L77-L95) · [兼容方案第 13 节](iris-camera-compatibility.md#L674)

**触发与影响**　Iris XHFP 顶点编码缺失 Sodium 原生材质裁剪信息，当前代码为支持片元丢弃的画面统一采用本地 BSL 配置值。其他材质或光影包边缘可能过度裁剪或留下残边。

**推荐修复**　优先使用可以可靠取得的材质信息。无法恢复原值时保留明确的兼容默认值，允许覆盖，并把影响着色器的参数纳入缓存键。不要直接移除修正，以免透明像素重新变成实色。

**验收**　检查草、树叶、带镂空的模组方块和半透明玻璃，并比较不同光影包、开关光影及资源重载后的表现。

### L4　取消最后一次选择后空列表组件仍然存在

**位置**　[MonitorSelections.java 72–90](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorSelections.java#L72-L90) · [ModBlocks.java 100–104](../src/main/java/com/shiningstage/create_shining_stage/registry/ModBlocks.java#L100-L104)

**触发与影响**　右键取消最后一组选屏会写入空列表，而潜行清空直接移除组件。两种物品选择数均为零，但组件不同，可能无法与普通摄像机堆叠。

**推荐修复**　若最终选择为空，统一调用 `clear(stack)`，一并清除旧版组件。只操作本功能拥有的组件。

**验收**　从同一堆摄像机中取出一个，选择后再次点击取消。与未选屏摄像机重新合并，并对比潜行清空和旧存档迁移后的行为。

### L5　移动显示器拒绝副手摄像机

**位置**　[MonitorMovingInteractionBehaviour.java 19–25](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorMovingInteractionBehaviour.java#L19-L25) · [MonitorBlock.java 135–158](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorBlock.java#L135-L158) · [MonitorBindingOutliner.java 52–57](../src/main/java/com/shiningstage/create_shining_stage/monitor/MonitorBindingOutliner.java#L52-L57)

**触发与影响**　普通显示器按实际交互手处理，线框也读取双手物品，但动态结构路径显式拒绝副手。相同设备在装配前后可能出现交互差异。

**推荐修复**　先核对 Create 的双手事件转发，在主手未消费时允许副手摄像机选择，避免一次点击触发两次切换。若有意只支持主手，应统一提示和行为。

**验收**　覆盖主手空、副手摄像机，双手摄像机及主手持扳手三种组合。每次点击只执行一次符合预期的动作。

<a id="risks"></a>

## 5. 待验证风险

下列四项有明确的代码依据，但仍缺运行时证据。应先验证影响，再决定是否修改第三方适配。

### R1　Veil 静态相机可能延长旧世界的存活时间

**位置**　[ClientCameraFeeds.java 84–97](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraFeeds.java#L84-L97) · [ClientCameraFeeds.java 279–293](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraFeeds.java#L279-L293) · Veil `VeilLevelPerspectiveRenderer.CAMERA`

本模组重置时清空了观察者。Veil 的静态副视角相机继承原版 `Camera`，后者在 `setup` 保存世界和实体引用。审查到的路径中没有看到与本次拍摄对应的 `reset()`。可能滞留最近一次拍摄使用的世界，不能据此推断每次换世界都会累积泄漏。

**验证与处理**　退出世界后、下一次拍摄前检查旧 `ClientLevel` 的强引用链。如果证实由该相机持有，优先使用 Veil 支持的释放入口，或在本模组拥有的副视角结束后安全解除引用。不得重置其他模组正在使用的相机。

### R2　远程区块查询可能与主线程缓存更新并发

**位置**　[ClientCameraChunks.java 16–46](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraChunks.java#L16-L46) · [ClientCameraChunks.java 89–116](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraChunks.java#L89-L116) · [ClientChunkCacheMixin.java 52–60](../src/main/java/com/shiningstage/create_shining_stage/mixin/camera/ClientChunkCacheMixin.java#L52-L60)

原版后台可见性和网格任务能够经 `hasAllNeighbors` 查询区块。远程缓存使用普通集合，`get` 还会调用可能释放旧世界状态的 `bind`。实际是否读到正在修改的数据取决于任务时序与后端。

**验证与处理**　记录远程缓存读写线程及世界归属，重点观察移动镜头、切维度和重载期间。让所有权切换、卸载回调和光照清理只在主线程执行。后台使用原子发布的只读索引，世界不符时直接返回空。仅替换为并发容器无法解决查询隐式卸载的问题。

### R3　水下雾色的过渡历史可能在视角间共享

**位置**　[CameraLevelRendererMixin.java 17–32](../src/main/java/com/shiningstage/create_shining_stage/mixin/camera/CameraLevelRendererMixin.java#L17-L32) · [CameraLightTextureMixin.java 12–24](../src/main/java/com/shiningstage/create_shining_stage/mixin/camera/CameraLightTextureMixin.java#L12-L24) · [CameraPerspectiveContext.java 13–24](../src/main/java/com/shiningstage/create_shining_stage/camera/CameraPerspectiveContext.java#L13-L24)

原版 `FogRenderer` 的水下目标雾色、上次雾色与过渡起点为静态字段。摄像机独立光照贴图和 Boss 效果隔离没有覆盖这些变量。主视角和镜头位于不同水下群系时，连续拍摄可能反复改变过渡历史。

**验证与处理**　分别检查主视角在水下、摄像机在水下及两路镜头水色不同的场景。若确认串色或过渡反复重启，按来源隔离历史，在副视角退出和异常时恢复主视角的完整过渡状态。

### R4　可选模组版本变化可能让兼容逻辑部分失效

**位置**　[SodiumCameraRenderState.java 147–182](../src/main/java/com/shiningstage/create_shining_stage/compat/sodium/SodiumCameraRenderState.java#L147-L182) · [SodiumFeedShaderCompat.java 55–95](../src/main/java/com/shiningstage/create_shining_stage/compat/sodium/SodiumFeedShaderCompat.java#L55-L95) · [DhMixinPlugin.java 10–26](../src/main/java/com/shiningstage/create_shining_stage/mixin/camera/dh/DhMixinPlugin.java#L10-L26) · [DistantHorizonsTemporalAaMixin.java 19–33](../src/main/java/com/shiningstage/create_shining_stage/mixin/camera/dh/DistantHorizonsTemporalAaMixin.java#L19-L33) · [DistantHorizonsTemporalJitterMixin.java 20–34](../src/main/java/com/shiningstage/create_shining_stage/mixin/camera/dh/DistantHorizonsTemporalJitterMixin.java#L20-L34) · [DH Mixin 配置](../src/main/resources/create_shining_stage.dh.mixins.json)

Sodium 使用私有字段反射，着色器修补依赖源码字符串。DH 使用方法描述符、字段访问顺序与可选注入。版本变化可能使其中一部分跳过，其他部分仍然启用。DH 3.3.3 是本次适配目标，其抗抖效果没有经过游戏验证。

**验证与处理**　建立各适配功能的就绪状态，检测关键注入和着色器替换是否成套生效。缺少关键能力时只降级受影响的画面路径，按组合记录一次诊断。验证无可选模组、只装 Sodium、Sodium 配 Iris、DH 单独启用及三者共存。主视角 TAA、光影开关和画面稳定性都要独立检查。

<a id="backend"></a>

## 6. 推荐的远程地形设计

### 6.1 分清数据到达和地形可绘制

一次远程观看至少需要下列环节全部成立。定位故障时应从服务器授权开始逐层确认，避免仅凭屏幕颜色判断网络或渲染是否正常。

| 环节 | 需要确认的事实 | 相关问题 |
|---|---|---|
| 显示器与来源 | 服务端、现有玩家、新跟踪玩家解析到同一摄像机 UUID | H4、M8、M9、L1 |
| 区块授权与发送 | 合法目标、保留范围先到、初包安全发出、增量有来源 | H5、H6、M6、M7 |
| 客户端数据 | 正确世界中存在对应坐标的区块、BE 和光照，原版与远程缓存归属清晰 | H2、R2 |
| 网格与可见性 | 地形后端拥有远程坐标的有效网格，且本次视角可以选中它们 | H2、H3、M2 |
| 画面发布 | 正确来源和尺寸完成离屏渲染，前后缓冲安全交换 | M1、L2、L3、R3、R4 |

### 6.2 共用部分与后端职责

```text
显示器可见性、来源优先级、姿态与录制距离
                    │
       服务端订阅与客户端区块缓存
                    │
          远程地形后端（按环境选择）
            ┌───────┴───────┐
       原版区段管理       Sodium 区段管理
       独立 ViewArea      补齐状态通知
            └───────┬───────┘
             Veil 副视角渲染
                    │
        按逻辑尺寸分配的双缓冲与 UV 切片
```

**保留公共实现。** 方块和 BE、绑定与墙体、Create/Sable 姿态投影、服务端观看协议、客户端远程数据、独立光照和显示器图像缓冲继续共享。Iris 的副视角使用 Vanilla pipeline 是现有兼容策略。DH 按可用性补充远景，不承担普通区块网格生成职责。

**第一步，修复 Sodium 通知。** 复用 Sodium 的绝对坐标区段管理。将首次接收、光照就绪、移交、最终卸载四种状态分别接入，验证 H2。与 M2 分开提交，先让地形稳定出现，再减少多余失效。不要让公共代码在未安装 Sodium 时加载其类。

**第二步，验证原版独立区段。** 第一版只支持一个静止的远程摄像机，验证区段原点、邻接读取、构建上传和视锥。让 Veil 的副视角可见性计算读取该镜头的区域。在普通视角恢复后，主相机所持区段、可见列表、调度器相机和脏标记必须保持正确。仅切换可见列表不足以满足这些条件。

**第三步，处理移动、重叠和资源回收。**

- 一个世界中的一个活动来源共用一套地形区段。所有尺寸复用地形网格，各尺寸仍按自己的投影和可见列表绘制。优先以 UUID 区分镜头，旧绑定可临时回退到维度及位置。
- 区段覆盖应随实际普通区块范围和客户端预算调整。不要按最大录制距离 32 直接创建两套完整 32 区块半径的渲染区。先估算区段数量、待构建任务与显存，再确定驻留上限。
- 镜头跨区块移动时只回收离开的区段，保留重叠部分。按真实世界坐标把方块、区段和光照更新路由到覆盖它们的所有视角。主视角也应先检查真实覆盖范围，避免原版取模误伤。
- 为异步构建附带世界、来源及区段版本。迟到结果必须在上传前核对归属。停机、最后一块屏幕离开、维度切换和资源重载时撤销任务并在渲染线程释放资源。
- 使用作用域和 `finally` 恢复所有临时替换的状态。异常时停止受影响的拍摄并保留主视角。不要通过每帧移动玩家的 `ViewArea` 来复用全部网格。

**过渡安排。** 独立区段尚未验证时，可以先保留原版视距内观看，并对超出已支持范围的镜头给出明确提示，避免持续订阅无法绘制的远程区域。这是阶段性选择，长期目标仍是两种后端都支持远程观看。无需把 Sodium 设为整个模组的硬依赖。

<a id="plan"></a>

## 7. 实施顺序与验收矩阵

### 7.1 建议拆分为四轮

| 轮次 | 涉及发现 | 完成条件 |
|---|---|---|
| 1　稳定性与服务端成本 | H1、H6、H5 | 线框不再对空形状取边界，取消幂等，首次配对和退出正确，静态订阅不再全表轮询 |
| 2　远程数据与地形 | M6、M7、H2、H3、R2 | 服务端只读边界与初包时序明确，两种后端分别证明远程地形和增量更新可用 |
| 3　多人绑定与存档 | H4、M8、M9、L1 | 当前玩家、后来玩家和重新加载的存档一致，放置取消和复制不破坏原绑定 |
| 4　调度、兼容与交互 | M1–M5、L2–L5、R1、R3、R4 | 世界渲染和结构扫描有预算，跨视角与资源释放通过组合验证，交互规则统一 |

第二轮中，先将服务器可发送条件和客户端缓存归属固定，再分别验证两个地形后端。第三轮可提前独立开展。第四轮中的 M4 在大型屏幕墙是主要使用场景时可提前至第一轮。

### 7.2 建议的运行验收场景

以下清单尚未执行。每轮保留相同世界、镜头方向和屏幕组合的基线，分别记录正确性和成本。远程地形场景需要目标区域由其他正常机制维持加载，同时确保观察者在首次观看前没有靠近过摄像机。

| 场景 | 操作及关键观察点 |
|---|---|
| 原版与 Sodium 分开验证 | 先关闭 DH，比较本地与相距约 2,000 格的镜头。远处放置近景地标、动态实体和可切换光源，分别确认网格、配对及光照。 |
| 区块状态变化 | 在 FULL 与 ticking 状态间切换，跨越玩家缓存边界，改变方块和 BE。检查先保留再发包、初包后才增量、最后一个使用者退出才释放。 |
| 订阅与停机 | 录制距离依次取 0、1、4、8、32。核对每路普通区块上限分别为 0、25、121、361、361。重叠去重，远端恢复可见，超过 96 格不再申请远程订阅。 |
| 跨维度和断线 | 观看中换维度、同维度复活、断线重连、资源重载及超时。观察旧世界消息、实体配对、缓存、待上传网格与图像附件。 |
| 拆分、合并与选屏 | 从单屏、长条、矩形变成缺角再补齐，跨区块卸载并恢复。手持已选择物品时拆屏、转向、取消、重新堆叠。 |
| 移动与多人 | 静态、Create、Sable 及嵌套场景分别移动、旋转、改绑、重载和拆装。后来进入跟踪范围的玩家必须取得最新绑定。 |
| 放置和复制 | 覆盖成功、受保护区域取消、目标在提交前失效、同维度复制。核对原屏幕来源、副本 ID、物品选择及提示。 |
| 性能 | 比较无观看、单源单尺寸、单源八尺寸、双源多尺寸、同镜头多人观看和大墙整批加载。记录帧时间、服务端 tick 耗时和调用次数。 |
| 光照与可选模组 | 比较 Iris 开关、药水、Boss、不同水下群系。DH 远景使用静止镜头，仅移动玩家，再轮换双镜头，检查主画面历史帧、抖动及串色。 |

### 7.3 建议记录的指标

- **服务端**　每秒由摄像机额外触发的实体检查次数、首次配对延迟、每批次墙体分析次数、动态结构全表扫描次数、区块发送量及每 tick 耗时的中位数和第 95 百分位。
- **客户端**　每帧额外世界渲染次数、最长画面等待时间、Sodium 区域失效次数、待构建和待上传区段数、每帧耗时的中位数及第 95、99 百分位。
- **资源与正确性**　区分原版与远程持有的区块数、已登记就绪的区块数、有效网格数、基础画面附件与网格资源占用、卸载后旧世界的强引用路径。计数可按需开启，避免逐区块常驻打印日志。

<a id="evidence"></a>

## 8. 依赖证据索引

以下定位便于后续核查，行号对应本次查看的本地依赖源码。Sodium 使用字节码中的方法和注入目标定位。更新依赖后应以实际版本重新确认。

| 发现 | 依赖与对应方法 | 关键事实 |
|---|---|---|
| H1 | Minecraft `Minecraft.java` 1165–1168、1198–1201，`VoxelShape.java` 37–39 | 客户端 tick 在渲染帧前运行，空形状取边界会抛异常 |
| H2 | Sodium 0.8.13 `mixin.core.world.map.ClientChunkCacheMixin.onChunkLoaded`、`ClientPacketListenerMixin.onLightDataReceived`、`ChunkTracker.updateMerged` | 原方法内部调用点登记区块数据，光照另行登记，邻域状态共同决定网格就绪 |
| H3 | Veil 4.3.2 `forge.mixin.client.perspective.vanilla.LevelRendererMixin` 56–83、`VeilSectionOcclusionGraph` 33–53，Minecraft `ViewArea` 74–118 | 副视角使用已有区域，原版区段按主视角定位、按取模查找 |
| H4 | Create 6.0.10-280 `AbstractContraptionEntity` 427–430、604–618，`Contraption` 659–663、906–940、985–989 | 实际方块 NBT 与出生同步标签分开保存，出生数据优先使用更新标签 |
| H5、H6 | Minecraft `ChunkMap.TrackedEntity.updatePlayer` 1327–1344，`PlayerChunkSender` 50–83、85–110 | 原版按可见性增删配对，待发送队列在实际发送循环前移除所选区块 |
| M6 | Minecraft / NeoForge `Level` 197–208、406–412、805–812，`LevelReader` 136–138，`ServerChunkCache` 136–166、173–199、227–263 | 票据等级、即时可读与允许等待或加载是不同的条件 |
| M7 | Minecraft `ChunkHolder` 96–114、133–164，`ChunkMap` 721–729、862–865、1231–1239 | 初包需考虑发送依赖，变化记录依赖 ticking 状态 |
| M8 | Minecraft `BlockItem.place` 57–100，NeoForge `CommonHooks.onPlaceItemIntoWorld` 594–670 | 物品回调先运行，放置事件随后决定是否恢复方块快照 |
| M9 | Minecraft `CloneCommands` 259–264、310–315 | 自定义 BE 数据随复制保存并加载 |
| R1、R3 | Veil `VeilLevelPerspectiveRenderer` 40、106、179–221，Minecraft `Camera` 29–51、232–236，`FogRenderer` 36–78、144 | 相机保留世界和实体引用，水下雾色过渡依赖静态历史 |
| R2 | Minecraft `SectionOcclusionGraph` 124–129、320–324，`SectionRenderDispatcher.RenderSection` 323–336 | 后台可见性任务存在邻区块查询路径 |

**交付边界**　本报告只记录审计结论、修复建议和后续验收条件，不代表上述修改已经合入或经过运行验证。
