# Veil 副视角能否单独替换地形

2026-12-15 · Minecraft 1.21.1 / NeoForge 21.1.235 · 设计调研

**可以试验替换普通世界的区段绘制，同时保留 Veil 主持的一次世界渲染。不能把整个地形阶段跳过，也不能靠替换绘制实现多视角状态隔离。** 船体、方块实体、普通实体的可见性和第三方效果都依赖这个阶段。若目标是降低未知渲染器带来的风险，优先做视角隔离和失败处理。若目标是移除针对 Sodium 着色器源码的字符串替换，再验证下面的窄范围原型。

本次核对了工作区代码、本地依赖源码和发行包字节码。没有运行客户端、编译或测试，没有取得当前模组组合最终变换后的类。下文把已确认的调用关系与待验证的注入方案分开。前一轮发现的调度、订阅和异常恢复问题见[系统审查](camera-monitor-compatibility-review.md)。

## 1. 输出端已经统一

项目 `camera/ClientCameraFeeds.java:225–284,369–391` 为每个来源和画面尺寸保留前后两个带颜色、深度的目标。当前只向 `back` 拍摄，整批结束才交换，`MonitorRenderTypes` 通过延迟求值读取 `front` 的颜色附件 0。相互拍摄的显示器仍能读到上一帧。

Veil 4.3.2 的 `VeilLevelPerspectiveRenderer.java:153–185` 调用 `getDynamicFbo(back)`，绑定其返回值并把主目标临时指向它。`DynamicBufferManager.java:233–284` 在无需扩展时返回原目标，需要扩展时将颜色 0 和已有的深度纹理挂到动态 FBO。复用缓存 FBO 时也会换回本次的纹理。`PipelineRenderTargetMixin.java:81–136` 代理主目标的绑定和纹理查询。

因此只需要**一个最终发布的颜色纹理**。普通不透明地形在原有层次写入当前目标的颜色和深度，后面的实体和船体按同一视角的深度关系遮挡。不要在每一层重新绑 `feed.back` 或清深度，这会绕开动态附件和阶段专用目标。

这个结论不等于“整帧只用一个 FBO”。NeoForge `LevelRenderer.java:986–999,1178–1236` 在高级透明模式下向透明、粒子等目标复制深度并执行合成。透明排序、轮廓、附加材质输出依旧遵循宿主流程。小尺寸镜头与主窗口分辨率不同，专用目标尺寸与深度复制是独立验收项。

## 2. 一次拍摄的依赖顺序

以下是调用锚点的先后关系。同一锚点上的多个 Mixin 最终执行顺序仍需检查实际变换结果。

| 时机 | 在本地代码中核实到的行为 | 对替换的约束 |
| --- | --- | --- |
| 进入 Veil | `ClientCameraFeeds:214–264` 先开 Iris 作用域、保存 Sodium 状态，再进入镜头上下文。Veil 自己也备份 Sodium 列表、投影和窗口 | 进入地形阶段前已有共享状态写入 |
| `renderLevel` 开始到天空 | NeoForge `LevelRenderer:921–966` 准备实体与方块实体调度器，处理光照、清屏、雾和天空。Iris 在入口、清屏和天空附近接管管线。Flywheel 在光照更新后创建渲染上下文 | 保留完整世界调用，镜头继续走现有 Iris Vanilla 管线。转到地形时再禁用光影已经太晚 |
| 地形准备 | `:968–970` 调用 `setupRender`、`compileSections`。原版 Veil、Sodium 和 Sable 各有实现 | 决定宿主地形、船体和方块实体从哪里取数据 |
| 不透明层 | `:972–976` 依次调用 solid、cutoutMipped、cutout。Sable 在对应层绘制子世界，航空学还在这里接入特殊材质 | 只允许替换普通世界的那部分提交 |
| 实体与方块实体 | `:1009–1124` 使用实体裁剪、`isSectionCompiled`、可见区段和全局方块实体集合。Flywheel 在进入 blockentities 阶段时绘制实例 | 跳过地形准备会使人物、箱子、机械等缺失或错误裁剪 |
| 透明与结束 | `:1178–1247` 包含透明层、绊线、粒子、天气和可能的透明合成。Veil 在世界返回后结束批次、处理轮廓和灯光 | 保留原先后顺序。不能把所有几何提前画到一张图，也不能最后简单覆盖 |

### 原版地形与 Sable 有一个需要优先核实的冲突

已核对两边的启用条件。Veil 的 `VeilMixinPlugin.shouldApplyMixin` 按 `Veil.SODIUM` 选择透视分支。Sable 的 `AbstractSableMixinPlugin.onLoad` 读取 Veil 的 `SodiumCompat.isLoaded()`，`shouldApplyMixin` 再选择 `impl.vanilla` 或 `impl.sodium`。未安装 Sodium 时两边都会选择原版分支。这里比较的是同一方法内两个不同位置的执行顺序，调整 Mixin 优先级不能让已经取消的方法继续走到后面的指令。

项目 `mixin/camera/RemoteCameraTerrainMixin.java:31–54` 在无 Sodium 时切换每台摄像头的 `ViewArea`。Veil 的 `forge/mixin/client/perspective/vanilla/LevelRendererMixin.java:56–84` 在 `setupRender` 的 profiler 进入 `camera` 后接管可见列表，随后取消余下原版逻辑。

Sable 2.0.5 的 `sublevel_render.impl.vanilla.LevelRendererMixin.sable$cull` 却挂在同一方法中之后的 `popPush("update")`。NeoForge 源码中两处分别为 `LevelRenderer:821` 和 `:849`。按这两项注入，若都按声明生效，摄像头会跳过这个 Sable 入口。它负责 `preRenderChunks(camera)` 和 `updateCulling(..., frustum, ...)`。后续 `compileSections` 尾部仍可编译，`renderSectionLayer` 中仍可提交船体，但不能由此推断拿到的是本镜头的可见集合。

**验证方法** 在没有 Sodium 的环境，让玩家背向船体、镜头正对船体，再反过来。分别记录本次镜头是否进入 Sable 的裁剪、编译和提交，检查实际相机、视锥与船体区段数。若确认缺失且没有其他等效入口，才在 `compat/sable/` 中补一次镜头裁剪，保证同一拍摄只执行一次，并检查回到玩家后是否重新裁剪。当前证据不足以断言已经出现漏船。

另外，原版 `renderSectionLayer` 在透明阶段会写 `x/y/zTransparentOld` 并提交重排任务，见 `LevelRenderer:1283–1307`。独立的 `ViewArea` 没有隔开这组字段。Sable 的 `RenderSectionMixin.getDistToPlayerSqr` 还读取主相机，需区分调度距离和实际画面裁剪。

### Sodium 分支的最小替换点

本地 Sodium 0.8.13 的实际调用关系如下。

```text
LevelRenderer.setupRender
  SodiumWorldRenderer.setupTerrain
    markGraphDirty 调用点 → Sable 更新船体裁剪（有条件执行）
    prepareFrame / 更新可见列表与任务 / 上传网格
    TAIL → Sable 准备并编译子世界

LevelRenderer.renderSectionLayer
  HEAD → DH 按层处理 LOD 或淡入
  RenderDevice.enterManagedCode
  SodiumWorldRenderer.drawChunkLayer
    航空学的特殊材质入口
    solid       → RenderSectionManager.renderLayer(SOLID)
                → RenderSectionManager.renderLayer(CUTOUT)
    translucent → RenderSectionManager.renderLayer(TRANSLUCENT)
    TAIL → Sable 船体绘制、航空学材质收尾
  RenderDevice.exitManagedCode
  平台层事件
```

候选切入点是 **`SodiumWorldRenderer.drawChunkLayer` 内部三处指向 `RenderSectionManager.renderLayer` 的调用**，本地字节码偏移为 20、36、62。偏移只供核对版本，Mixin 应按方法描述符和语义匹配。拦在这里有机会保留外层的 Sable、航空学与平台回调。直接取消 `drawChunkLayer` 的方法头会跳过其尾部。取消 `renderSectionLayer` 的调用则会跳过更多阶段。

限制仍然很大。

- `setupTerrain` 已读写 `lastCameraPos`、投影、俯仰、偏航和雾距离。相机位置变化时，它还可能调用 `processGFNIMovement` 触发透明排序。项目 `SodiumCameraRenderState` 隔离队列和收集器，清理区域绘制缓存，没有隔离上述全部状态。单纯恢复旧坐标也撤不回已提交的任务。
- Sable 的 `sable$markGraphDirty` 挂在调用 `markGraphDirty()` 的指令上。Sodium 根据相机、投影或雾变化决定是否走到该指令。直接设 `needsGraphUpdate = true` 与实际执行这个钩子有区别。需核对同位置不同朝向、横滚及切回玩家的情况。
- Sodium 的 `LevelRendererMixin.onRenderBlockEntities` 独立调用 `SodiumWorldRenderer.renderBlockEntities`，后者遍历区段列表和全局集合。实体可见性还依赖 `isSectionReady` 或 `isSectionVisible`。Sable 对船内坐标另有 `isSectionCompiled` 分支。不能用一个始终返回 true 的补丁取代这些语义。
- 原版有五个常见层次，Sodium 的普通世界在 solid 入口已经提交 SOLID 和 CUTOUT。替换时必须按实际 pass 计数。外部的 cutout、tripwire、Veil 附加层仍可能有其他用途，不可重复提交，也不可一起屏蔽。

### 机械动力与航空学实际复用了什么

| 内容 | 本地证据 | 设计含义 |
| --- | --- | --- |
| Create 机械与动态结构 | `KineticBlockEntityRenderer:48–54`、`ContraptionEntityRenderer:107–143` 在 Flywheel 接管时跳过部分常规绘制 | 只复用普通实体渲染接口会漏内容 |
| Flywheel 实例 | `impl/mixin/LevelRendererMixin:51–99` 接收本次相机和矩阵，调用 `onStartLevelRender`、`afterEntities` 和 `beforeCrumbling`。同一世界的 `VisualizationManagerImpl:59–60,259–277` 共用管理器，开始渲染会推进帧限制器并提交工作 | 保留这些调用能复用实例，但每次镜头调用仍会推进部分状态。重点检查远距离切换的渲染原点和更新频率 |
| Sable 多方块船体、单方块子世界 | 原版在地形 shader 清理前和附加层尾部绘制，Sodium 在 `drawChunkLayer` 尾部绘制。公共 `sable$renderSingleBlockSubLevels` 另挂在 `renderLevel` 的 `constantAmbientLight()` 附近 | 只看到一个方块、螺旋桨或船上实体，不能证明整艘船的静态结构也正确 |
| 航空学螺旋桨、Levitite | 1.3.0 内嵌包的 `SimplePropellerVisual` 使用 Flywheel。原版 `aeronautics$setupLevititeShaders` 挂在 shader apply 之后，Sodium 在 `drawChunkLayer` 首尾处理材质 | 两种效果走不同路径，验收时要分开看。保留回调也不保证自建网格保留该材质 |

## 3. 能减少多少兼容代码

| 现有适配 | 只替换普通地形绘制后的处理 |
| --- | --- |
| Iris 管线切换 | **保留。** `MixinLevelRenderer` 在地形之前和之后仍工作。只接管地形无法隔离世界阴影、清屏和合成 |
| Sodium 副视角可见性、队列和远端区块通知 | **保留。** 实体及方块实体仍消费这些数据。能否减少区域缓存清理要单独证明 |
| Sodium + Iris 的 GLSL 字符串补丁 | **有条件绕开。** 只有独立网格与程序不再消费这些顶点，且其他镜头阶段没有进入该着色器时才可停用。旧后端还要用，不能直接删除 |
| DH 3.3.3 | **保留或明确阻止自动绘制。** `neoforge.mixins.client.MixinLevelRenderer.renderChunkLayer` 在层头先写 DH 状态，并分别在 solid、translucent、cutout、tripwire 调用 LOD、延迟 LOD、不透明淡入和透明淡入。下游替换不阻止这四条路径 |
| Sable / Flywheel | **保留宿主调用。** 两者仍持有与世界关联的可变状态，需要验收视角切换 |
| 未识别的世界渲染扩展 | **无法保证隔离。** 仍可通过世界回调读主相机、改全局状态或推进历史。未验证替换点时不启用该替换，不能把“没有 Sodium”当作原版方法仍完整的证据 |

可参考 [Immersive Portals 对上下文切换的说明](https://qouteall.fun/immptl/wiki/Implementation-Details) 和 [1.21 分支 MyGameRenderer 的具体实现](https://github.com/iPortalTeam/ImmersivePortalsMod/blob/1.21/src/main/java/qouteall/imm_ptl/core/render/MyGameRenderer.java#L145-L256)。它会切换雾、视锥、缓冲和单独的 Sodium 上下文。值得借鉴的是按状态所有者成对切换。其跨维度和递归机制不必照搬，这套实现也不能证明本项目的 NeoForge 版本组合兼容。

## 4. 最小原型及停止条件

### 第一步，先证明能单独关掉普通地形

只在开发配置下启用，固定一个镜头和一个尺寸，保留现有宿主路径作为对照。每次拍摄记录来源、实际 camera、目标颜色和深度附件、层次、普通地形提交次数、船体裁剪与提交次数、方块实体数、Flywheel 开始和绘制次数。先观察，随后做单帧抑制实验。不要通过实际插拔光影或重建玩家网格来切换。

- **Sodium** 在 `compat/sodium/` 和对应可选 Mixin 中处理上述三次提交。第一版只做计数和禁止普通世界提交。不能在 Sodium 管理设备的区间随意插入裸 GL 绘制。若随后画测试几何，优先研究在 `renderSectionLayer` 内、进入设备管理前且目标就绪的位置提交，并确认与 DH 和船体的先后关系。
- **原版** 保留现有按来源分配的 `ViewArea`。实验只抑制 `renderSectionLayer` 循环中普通世界的 `VertexBuffer.draw()`，对应 NeoForge `:1337`。保留原方法、shader 生命周期、Sable 与层事件。此处只用于验证边界，仍会遍历和绑定原网格，不能当成性能优化。
- **约束** 只在本模组发起、本次相机匹配、目标层匹配、全部必要注入确认生效时启用。不能仅凭 Veil 的全局标记拦截其他模组的镜头。可用 [MixinExtras 的 WrapOperation](https://github.com/LlamaLad7/MixinExtras/wiki/WrapOperation) 在普通路径继续传递原调用。镜头分支省略原调用会截断内层包装，所以还要确认没有跳过必要的附加绘制。

**第一关** 应只看见普通地形消失，原本可见的多方块船体、单方块子世界、人物、箱子、旋转机械和螺旋桨仍出现。保持同一轮裁剪输入。若船体随玩家转向消失、方块实体依赖已被破坏或跳过的操作还驱动关键扩展，先解决这些问题，暂停独立网格开发。

### 第二步，用一个真实区段验证遮挡与材质

先用一块已加载的普通区段替代测试几何，不要同时生成整片远端网格。静态模型和流体可研究复用 NeoForge `SectionCompiler.java:47–124` 的 `ModelData`、多渲染层、流体和额外几何接口。保留宿主方块实体的唯一绘制权。第一版只画不透明面，依次检查前后遮挡、孔洞、玻璃和水，再开放透明层。

**重要限制** Iris 的 `MixinBufferBuilder.iris$extendFormat` 会根据 `Iris.isPackInUseQuick()` 和线程内状态把 BLOCK 扩展为 TERRAIN。该查询又读 `getPipelineNullable()`。项目当前的 Iris 镜头作用域是线程局部的，异步编译不会自然继承它。先在受控的小范围记录实际网格布局和程序输入，不能假定调用原版编译器就会得到固定格式。不要在工作线程切换全局 Iris 设置。

**第二关** 不透明物与人物、船体能正确互相遮挡，镜头切换时不重复绘制，主画面不变。若仍需为每一种地形实现维护不同网格编码，或只为省去一段 shader 补丁就要持续编译两套地形，优先保留宿主网格，终止扩大替换范围。

### 第三步，再决定是否值得作为正式后端

在同一场景、镜头尺寸、更新率和区块范围下比较宿主与原型。记录主视角帧时间分布、单次拍摄 GPU 时间、重建和上传量、显存增量、切回玩家后的重排任务。按原版、Sodium、Sodium 加 Iris 开关光影、再叠加 DH 分组。每组都要含 Create 和装有 Sable 的对照场景。加测双镜头互拍、横滚、玩家背向船体、资源重载和窗口改变。未测量前不预设性能收益。

**当前决策** 继续使用 Veil 和原有显示器纹理机制。优先处理原版 Sable 裁剪疑点与视角状态泄漏。窄范围地形替换值得做第一步实验，暂不引入第二套常驻地形网格。若未来真的要隔离整个地形生命周期，接口至少要覆盖区段准备、可见性、实体就绪、方块实体枚举、逐层提交和资源回收，单一 `drawTerrain()` 无法承担这一职责。

## 5. 本地证据定位

| 依赖 | 文件或类 |
| --- | --- |
| NeoForge 21.1.235 | `build/moddev/artifacts/neoforge-21.1.235-sources.jar` 中的 `LevelRenderer`、`SectionCompiler` |
| Veil 4.3.2 | Gradle 源码包中的 `VeilLevelPerspectiveRenderer`、`DynamicBufferManager`、`PipelineRenderTargetMixin`、`PipelineLevelRendererMixin`、`forge.mixin.client.perspective` 下的原版和 Sodium 分支 |
| Sodium 0.8.13 | `build/tmp/camera-lod/sodium-neoforge-0.8.13+mc1.21.1-mod.jar` 的 `mixin.core.render.world.LevelRendererMixin`、`SodiumWorldRenderer`、`RenderSectionManager` |
| Sable 2.0.5 | Gradle 的 `sable-2.0.5+mc1.21.1.jar`，`mixin.sublevel_render`、`impl.vanilla`、`impl.sodium` 与 `sublevel.render.dispatcher` |
| Create 6.0.10-280、Flywheel 1.0.6 | Gradle 源码包中的 `ContraptionEntityRenderer`、`KineticBlockEntityRenderer`、`impl.mixin.LevelRendererMixin`、`VisualizationManagerImpl` |
| Aeronautics 1.3.0 | Gradle 的 `create-aeronautics` 发行包内嵌的 `aeronautics-neoforge`，`mixin.render.vanilla` 和 `mixin.render.sodium`，以及 `SimplePropellerVisual` |
| Iris 1.8.14-beta.1、DH 3.3.3 | `run/mods/iris-*.jar` 与 `build/tmp/camera-lod/DistantHorizons-3.3.3-1.21.1-fabric-neoforge.jar`。DH 是本地备查版本，未据此认定开发客户端当前已启用 DH |
