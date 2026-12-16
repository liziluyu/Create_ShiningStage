# 摄像头与显示器渲染兼容性复审

2026-12-16 · Minecraft 1.21.1 · NeoForge 21.1.235 · 分支 `1.21.1neoforge`

**建议保留现有架构。** 原版与 Sodium 各自负责地形，Veil 组织副视角渲染，Iris 让镜头走 Vanilla 管线，DH 只补充远景。显示器继续采样前缓冲的颜色纹理。按这四项限定范围，自写渲染器或增加第二套常驻网格的收益很低，也解决不了视距重建、跨视角历史和恢复失败的问题。

**现有结构足以继续维护，但还不能认定所有组合都已稳定。** 最先应修的是视距变化时可能把旧状态写回新渲染器，以及共享状态恢复失败后仍继续拍摄。这两条路径都可能影响玩家主画面。

本报告以本地源码和依赖字节码为依据，仅审查渲染状态隔离、兼容层职责和异常恢复。没有运行客户端、编译或测试。文中的“已确认”指可从代码确定的调用或赋值。“风险”表示触发条件或可见后果仍需实机核实。后文的接口、修复和验收均为建议。

## 1. 结论与修复顺序

| 优先级 | 编号 | 问题 | 建议先做的改动 |
| --- | --- | --- | --- |
| P0 | A1 | 视距变化可能在拍摄期间替换原版网格或 Sodium 管理器 | 在交换任何状态前检查宿主是否稳定，必要时跳过本次拍摄 |
| P0 | C1 | 世界渲染异常与单个目标分配异常共用处理，恢复失败后还可能继续拍下一路 | 区分失败阶段，先恢复、再决定是否继续和发布 |
| P1 | C2 | 失败画面仍被选中、分配预算并续订 | 在选来源和分配尺寸之前排除不可拍项，保留有限恢复探测 |
| P1 | A2 | 原版透明排序任务可能读到另一个视角的位置，全局方块实体集合跨视角共享 | 按任务保存排序基准，按区段所有权管理全局方块实体 |
| P1 | A3 | Sodium 额外推进相机移动、透明排序和帧计时 | 先区分必须共享的网格工作与玩家专有的移动历史 |
| P1 | A4 | Iris 阴影绘制可能触发观看申请 | 用现有 Iris API 排除阴影阶段的需求写入 |
| P1 | A5 | DH 混用相机移动速度，短距离仍写全局状态，TAA 钩子可能不完整 | 隔离速度采样，按本次拍摄统一决定是否绘制远景 |
| P2 | B1 | 可选模组之间直接读取实现细节，失败通知不统一 | 随上述修复收窄依赖，避免额外引入通用插件框架 |

P0 优先保护玩家主视角。P1 处理正常使用时的显示、性能和恢复问题。P2 可随相关类改动一起完成，不必先做全项目重构。

## 2. 状态隔离

### A1　视距重建会改变被恢复的对象

**触发链已确认，实际出现频率待验证。** 服务端下发新的区块半径后，`ClientPacketListener.handleSetChunkCacheRadius:2364–2369` 更新客户端选项和区块缓存。若有效视距变化且玩家视角尚未完成重建，下一帧 `Minecraft:1198–1203` 会先派发 `RenderFrameEvent.Pre`。此时有到期的镜头就会先进入世界渲染。

| 路径 | 拍摄前持有的对象 | 进入镜头后可能发生的变化 | 退出风险 |
| --- | --- | --- | --- |
| 原版 | `RemoteCameraTerrainMixin:46–54` 暂存玩家 `ViewArea`，换入镜头网格 | `LevelRenderer.setupRender:815–821` 在 Veil 的 `camera` 注入点之前检查视距。若调用 `allChanged:716–751`，会释放当前网格、创建新网格并重置遮挡图 | 镜头网格已被释放，`finally` 又把旧玩家网格写回。遮挡图可能仍指向新建网格，镜头缓存也可能保留已释放的区段 |
| Sodium | `SodiumCameraRenderState.capture:39–79` 持有旧管理器、队列和收集器 | `SodiumWorldRenderer.setupTerrain` 字节码偏移 21–39 在视距不一致时调用 `reload`，`initRenderer` 销毁旧管理器并创建新实例 | Veil 的列表与队列 setter 查找当前管理器，项目的收集器还原却操作原管理器。旧列表和队列可能进入新实例 |

**修复建议。** 计划拍摄前，原版比较 `LevelRenderer.getLastViewDistance()` 与玩家有效视距。Sodium 检查自己的 `renderDistance` 和当前管理器。使用玩家有效视距，不能拿镜头录制距离比较。若不一致，让玩家主视角先完成重建，本帧跳过拍摄并保留仍有效的前缓冲，下一帧重新检查。

原版网格和 Sodium 快照都记录进入时的对象身份与重建代次。退出时一旦对象已更换，禁止把旧对象的状态回填给新对象，作废相应镜头资源并停止这批拍摄。**只改项目的 `close()` 仍然太晚**，Veil 在此之前已经尝试恢复自己的列表。预检查是第一道防线，若仍存在拍摄中重建，需要在 Veil 恢复点核对所属管理器，或走受控重建路径。

### A2　原版独立网格仍共享调度器

当前按镜头保留 `ViewArea` 是合理的。`ClientCameraTerrain:25–51` 已隔离区段实例，`RemoteCameraTerrainMixin:57–63` 也阻止镜头编译完成事件进入玩家遮挡图。还要处理下列状态。

**可见列表与相机。** Veil 原版 `LevelRendererMixin:56–84` 在 `setupRender` 中换入 `visibleSections`，设置实体视距倍率和区段调度器相机。列表和倍率依赖 `renderLevel` 正常到达 TAIL 才恢复。调度器相机通常由后续玩家渲染重写。建议扩展已有 `renderLevel` 外层保护，在同一代对象上用 `finally` 恢复入场列表引用、`Entity.getViewScale()`、调度器相机和 `x/y/zTransparentOld`。镜头自己的透明重排位置按来源保留，防止每帧把切镜头当成长距离移动。

**异步透明排序。** `SectionRenderDispatcher:494–498,545–566,620–635` 在重建或重排任务实际执行时调用 `createVertexSorting()`，该方法读取共享调度器的当前相机。镜头提交的任务可能在玩家相机恢复后才运行，反过来也成立。只补 `finally` 无法解决。建议让任务在创建时记录其所属视角和排序位置，使用区段的实际原点计算相对距离，并在区段移动、退役或世界切换后拒绝过期结果。不要让工作线程依赖渲染线程的 `ThreadLocal`。

**全局方块实体。** `SectionCompiler:132–133` 把允许离屏绘制的方块实体放入全局集合。本项目聚光灯和冷焰火机都走这条路。`RenderSection.updateGlobalBlockEntities:462–473` 最终写入同一个 `LevelRenderer.globalBlockEntities`。原版 `releaseBuffers:371–380` 清任务和缓冲，没有逐项撤销全局登记。多个网格包含同一对象时，直接从共享集合删除也可能影响玩家。建议按实际区段归属维护镜头自己的集合，对镜头区段的更新单独路由，渲染时按对象去重，退役时只撤销该区段的登记。验证重点为重叠范围、最后一台镜头停止和晚到的编译结果。

### A3　Sodium 必须保留队列隔离，但不宜保存所有私有字段

`RenderSectionManager.resetRenderLists()` 会逐个清空当前队列。Veil 4.3.2 备份的是队列引用，项目提前切换空队列确有必要。当前还原收集器、使下一次图更新生效、进出时清理区域批次的策略应暂时保留。不要简单地把 `needsGraphUpdate` 改回进入时的布尔值。

剩余风险来自 `SodiumWorldRenderer.setupTerrain`。它更新相机位置、俯仰、偏航、投影和雾距离，调用 `prepareFrame`，并可能以两个相距很远的视角构造 `CameraMovement`。启用相应排序时，`processGFNIMovement` 会把移动交给透明区段触发器。`prepareFrame` 还会修改最近帧耗时和平均值。这些行为发生在绘制前，离开后再写回坐标无法撤销已经提交的工作。

建议先记录静止玩家与两个静止远端镜头交替时的移动距离、重排任务数、管理器身份和主帧耗时。若存在跨镜头触发，优先把用于移动判断的历史按视角保存，避免跨视角构造位移。网格上传和真实区块更新继续共享。透明索引若由同一网格共用，仅分开位置仍不能保证每个视角都有正确排序，应以玩家画面正确为先，单独评估镜头的透明质量。没有测量依据前，不复制整个管理器，也不取消全局批次清理。

### A4　Iris 管线和显示器观看需求要分开处理

**保留管线隔离和网格解释。** 镜头继续使用 Iris 的 `VanillaRenderingPipeline`。三个管线入口都需要一致，不能只改 `preparePipeline`。玩家光影开启时，已编译的 Sodium 网格仍可能使用扩展顶点、独立 AO 和特殊光照语义。当前补丁修改的是 Sodium 的区块着色器。核对 0.8.13 的两个 `block_layer_opaque` 源文件，当前使用的字符串锚点都存在。最终经过其他注入后的源码和实际画质尚未验证。

**观看需求只允许主画面提交。** `MonitorRenderer:74–87` 判断正面后调用 `ClientCameraFeeds.getRenderType:100–124`，后者只排除自身和 Veil 透视。Iris 的 `ShadowRenderer` 在相关设置开启时也会调用方块实体渲染器。建议在 `compat/iris/` 封装本地已确认的 `IrisApi.getInstance().isRenderingShadowPass()`，在写入 `VISIBLE` 与 `REQUESTED` 前统一排除阴影阶段。仍允许正常镜头读取上一帧。无需为此重建全世界显示器索引。

**区分短暂残留与画面故障。** `IrisCameraRenderState:36–41,71–79` 保存黑暗系数。Iris 的 `MixinLevelRenderer.iris$setupPipeline` 还写入视图矩阵、投影、tickDelta 和 cloudTime，`MixinFogRenderer` 更新雾色与密度。玩家下一次进入对应阶段通常会重写它们。优先检查两次绘制之间是否有读取者，再决定哪些值需要逐路恢复。当前 Vanilla 管线的 `shouldDisableOcclusionCulling()` 返回 false，不能据此断言正常拍摄一定关闭玩家的 `smartCull`。

### A5　DH 的速度采样、短距离和时序历史

**速度采样会跨镜头。** DH 3.3.3 的 `ClientApi.renderLodLayer(false)` 在距离上次采样超过 50 ms 且满足采样条件时，读取相机位置，用上次位置计算移动速度并写入同一个滚动平均值。项目会把 `getCameraExactPosition()` 重定向到镜头。若一次采样落在玩家视角、下一次落在静止的远端镜头，位置差会被算成移动。两个相距 100 格的静止视角相隔 0.1 秒采样，单个样本就是 1000 格/秒，滚动平均值取决于其余样本。

`RenderUtil.getNearClipPlaneInBlocks()` 和 `ThreadPoolUtil.cameraMovingFast()` 都会在相应配置下消费该平均值，可能改变远景近裁面以及后台线程是否能运行。建议只让主视角推进这一组采样时间、位置和平均值。镜头仍用自己的真实坐标绘制。仅恢复上一次位置，或事后替换平均值，都会遗漏其他写入。

**短距离仍会写 DH 状态。** DH 的 `MixinLevelRenderer.renderChunkLayer` 注入在 `LevelRenderer.renderSectionLayer` 开头，先写全局 `RENDER_STATE` 的视图、投影、部分 tick 和世界包装，再按层调用 `renderLods`、`renderDeferredLodsForShaders`、`renderFadeOpaque` 和 `renderFadeTransparent`。项目现有四个取消点在这些写入之后。绕过 Sodium 的地形绘制也拦不住这个回调。建议短距离尽量在 DH 自身的层回调写入前跳过，不能取消整个 Minecraft 地形层。若只能在后面拦截，就保存并恢复本次改过的 DH 字段。长距离继续按录制距离限制远平面，保留与普通区块的交接。

**一次拍摄内固定 TAA 决策。** `DhMixinPlugin.postApply` 已检查抖动和历史两组实际调用点。`DhTemporalHooks.ready()` 目前由两处处理分别读取，目标类延迟加载时存在同一拍摄前后读到不同结果的风险。两组都未就绪也只会撤销干预，DH 仍可能继续使用共享历史。建议进入拍摄时确定一次策略。TAA 已开启且无法同时隔离两项时，只跳过本镜头 DH 远景并保留普通区块。需要允许主视角完成延迟初始化，之后再重新判断。不要修改玩家的 DH 设置，也不要把普通区块订阅半径提高到 32。

## 3. 兼容层职责与依赖

### B1　沿用现有包，明确谁做决定

| 归属 | 应负责 | 建议移出的逻辑 |
| --- | --- | --- |
| `camera/ClientCameraFeeds` | 来源与尺寸预算、拍摄次序、双缓冲发布 | 把单次拍摄的进入、恢复和结果分类提取到一个小型协调类 |
| `camera/CameraPerspectiveContext` | 镜头身份、实际相机、范围、位置和本次拍摄的固定决策 | 不持有第三方对象，不当作异步任务的上下文 |
| `camera/ClientCameraTerrain` 与原版 Mixin | 原版网格寿命、区段归属、任务和可见列表 | 移除 Mixin 内直接判断 Sodium 的分支，改为读取本次是否启用原版地形 |
| `compat/sodium/` | 管理器识别、队列和收集器、区域批次、区块就绪通知、区块程序变体 | 由 Iris 侧提供顶点编码与明暗选项，Sodium 侧只用这些值生成程序 |
| `compat/iris/` | 管线入口、阴影阶段识别、共享状态和网格编码说明 | 不负责维护 Sodium 私有程序缓存或决定订阅 |
| `compat/distanthorizons/` | 远景参与条件、相机、速度、历史与缓存状态 | 不修改普通地形预算，不决定整路镜头失败 |

当前 `IrisMixinPlugin` 只检查 Iris，配置还包含两个指向 Sodium 的 `@Pseudo` Mixin。建议将纯 Iris 管线入口与 Iris 加 Sodium 的着色器入口分别判断。无目标类、签名变化和注入未命中是三种不同情况。只对真正可选的注入允许零命中，并记录必要入口是否成组生效。启动期注入失败不能指望拍摄时的异常处理挽救。

保持简单即可。沿用已有作用域，为每次拍摄传入少量明确的值，返回“成功、等待、单路失败、共享状态异常”四类结果。不要为四个已知组件建设动态插件系统，也不需要为每个组合写一个完整渲染器。

## 4. 异常恢复与资源寿命

### C1　先确认恢复，再决定是否继续

`ClientCameraFeeds:214–291` 的单路捕获同时包住目标分配、Sodium 进入、Veil 绘制和作用域关闭。任何 `RuntimeException` 都把当前画面标为失败、释放两个目标并尝试下一路。若绘制异常和关闭异常同时发生，后者还可能出现在 `getSuppressed()` 中。Iris 批次的进入和退出则位于这层捕获之外。

Veil 4.3.2 在 `VeilLevelPerspectiveRenderer:111–163` 已修改窗口、投影、矩阵栈和透视标记，真正的 `try` 在之后才开始。获取动态 FBO、绑定或准备矩阵时的异常可能跳过内部恢复。若透视标记滞留，`ClientCameraFeeds:150–153` 随后会持续提前返回。另一个细节是，当前代码先交换前后缓冲，随后才执行最外层解绑和收尾。

**DH 内部捕获错误时，外层可能看不到异常。** DH 3.3.3 的 `LodRenderer.renderTerrain` 在字节码偏移 882 调用 `runRenderPassCleanup`。此前若绘制抛错，偏移 902 的处理分支只关闭性能分析区间再抛出。`ClientApi.renderLodLayer` 能在内部捕获该异常并设置 `rendererDisabledBecauseOfExceptions`，这能阻止后续 DH 绘制，却没有补做本次清理。建议由 DH 适配层报告本次拍摄中新发生的异常停用，按共享状态异常处理。进入拍摄前就已关闭 DH 的情况仍可正常绘制普通区块。

| 失败情形 | 本帧如何处理 | 何时恢复 |
| --- | --- | --- |
| 暂缺区块、视距重建、管理器暂未就绪 | 跳过本次拍摄，不记永久失败。只有相同有效绑定可暂用旧帧 | 下一帧重新检查 |
| 某个尺寸目标分配失败，确认未污染共享状态 | 清理该次分配，其他尺寸和来源继续 | 有限退避，分辨率、资源代次变化时允许立即重试 |
| 已进入世界渲染后异常，无法确认恢复，或任一共享恢复步骤失败 | 停止整批，取消本批所有待发布结果，暂停续订。仍绑定或被包装的目标延迟回收 | 只有在已验证的重建或重新初始化后恢复。不能靠下一帧重试修复半完成的切换 |
| DH 远景或部分可选画质修正不可用 | 能可靠阻止对应阶段且普通地形语义正确时，只降级该项 | 资源重载或相关入口就绪后重新判断 |

建议把待发布清单限制在当前批次，成功完成各路和最外层收尾后再统一交换。失败路径必须清除本批 `pending`，防止之后发布旧结果。各恢复步骤即使前一步失败也要尝试执行，保留最初异常和附加异常。原版图形状态至少覆盖本项目改写的深度测试、写掩码、剔除、混合、颜色、光照槽、实际读写目标与视口，并保持 RenderSystem 缓存一致。不要直接清除 Veil 全局透视标记来掩盖未恢复的矩阵或目标。

只在项目外层加捕获无法修复 Veil 内部全部异常窗口。需要单独评估能否在已核对的版本上补足保护或提交上游修复。在此之前，停止后续拍摄只能减少继续破坏的风险，不能保证当前帧已恢复。

### C2　让失败画面退出竞争

`ClientCameraFeeds:100–124,168–209,267–272` 先提交观看申请，选出两路来源和最多八个尺寸，计算像素份额后才排除 `failed`。`ClientCameraViewing:37–69` 仍按姿态和距离续订。若 A、B、C 都在视野内，最近的 A 唯一尺寸失败但姿态有效，A 仍可长期占位，C 无法更新。释放 FBO 不会释放观看名额。

建议把失败记录与 GPU 对象分开，按来源和尺寸保存重试时间。先用可拍尺寸筛选来源，再分配预算。同一来源还有其他可用尺寸时继续订阅。未知姿态保留首次询问，远端停机保留低优先级探测。解绑、停机、换世界或服务端明确撤销时立即隐藏旧画面。所有相关路径停用时主动发送空订阅并清理本地保留集，不能依赖已经提前返回的拍摄方法执行清理。

`SodiumRemoteChunkCompat:27–38` 失败只告警一次，之后仍会尝试调用。建议把失败反馈给调度器，区分暂时未就绪与版本不匹配。恢复后需补报仍保留的区块；在安装 Sodium 的环境中不能直接改走原版地形。

## 5. 后续验收清单

下表是实施后的目标，尚未执行。默认使用同一对静止镜头，设置不同朝向和宽高比，并记录关闭拍摄时的基线。

| 环境或操作 | 通过条件 |
| --- | --- |
| 原版，拍摄中改变服务器有效视距 | 镜头让出重建帧。玩家网格与遮挡图指向同代对象，已释放区段不再被复用 |
| 原版，两镜头与玩家共享玻璃、水和离屏方块实体 | 异步排序位置归属正确。停止一路不会删除另一路仍需的实体，全部停止后无镜头遗留登记 |
| Sodium，两个相距很远的静止镜头交替并改变视距 | 新管理器未接收旧队列，主视角队列不被清空。记录透明重排、上传和帧时间，确认是否存在虚假位移 |
| Sodium 加 Iris，分别关闭与开启光影 | 镜头保持普通光照，玩家光影不被切换。仅阴影可见的屏幕不增加观看请求，镂空与明暗保持正确 |
| 原版加 DH、Sodium 加 DH | 短距跳过远景，长距按实际可用区块交接。玩家静止时远端切镜不产生高速样本 |
| Sodium 加 Iris 加 DH，切换光影、TAA 和资源重载 | 主画面历史不接收镜头帧，远景不会因镜头临时切管线而反复清缓存。钩子不全时只降级可安全关闭的部分 |
| 三路可见，最近一路失败，随后为该路增加正常尺寸 | 失败项让出名额，其他两路可以更新。仍有正常尺寸的来源保持订阅，失败尺寸不占像素份额 |
| DH 在镜头绘制中捕获异常并自行停用，对照拍摄前已关闭 DH | 前者中止批次并丢弃待发布画面，后者正常拍摄普通区块 |
| 分别在分配、世界绘制、恢复阶段模拟异常 | 单尺寸失败不拖累其他路。共享恢复失败后不进入下一路、不发布该批次、不释放仍在使用的目标，不继续续订 |

最小诊断记录包括镜头 UUID、尺寸、范围、失败阶段、渲染器代次、是否恢复、是否发布和订阅变化。按状态变化记录，避免逐帧刷日志。

## 6. 核查依据

- 项目主流程见 [ClientCameraFeeds](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraFeeds.java)、[ClientCameraViewing](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraViewing.java)、[ClientCameraTerrain](../src/main/java/com/shiningstage/create_shining_stage/camera/ClientCameraTerrain.java) 和 [RemoteCameraTerrainMixin](../src/main/java/com/shiningstage/create_shining_stage/mixin/camera/RemoteCameraTerrainMixin.java)。
- 适配代码见 [Sodium](../src/main/java/com/shiningstage/create_shining_stage/compat/sodium/)、[Iris](../src/main/java/com/shiningstage/create_shining_stage/compat/iris/)、[DH](../src/main/java/com/shiningstage/create_shining_stage/compat/distanthorizons/) 和 [相机 Mixin](../src/main/java/com/shiningstage/create_shining_stage/mixin/camera/)。
- NeoForge 21.1.235 与 Veil 4.3.2 使用本地源码包。重点核对 `LevelRenderer`、`SectionRenderDispatcher`、`VeilLevelPerspectiveRenderer`、Veil 的原版和 Sodium 透视 Mixin 及 `VeilForgeSodiumCompat`。
- Sodium 0.8.13 使用本地内嵌模组包的解包副本，Iris 1.8.14-beta.1 使用 `run/mods` 中的发行包。DH 3.3.3 使用 `build/tmp/camera-lod` 中的 NeoForge 实现。DH 当前未在 `run/mods` 启用。发行包字节码不能证明运行时所有注入已经生效，也不代表其他版本兼容。
