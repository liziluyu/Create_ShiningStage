# 显示器 Iris 光影兼容方案

> 适用环境：NeoForge 1.21.1、Iris `1.8.14-beta.1+mc1.21.1`、Sodium `0.8.13+mc1.21.1`、Veil `4.3.2`。
> 本文是静态源码/字节码调查后的实现与验收方案，不包含代码改动。文中“推断”表示由代码路径推导、尚未在游戏中复现的运行时表现。

## 结论摘要

推荐的最低兼容层是：**主世界继续使用 Iris 光影，显示器 feed 在离屏渲染作用域内临时使用共享的 `VanillaRenderingPipeline`**。

- 作用域只覆盖一批 feed 的渲染，不修改 `PipelineManager` 的持久 `pipeline` 字段。
- 不创建 `veil_perspective_*` 的 Iris pipeline。
- 保留现有 Veil 离屏 FBO、`SodiumCameraRenderState`、UV/像素密度、20 FPS 限速和全局像素预算。
- feed 内得到原版地形深度遮挡、现有 light/AO mesh、实体/透明/天气、原版天空云和原版实体投影。
- feed 内不包含光影包的动态阴影贴图、PBR/SSAO/反射/TAA 等后处理。

这不是“在 feed 里完整跑一遍 Iris”的方案；后者需要独立 camera、shadow、colortex、temporal history 和完整 pass 生命周期，工作量远大于一两个 mixin。

---

## 1. 背景与当前调用链

### 1.1 渲染内容

显示器画面来自摄像头位置的一次额外世界渲染。它不是把主画面裁剪后显示，而是由客户端在每帧主世界渲染之前，用另一组 view/projection 重新调用 `LevelRenderer`，把结果画进每个 feed 自己的 `AdvancedFbo`，显示器的 `RenderType` 再采样该 FBO 的 color attachment。

当前限制由 `ClientCameraFeeds` 维护：

- 最多 8 个 feed，最多 2 个不同摄像头来源同时活跃。
- 每个 feed 最多 20 FPS（`FRAME_INTERVAL_NS`）。
- 全局离屏目标像素预算约 8M（`MAX_TARGET_PIXELS`），按请求面积分配。
- 每个 feed 有 front/back 两个 `AdvancedFbo`，各含 color 和 depth buffer。
- 同一摄像头、同一像素尺寸共用 `FeedKey`；尺寸变化会释放并重建目标。

### 1.2 当前帧时序

在 `CreateShiningStageClient` 构造时注册：

```text
RenderFrameEvent.Pre
    -> ClientCameraFeeds.renderFrame(event)
        -> 解析上一帧记录的显示器请求
        -> 为活跃 feed 分配/调整尺寸
        -> 对每个到期的 feed：
             SodiumCameraRenderState.capture()
             VeilLevelPerspectiveRenderer.render(feed.back, ...)
        -> 本批全部渲染成功后统一交换 front/back
    -> 主世界正常渲染
```

`RenderFrameEvent.Pre` 发生在主世界 `LevelRenderer.renderLevel` 之前。因此 feed 渲染与主世界共享同一帧的 GL 状态、Iris 全局状态和资源；feed 结束后必须把状态完整还原，主世界才能继续。

关键位置（当前源码）：

- `ClientCameraFeeds.renderFrame`：`ClientCameraFeeds.java:100-214`，任务描述中的 `101-214` 指方法主体。
- `SodiumCameraRenderState.capture()`：第 183 行。
- `VeilLevelPerspectiveRenderer.render(feed.back, ...)`：第 184 行。
- front/back 交换：第 199-207 行。
- `Feed` 的两个目标由 `createTarget()` 创建：`AdvancedFbo.withSize(...).addColorTextureBuffer().setDepthTextureBuffer()`。

### 1.3 调用链

当前实际链路：

```text
ClientCameraFeeds.renderFrame
  -> SodiumCameraRenderState.capture
  -> VeilLevelPerspectiveRenderer.render(feed.back, modelView, projection, position, orientation, distance, ...)
       -> 备份 GameRenderer / LevelRenderer / RenderSystem / Sodium 状态
       -> window.setWidth(feedWidth); window.setHeight(feedHeight)
       -> 通过 RenderTargetExtension.veil$setWrapper(feedFbo) 包装 MC main render target
       -> LevelRenderer.prepareCullFrustum(...)
       -> LevelRenderer.renderLevel(..., CAMERA, gameRenderer, ...)
             -> Iris 的 LevelRenderer mixin 在 HEAD 调用
                PipelineManager.preparePipeline(currentDimension)
             -> pipeline.beginLevelRendering()
             -> pipeline.renderShadows(...)
             -> 地形/实体/天空/天气/透明 pass
             -> pipeline.beginTranslucents()
             -> pipeline.finalizeLevelRendering()
       -> bufferSource.endBatch(); levelRenderer.doEntityOutline()
       -> 可选 Veil lights
       -> 恢复 window、RenderTarget wrapper、LevelRenderer 的 pipeline 字段和 Sodium 状态
  -> 本批 feed 全部完成后交换 front/back
```

`VeilLevelPerspectiveRenderer` 并不创建第二个“MC main render target”；它把 MC 的 main `RenderTarget` 临时包装成 feed 的 `AdvancedFbo`。所以 `Minecraft.getMainRenderTarget()`、`RenderTarget.bindWrite()`、`getDepthTextureId()` 等在 feed 期间都会指向 feed 目标。这是 Veil 让原版 `renderLevel` 输出到离屏 FBO 的方式，也是 Iris 误判当前目标的根源。

### 1.4 front/back 发布

每个 feed 先渲染到 `feed.back`，成功后标记 `pending`。同一批 feed 全部渲染完后：

```text
previous = feed.front
feed.front = feed.back
feed.back = previous
```

因此：

- 显示器在当前帧采样的是上一帧已经发布的 `front`。
- 两个互相拍摄的显示器不会在同一批中看到对方刚写入的新画面，而是看到上一帧。
- 每个 feed 的 `back` 在下一批变成旧的 `front`，即两个 FBO 交替使用。

这正是 depth attachment 问题会随帧变化的原因之一：同一个 feed 相邻两次渲染使用的是两个不同的 depth texture ID。

---

## 2. Iris 1.8.14-beta.1 管线

### 2.1 `PipelineManager` 与 pipeline 生命周期

`PipelineManager` 是客户端单例，核心状态：

- `pipeline`：当前 `WorldRenderingPipeline`。
- `pipelinesPerDimension`：按 `NamespacedId` 缓存的 pipeline。
- `pipelineFactory`：按维度创建 pipeline 的工厂。

`preparePipeline(dimension)`：

- 如果 `pipelinesPerDimension` 已有该维度，直接返回缓存。
- 否则创建新 pipeline，写入 `pipeline` 字段和维度缓存。
- 在主世界渲染时由 Iris 的 `MixinLevelRenderer` 在 `renderLevel` HEAD 调用。

`getPipeline()` / `getPipelineNullable()` 只是读取 `pipeline` 字段，供 Iris 自身、Sodium 兼容 mixin 和 Veil 等第三方查询。

主世界每一帧的 `LevelRenderer` 上还有一个 Iris 注入的 `pipeline` 字段；Veil 通过 `IrisPipelineAccess` 反射备份/恢复这个字段，而不是备份 `PipelineManager.pipeline`。这一点决定了：**只改 `LevelRenderer.pipeline` 不够，Sodium/Veil 仍会从 `PipelineManager` 拿到主世界的 Iris pipeline。**

### 2.2 单帧 pass 顺序

以使用光影包的 `IrisRenderingPipeline` 为例：

1. `beginLevelRendering()`
   - 设置 `isRenderingWorld`、更新 block id / block type 映射（首次）。
   - 清空 Iris 的 colortex / custom images。
   - 通过 `Minecraft.getMainRenderTarget()` 的尺寸、depth texture ID 和 `iris$getDepthBufferVersion()` 调用 `RenderTargets.resizeIfNeeded(...)`。
   - 重算 begin/deferred/composite/final 的尺寸。
   - 绑定 Iris 的 gbuffer framebuffer。
2. `renderShadows(levelRenderer, camera)`
   - 如果光影包启用阴影，`ShadowRenderer.renderShadows(...)` 渲染 shadow map（shadowtex/shadowcolor），随后执行 `prepare` composite。
3. gbuffers
   - 地形、实体、方块实体等通过 Iris 的 gbuffer program / Sodium program 写入 colortex 和深度附件。
4. `beginTranslucents()`
   - 切换透明阶段的 framebuffer/状态。
5. `finalizeLevelRendering()`
   - 执行 deferred/composite/final。
   - `FinalPassRenderer.renderFinalPass()` 最终把结果写到 `Minecraft.getMainRenderTarget()`；在 feed 期间这个 main target 已被 Veil 包装成 feed FBO。
6. `finalizeGameRendering()`
   - 主视角的颜色空间处理等。

`CapturedRenderingState` 是单例，保存 `gbufferModelView`、`gbufferProjection`、fog、tick delta、darkness、alpha test、cloud time 等渲染状态。它不是按 feed 隔离的；同一帧内所有 pass 读写同一份状态。

### 2.3 渲染目标

`IrisRenderingPipeline` 持有一组 `RenderTargets`：

- 多个 colortex（main/alt 双缓冲）。
- 当前深度纹理 `currentDepthTexture`。
- `noTranslucents`、`noHand` 等深度副本。
- `shadowRenderTargets`（shadowtex 等）。
- composite/final 使用的中间纹理、`centerDepthSampler`、custom images 和上一帧 temporal history。

这些资源是“一个 pipeline 一份”。pipeline 按维度缓存，所以同一维度的多个 feed 会共享同一份资源，而不是每个 feed 各有一份。

### 2.4 没有第二相机/第二目标的公共 API

Iris 没有为第三方提供“用第二个 camera 渲染到第二个 target”的公共 API。`WorldRenderingPipeline` 本身是 Iris 的内部管线接口，不是通用的多视图接口。

Veil 当前的做法是：

- 用 `window.setWidth/Height` 把窗口尺寸改成 feed 尺寸。
- 用 `RenderTargetExtension.veil$setWrapper` 把 MC main target 换成 feed FBO。
- 用反射访问 `LevelRenderer` 中的 Iris pipeline 字段并备份/恢复。
- 用 `PipelineManagerMixin` 把维度 ID 改成 `veil_perspective_<dimension>`，让 Iris 为透视渲染单独缓存 pipeline。

这些都是内部实现依赖，不是 Iris 承诺的多相机 API。

---

## 3. 已证实的机制性缺陷

以下缺陷均由当前 jar 的源码/字节码路径确认。具体黑屏、闪屏与某一条缺陷的对应关系在 3.5 节标为推断。

### 3.1 Veil 包装改变 depth texture ID，但不增加 Iris 的 depthBufferVersion

Veil 的 `PipelineRenderTargetMixin`（`common/.../mixin/pipeline/client/PipelineRenderTargetMixin.java`）在 `veil$setWrapper(fbo)` 时：

- 把 `RenderTarget.frameBufferId`、`width`、`height` 改成 wrapper 的 FBO 和尺寸。
- 重写 `getColorTextureId()` 和 `getDepthTextureId()`，返回 wrapper 的 color/depth attachment ID。
- 恢复时把原 FBO/尺寸写回。

但 Iris 的 `MixinRenderTarget` 中：

- `iris$depthBufferVersion` 和 `iris$colorBufferVersion` 只在 `destroyBuffers` 时递增。
- 仅仅替换 wrapper 的 texture ID 不会递增版本。

Iris 的 `IrisRenderingPipeline.beginLevelRendering()` 实际调用：

```text
rt = Minecraft.getMainRenderTarget()        // feed 期间是 Veil wrapper
renderTargets.resizeIfNeeded(
    rt.iris$getDepthBufferVersion(),
    rt.getDepthTextureId(),
    rt.width,
    rt.height,
    depthFormat,
    packDirectives)
```

`RenderTargets.resizeIfNeeded(...)` 的内部逻辑是：

- 只有 **depth buffer version 变化**时，才把传入的 depth texture ID 写入 `currentDepthTexture`，并重挂已有 framebuffer 的 depth attachment。
- width/height 变化时，只 resize colortex / noTranslucents / noHand 等，并标记 full clear。
- 因此：**深度 ID 变了，但版本没变，`currentDepthTexture` 和已有 gbuffer framebuffer 的 depth attachment 保持旧值。**

这不是某个光影包的特例，而是 Veil wrapper 与 Iris 版本字段之间的契约不一致。

### 3.2 双缓冲导致 depthtex0 / FBO 旧附件

每个 feed 有两个 `AdvancedFbo`，它们各自有独立的 depth texture。`feed.back` 在相邻两次渲染间会因为 front/back 交换而切换：

```text
第 N 帧：render(feed.back = FBO_A)
发布：front = FBO_A, back = FBO_B

第 N+1 帧：render(feed.back = FBO_B)
发布：front = FBO_B, back = FBO_A
```

即使忽略多个 feed，单个 feed 的 depth texture ID 也会在 A/B 之间交替。Iris 只在第一次看到某个 depth buffer version 时缓存 `currentDepthTexture`，所以：

- `currentDepthTexture` 会停在创建 `veil_perspective_*` pipeline 时第一次看到的 feed depth，或之后某次 version 变化时记录的 depth，而不会随 front/back 每次切换。
- gbuffer framebuffer、`depthSourceFb`、`noTranslucents`/`noHand` 的 depth attachment 都继续引用旧 texture。
- `depthtex0` 采样、深度测试、透明前深度复制都可能使用旧附件。

当 feed 的宽高与主世界不同时，问题更明显：colortex 被 resize 到 feed 尺寸，而旧 depth attachment 仍是主世界尺寸，framebuffer 维度不一致，可能出现不完整 framebuffer、黑屏或闪烁（具体表现见 3.5，属推断）。

### 3.3 CameraUniforms 和 ShadowRenderer 仍读主相机

Veil 传给 `LevelRenderer.renderLevel` 的 `Camera` 是 `LevelPerspectiveCamera`（feed 的位置和朝向）。但 Iris 内部：

- `CameraUniforms.getUnshiftedCameraPosition()` 直接调用 `Minecraft.getInstance().gameRenderer.getMainCamera()`。
- `ShadowRenderer.createShadowModelView(...)` 通过 `CameraUniforms.getUnshiftedCameraPosition()` 取中心点。
- `ShadowRenderer.renderShadows(...)` 的阴影中心/frustum 也围绕该主相机位置计算。

因此 feed 期间：

- 地形/实体渲染使用 feed camera 的视锥和位置。
- Iris 的 camera position uniform、shadow center、shadow modelview 仍使用主视角。
- 影子贴图不是为 feed 相机渲染的；阴影贴图的中心和覆盖范围与 feed 视锥不匹配。光源方向本身仍由光影包决定，不是这里的问题。

`CapturedRenderingState` 同样没有按 feed 隔离。它可能在某些 pass 中被更新，但相机位置这类 uniform 直接来自主相机，不能靠“renderLevel 传了另一个 Camera”自动修正。

### 3.4 所有 feed 共享 colortex、shadowtex、temporal history，并可能反复 resize

Veil 的 `PipelineManagerMixin` 在透视渲染时把维度 ID 改写为：

```text
veil_perspective_<namespace>:<name>
```

Iris 按这个 ID 缓存 pipeline。于是同一维度的所有 feed 共用同一个 `veil_perspective_*` `IrisRenderingPipeline`，并共享：

- 一套 `RenderTargets`（colortex main/alt、depth、noTranslucents/noHand）。
- 一套 `ShadowRenderTargets`（shadowtex/shadowcolor）。
- 一份 `CapturedRenderingState`。
- 一份 previous-frame / temporal history。
- 一份 center depth、custom images、composite 中间纹理。

同时，Veil 在每次 `renderLevel` 前把窗口尺寸改成当前 feed FBO 的尺寸。`IrisRenderingPipeline.beginLevelRendering()` 看到 main target 的 width/height 变化，就会 resize 这套共享 colortex；下一个 feed 或主世界再 resize 回去。具体后果：

- 不同分辨率 feed 交替时，Iris 的共享目标持续 resize、清空、重算尺寸。
- feed A 的上一帧颜色/历史会进入 feed B 的 temporal/TAA 采样。
- 所有 feed 共用透视 pipeline 的同一张 shadow map；主世界通常使用另一套主维度 pipeline，但 `CapturedRenderingState` 等全局状态仍由两条路径共享。
- feed 的 final pass 虽然写到当前 feed FBO，但它读取的 colortex/previous/shadow 是共享的，不是当前 feed 自己的历史。

这既造成正确性问题，也造成额外 GPU 分配和带宽成本。

### 3.5 症状与缺陷对应（推断）

| 现象 | 可能对应的机制 | 性质 |
|---|---|---|
| feed 全黑或大面积黑 | 旧 depth attachment 与 feed colortex 尺寸不一致，framebuffer 不完整；或 depthtex0 采样到已删除/错误 texture | 推断 |
| feed 交替帧闪烁 | front/back 两个 depth ID 交替，而 Iris 只缓存其中一个；共享目标的 resize/clear 与发布节奏叠加 | 推断 |
| 遮挡关系错误、地形被主视角深度裁掉 | `depthtex0`、深度测试、透明深度复制使用主世界/旧 feed 的 depth attachment | 推断 |
| 阴影错位、阴影消失或投到错误方向 | shadow map 以主相机为中心渲染，feed 用另一视角采样 | 推断 |
| 两个 feed 画面互相污染、TAA 残影跨镜头 | 共享 colortex/previous/temporal history 和同一 `CapturedRenderingState` | 推断 |
| 分辨率切换时卡顿、掉帧 | 共享 `RenderTargets` 在每个 feed 尺寸变化时反复 resize | 推断，机制已确认 |
| 主视角在 feed 后短暂异常 | Veil wrapper/GL 状态未完全恢复，或 `CapturedRenderingState` 等全局状态残留 | 推断 |

目前可以确定的是上述代码路径和状态不一致；“黑屏/闪屏”是这些路径的合理运行时表现，但本次调查没有启动游戏做帧捕获，因此不把它们写成已复现现象。

---

## 4. 推荐的最低兼容层

### 4.1 目标

- 主世界：Iris 光影包完整工作，pipeline、shadow、gbuffer、composite、final 全部保持现状。
- 显示器 feed：不运行 Iris 的 gbuffer/shadow/deferred/composite/final，只使用原版渲染路径和现有 Sodium mesh。
- 不改变显示器的像素预算、UV、刷新率和 FBO 结构。
- 不把 `WorldRenderingSettings` 或 `reloadRequired` 变成每帧/每 feed 切换的开关。

### 4.2 方案

在 `IrisCameraRenderState` 中持有一个**进程内共享的 `VanillaRenderingPipeline` 实例**。feed 作用域内让 `PipelineManager` 的三个查询方法返回该实例：

- `preparePipeline(NamespacedId)`：返回共享 Vanilla pipeline，不创建、不写入 `pipelinesPerDimension`、不修改 `pipeline` 字段。
- `getPipelineNullable()`：返回共享 Vanilla pipeline。
- `getPipeline()`：返回 `Optional.of(共享 Vanilla pipeline)`。

作用域结束时恢复为“不拦截”，于是 `PipelineManager` 仍然返回主世界原来的 Iris pipeline。

关键点：

- **不修改** `PipelineManager.pipeline` 的持久值。
- **不创建** `veil_perspective_*` 的 Iris pipeline。
- **不替换** 主世界的 `IrisRenderingPipeline`，也不调用它的 destroy/recreate。
- feed 内不主动构造 `VanillaRenderingPipeline`；共享实例在客户端初始化时已经构造好。

### 4.3 作用域形状

伪代码只表达调用位置，不是实现代码：

```text
renderFrame(event):
    ...
    if active.isEmpty() or paused: return
    renderingCamera = true
    try:
        try (IrisCameraRenderState scope = IrisCameraRenderState.open()) {
            for each active feed:
                SodiumCameraRenderState.capture()
                VeilLevelPerspectiveRenderer.render(feed.back, ...)
        }
        publish front/back
    finally:
        renderingCamera = false
        AdvancedFbo.unbind()
```

要点：

- 作用域包住**整批 feed**，而不是每个 feed 单独进出。这样可以避免在同一批内反复切换 pipeline 解析结果。
- `SodiumCameraRenderState` 仍保持每个 feed 单独 capture/close，因为 Sodium 的 task list/region batch 是每个 view 独立隔离的。
- 作用域关闭必须发生在 `AdvancedFbo.unbind()` 之前或之后均可，但必须保证异常路径也能恢复；建议放在 `finally` 中并让 `close()` 幂等。
- 发布 front/back 不涉及渲染，放在作用域外即可；关键是所有 `renderLevel` 调用都在作用域内。

### 4.4 为什么这样可行

feed 期间：

1. Iris 的 `MixinLevelRenderer` 在 `renderLevel` HEAD 调 `preparePipeline(...)`，拿到共享 Vanilla pipeline，并存入 `LevelRenderer.pipeline`。
2. `beginLevelRendering()` 走 Vanilla 实现：绑定 `Minecraft.getMainRenderTarget()`，在 feed 期间由 Veil wrapper 重定向到 feed FBO；`glUseProgram(0)`。
3. Iris 的 shadow、deferred/composite/final 不会运行，Iris gbuffer programs 也不参与；原版世界绘制仍继续：
   - Vanilla `renderShadows` 为空。
   - Vanilla `finalizeLevelRendering` 为空。
   - 没有 Iris colortex/shadowtex/temporal 的创建和 resize。
4. Sodium 的地形绘制走原生路径：
   - Iris 的 `MixinShaderChunkRenderer` 读取 `getPipelineNullable()`，只有当结果是 `IrisRenderingPipeline` 时才绑定 Iris program/FBO。
   - 运行期拿到的是 `VanillaRenderingPipeline`，所以走 Sodium 原生 `compileProgram(options)`，不绑定 Iris 的 `SodiumPrograms` framebuffer。
5. Veil 的 shader wrapper 不会绑 Iris 的 simple FBO：
   - `ShaderWrapperMixin.apply` 先取 `getPipeline()`，如果为空或不是 `IrisRenderingPipelineExtension` 就直接 return，不 cast、不调用 `veil$bindSimpleFramebuffer()`。
   - `VanillaRenderingPipeline` 没有实现该扩展，所以整条 simpleFbo 路径被跳过。
6. 原版渲染保留：
   - `shouldDisableVanillaEntityShadows()` 返回 `false`。
   - `getCloudSetting()` 返回 `CloudSetting.DEFAULT`。
   - `shouldRenderSun/Moon/Stars/Weather/SkyDisc()` 均为 `true`。
   - 地形、实体、方块实体、透明、水、天气、天空云都由 MC 原有 pass 画进 feed FBO。
7. final pass 不需要 Iris 的 `FinalPassRenderer`；MC 的 `renderLevel` 直接把颜色写入当前绑定的 feed FBO。Veil 随后负责 unbind/恢复。

### 4.5 明确不包含

- 不把 feed 变成“完整 Iris 世界”：没有独立 gbuffer、shadow map、deferred/composite。
- 不改变主视角 Iris 的 pipeline 生命周期。
- 不为 feed 新建 Iris pipeline，也不复用 `veil_perspective_*` 缓存。
- 不调整现有 20 FPS、8M 像素预算和 UV 密度。
- 不在 feed 内切换 `WorldRenderingSettings` 或触发 `reloadRequired`。

---

## 5. 关键硬约束

### 5.1 必须在客户端初始化时创建一次共享 Vanilla pipeline

`VanillaRenderingPipeline` 的构造器不是纯对象初始化，它直接修改 `WorldRenderingSettings.INSTANCE`：

- `setDisableDirectionalShading(false)`
- `setUseSeparateAo(false)`
- `setSeparateEntityDraws(false)`
- `setAmbientOcclusionLevel(1.0F)`
- `setVertexFormat(ChunkMeshFormats.COMPACT)`
- `setVoxelizeLightBlocks(false)`
- `setBlockTypeIds(emptyMap())`

这些 setter 中，除 `setSeparateEntityDraws` 外，大多数在值变化时会设置 `reloadRequired = true`。因此构造时机非常关键：

- **推荐**：在 `CreateShiningStageClient` 初始化时，Iris 已加载、世界尚未进入、chunk worker 尚未开始构建 mesh 之前，创建共享实例。
- **禁止**：在第一次 feed 时懒构造。那时世界和 Sodium mesh 已经在运行，后台 mesh builder 可能正在读 `WorldRenderingSettings`；构造器会改全局字段并置 `reloadRequired`，导致 mesh 重载、混合格式 mesh，甚至更隐蔽的 AO/方向光照错误。
- 共享实例只创建一次；资源重载、光影包切换、窗口 resize 都不重建它。`VanillaRenderingPipeline` 的状态是无状态的（方法基本是常量/no-op），可以跨 reload 复用。
- 如果 Iris 未加载，不构造、不加载相关类；兼容代码必须完全可选。

### 5.2 离屏时绝不切换或恢复 `WorldRenderingSettings` / `reloadRequired`

不能采用“进 feed 前保存设置，改成 Vanilla 设置，出 feed 再恢复”的做法：

- `WorldRenderingSettings` 是全局单例，后台 chunk mesh builder 和新的 region arena 会读取其中的顶点格式、AO、separate entity draws、block type ids 等字段。
- 在 feed 内临时改成 Vanilla 设置，可能与并发构建中的 mesh 产生格式不一致；恢复时再改一次，又可能触发 `reloadRequired`。
- `reloadRequired` 被设置后，Iris 可能安排 chunk 重载/重建；在每帧 20 FPS 的 feed 循环中这样做会持续抖动。
- 正确做法是让共享 Vanilla pipeline 的构造只发生一次、且在安全时机发生；feed 期间只切换 pipeline **查询结果**，不碰这些全局字段。

### 5.3 仅在 Iris 存在时应用 client mixin

- `PipelineManager`、`WorldRenderingPipeline`、`VanillaRenderingPipeline` 都是 Iris 的类。Iris 未安装时不能加载引用它们的 mixin。
- 建议使用独立的 client mixin 配置，并用 `IMixinConfigPlugin`（或等价的加载条件）在 `ModList.isLoaded("iris")` 时才应用；`required: false` 只能避免配置本身失败，不能替代“目标类不存在时不要应用”的门控。
- 对 Iris 的依赖使用 `compileOnly`，不 jarJar、不声明 required runtime dependency；Iris 的内部类名/方法签名要锁定到当前调查版本，升级时必须重新核对。

### 5.4 线程与重入

- 作用域只在渲染线程进入；共享 pipeline 的引用用 `static final` 或初始化后不再变化的字段发布。
- `open()` 应幂等/可嵌套或至少检测重复进入；正常路径一批 feed 只进一次。
- 异常路径必须恢复“不拦截”状态，不能因为某个 feed 抛异常导致主世界继续使用 Vanilla pipeline。
- 不建议在 `SodiumCameraRenderState` 的每个 feed close 时顺带关闭 Iris 作用域；两者生命周期不同。

---

## 6. 静态依据汇总

| 文件/类 | 观察到的行为 | 对方案的意义 |
|---|---|---|
| Iris `compat/sodium/mixin/MixinShaderChunkRenderer` | 读取 `getPipelineNullable()`；只有 `instanceof IrisRenderingPipeline` 时绑定 `SodiumPrograms.getFramebuffer(pass)`/`getProgram(pass)`，否则调用原生 `compileProgram(options)` | 作用域返回 Vanilla 后，Sodium 自动走原生 program，不绑定 Iris gbuffer FBO |
| Veil `forge/mixin/compat/iris/ShaderWrapperMixin` | `apply` 中如果 pipeline 为空或不是 `IrisRenderingPipelineExtension`，直接 return；`clear` 仅在 drawn 时 unbind | Vanilla pipeline 下不会 cast、不会绑定 Veil simpleFbo |
| Iris `pipeline/VanillaRenderingPipeline` | 构造器写 `WorldRenderingSettings`；`beginLevelRendering` 绑定 main RT 并 `glUseProgram(0)`；`renderShadows`/`finalizeLevelRendering` 为空；`shouldDisableVanillaEntityShadows=false`；`getCloudSetting=CloudSetting.DEFAULT`；日月星辰天气天空均为 true | feed 使用原版渲染路径，保留原版实体阴影、天空云、天气 |
| Veil `mixin/pipeline/client/PipelineRenderTargetMixin` | `veil$setWrapper` 改 `frameBufferId/width/height`，重写 `getDepthTextureId()`/`getColorTextureId()`；不触碰 Iris 的 version 字段 | depth ID 变化不触发 Iris 的深度缓存刷新 |
| Iris `mixin/MixinRenderTarget` | `iris$depthBufferVersion`/`iris$colorBufferVersion` 只在 `destroyBuffers` 递增 | wrapper 换 ID 不等于销毁重建，版本不增加 |
| Iris `targets/RenderTargets.resizeIfNeeded` | 只有 depth version 变化才更新 `currentDepthTexture` 并重挂 depth attachment；尺寸变化只 resize color/副本 | 旧 depth attachment 被保留；尺寸不一致时可能不完整 |
| Iris `pipeline/IrisRenderingPipeline.beginLevelRendering` | 以 main RT 的 depth version、depth texture ID、width/height 调用 resizeIfNeeded；随后重算 composite 尺寸 | 每个 feed 的 main target wrapper 尺寸会驱动共享 Iris targets resize |
| Iris `pipeline/FinalPassRenderer` | final pass 取 main RT 的尺寸/color texture；颜色版本或 ID 变化时重挂 colorHolder；最终 `mainRT.bindWrite(true)` | 颜色输出到 feed FBO；但输入 colortex/shadow/history 仍是共享的 |
| Iris `uniforms/CameraUniforms` | `getUnshiftedCameraPosition()` 使用 `gameRenderer.getMainCamera()` | feed 的相机位置 uniform 仍是主视角 |
| Iris `shadows/ShadowRenderer` | `createShadowModelView` 使用 `CameraUniforms.getUnshiftedCameraPosition()`；阴影渲染中心同样来自主相机 | 阴影贴图不是为 feed 相机渲染 |
| Veil `impl/.../IrisPipelineAccess` | 反射读写 `LevelRenderer` 中的 Iris pipeline 字段 | Veil 只恢复 LevelRenderer 字段，不恢复 `PipelineManager.pipeline` |
| Veil `forge/mixin/client/perspective/iris/PipelineManagerMixin` | 透视渲染时把维度 ID 改为 `veil_perspective_<dimension>` | Iris 为 feed 创建/缓存独立的透视 pipeline；同维度所有 feed 共享 |
| Iris `pipeline/PipelineManager` | `preparePipeline` 创建并缓存；`getPipelineNullable`/`getPipeline` 只读 `pipeline` 字段 | 要同时拦截三个方法，才能覆盖 Iris 自身、Sodium 和 Veil 的查询 |

---

## 7. 功能边界

### 7.1 支持

| 能力 | 兼容层后的表现 | 说明 |
|---|---|---|
| 地形深度遮挡 | 支持 | 原版地形写入 feed depth；实体/透明/水按 feed 深度测试 |
| 现有 light/AO mesh | 支持 | 复用世界已构建的 Sodium mesh 中的方块光/AO 顶点数据；不重新计算光影包 AO |
| 透明、实体、方块实体 | 支持 | 原版 `RenderType` 和实体渲染路径 |
| 天气、雨雪 | 支持 | `shouldRenderWeather=true`、`shouldRenderWeatherParticles=true`；雨雪深度写入按原版 |
| 天空、云、日月星辰 | 支持 | Vanilla `CloudSetting.DEFAULT`；`shouldRenderSun/Moon/Stars/SkyDisc` 均为 true |
| 原版实体投影 | 支持 | `shouldDisableVanillaEntityShadows=false`，MC 仍绘制原版实体阴影 |
| 主视角 Iris | 完整支持 | feed 作用域结束后恢复 `PipelineManager` 原状态，主世界 pipeline 不变 |
| 20 FPS、像素预算、UV | 不变 | 仍由 `ClientCameraFeeds` 控制，不进入 Iris 的 resize 循环 |
| 多 feed 同时显示 | 支持 | 每个 feed 独立 FBO/front-back；共享的是 Vanilla 路径，不是 Iris 的 colortex |

### 7.2 不支持

| 能力 | 状态 | 原因 |
|---|---|---|
| feed 内光影包动态阴影贴图 | 不包含 | 没有运行 `ShadowRenderer`，没有 per-feed shadowtex |
| feed 内 PBR（normal/specular） | 不包含 | 没有 Iris gbuffer program 和材质映射 |
| feed 内 SSAO / 屏幕空间反射 | 不包含 | 没有 deferred/composite |
| feed 内 TAA / temporal 抗锯齿 | 不包含 | 没有 per-feed previous frame/history |
| feed 内光影包后处理（色调、bloom、体积光等） | 不包含 | 没有 final/composite 链路 |
| feed 内光影包自定义天空/云/水/植被波动 | 不包含 | 使用原版天空云和原版水/植被 |
| feed 内 DH LOD / 光影包 DH 着色 | 不包含 | 没有 Iris DH 兼容路径 |
| 每 feed 独立的光影包相机 uniform | 不包含 | 作用域内根本不用 Iris shader，改用原版渲染 |

### 7.3 “原版实体阴影”与“光影包动态阴影”的区别

这两个概念容易混淆，必须分开描述：

- **原版实体阴影**：Minecraft 自己在实体下方绘制的深色阴影贴片/原版实体阴影渲染，不依赖 shadow map。只要 `shouldDisableVanillaEntityShadows()` 返回 false，它就会在 feed 中出现。本方案的 Vanilla pipeline 正好返回 false，因此支持。
- **光影包动态阴影**：Iris 的 shadow pass 渲染 shadowtex/shadowcolor，gbuffer/composite 再按光源方向和 shadow map 采样，得到方向性、彩色、软阴影等效果。它需要 `ShadowRenderer`、shadow targets 和完整 Iris pipeline；本方案在 feed 内不运行，因此不支持。

因此文档和验收中应表述为“feed 支持原版实体投影，但不支持光影包动态阴影”，不能简写成“feed 支持阴影”。

---

## 8. 若未来要在 feed 内实现完整 Iris

这不是当前推荐方案，列出仅用于界定未来工作量和风险。

### 8.1 必须补齐的部分

1. **按实际 depth texture ID 修附件，而不是只依赖 version**
   - 在 Veil wrapper 切换、front/back 切换、窗口 resize 时，强制 Iris 的深度缓存失效并重新挂 depth attachment。
   - 需要修改/扩展 `MixinRenderTarget` 的版本语义，或给 `RenderTargets` 增加“强制 depth texture”路径。
   - 仅修 version 不够：还要处理 depth ID 与 colortex 尺寸不一致、framebuffer completeness、noTranslucents/noHand 副本。

2. **修 camera 和 shadow center**
   - `CameraUniforms` 的相机位置、`ShadowRenderer` 的 shadow modelview/中心/frustum 必须使用 feed 的 `Camera` 或每 feed 的 captured state。
   - 需要 per-view 的 `CapturedRenderingState`（至少 camera position、fog、tick delta、部分光照状态），不能在全局单例上覆盖主世界状态。
   - shadow map 必须为 feed 相机/光源重新渲染，或者明确限制只使用主视角阴影（那就不算完整）。

3. **每 feed 独立的渲染资源**
   - 独立 `RenderTargets`：colortex main/alt、depth、noTranslucents/noHand、centerDepth、custom images。
   - 独立 `ShadowRenderTargets`：shadowtex/shadowcolor 及阴影 composite。
   - 独立 previous-frame/temporal history、composite 中间纹理和 final pass 输入。
   - 独立的 pipeline 生命周期和尺寸管理，不可继续共用主世界/其他 feed 的缓存。

4. **修 Veil simpleFbo 缓存**
   - 现有 `IrisRenderingPipelineMixin.veil$bindSimpleFramebuffer` 只按 width/height 判断缓存是否有效。
   - 必须按实际 color/depth texture ID、版本、front/back 目标来区分；feed 或尺寸变化时释放/重建。
   - 否则同尺寸的第二个 feed 会复用第一个 feed 的 wrapper。

5. **补 finalizeGameRendering 和完整 pass 生命周期**
   - feed 内需要完整执行 `beginLevelRendering -> renderShadows -> gbuffers -> beginTranslucents -> finalizeLevelRendering`，必要时处理 `finalizeGameRendering`/颜色空间。
   - final pass 必须写入 feed FBO，且不能污染主世界的 main target 绑定、viewport、program、sampler 状态。
   - pipeline 的 destroy/reload 必须与 feed 生命周期匹配，不能在帧中途销毁正在采样的纹理。

6. **承担每 feed 的完整 pass 成本**
   - 每个 feed 都执行 shadow map、gbuffer、deferred、composite、final。
   - 当前 20 FPS/8M 像素的预算不足以覆盖多个 feed 的完整 Iris pass；需要独立的预算、分辨率上限、阴影分辨率策略和可能的串行/降级策略。
   - 透明、天气、实体等 pass 也要按 Iris 的阶段重新安排，不能只调用一次 `renderLevel` 就当作完成。

### 8.2 结论

完整 feed 内 Iris 需要“第二套视图渲染器”的能力：独立 camera/shadow/targets/history/pass 生命周期。它不是一两个 mixin 能补齐的增量，也不应通过反复切换 `WorldRenderingSettings` 或伪造 `LevelRenderer` pipeline 字段来实现。

如果上游 Iris/Veil 未来提供正式的多视图/多目标 API，应优先使用上游 API；否则需要维护一套与 Iris 内部版本强绑定的兼容层，并承担升级成本。

---

## 9. 建议类与改动点（仅方案，不实现）

| 类/文件 | 类型 | 建议职责 |
|---|---|---|
| `IrisCameraRenderState` | 新增 client 类 | 持有共享 `VanillaRenderingPipeline`；提供 `open()`/`close()` 的 `AutoCloseable` 作用域；维护 active 标志；只在渲染线程使用；Iris 不存在时不加载 |
| `IrisCameraPipelineMixin` | 新增 client mixin | `@Mixin(PipelineManager.class)`；在 active 时拦截 `preparePipeline`、`getPipelineNullable`、`getPipeline`，返回共享 Vanilla；不改字段；不创建维度 pipeline |
| `CreateShiningStageClient` | 修改 | 在客户端初始化（世界/chunk worker 之前）调用一次 `IrisCameraRenderState.init()`；仅在 Iris 已加载时执行；不重建共享实例 |
| `ClientCameraFeeds` | 修改 | 在整批 feed 的 `renderLevel` 外层加 `try (IrisCameraRenderState ...)`；保留每 feed 的 `SodiumCameraRenderState`；确保异常和 `AdvancedFbo.unbind()` 路径都能恢复 |
| 独立 mixin 配置 | 新增资源 | 只包含 Iris client mixin；用 `IMixinConfigPlugin` 以 `ModList.isLoaded("iris")` 为门控；`required: false` 不能替代目标类缺失时的跳过 |
| `build.gradle` | 修改 | 对 Iris 加 `compileOnly`，锁定 `1.8.14-beta.1+mc1.21.1` 或等价本地 jar；不 jarJar、不声明 required；升级 Iris 时强制复核内部方法签名 |

实现细节建议：

- `IrisCameraRenderState` 不要把 Iris 类型暴露在会被无条件加载的公共签名中；可以用一个仅在 Iris 存在时初始化的 holder，避免 `NoClassDefFoundError`。
- mixin 在 `preparePipeline` HEAD 直接返回；即使 Veil 的 `PipelineManagerMixin` 先改写了维度参数，也不会进入原方法或创建 `veil_perspective_*` Iris pipeline。
- `getPipelineNullable()` 必须返回共享 Vanilla，不能返回 `null` 让 Sodium 误判；`getPipeline()` 返回非空 Optional。
- 作用域关闭后不要清理/销毁共享 Vanilla 实例；它没有需要恢复的 GL 资源。
- 如果 Iris 在运行期被禁用/切换光影包，共享实例仍有效；但需要确认 Iris 的 `PipelineManager` 仍存在，且主世界 pipeline 已恢复。

---

## 10. 游戏验收

以下验收项针对“推荐的最低兼容层”。每项同时给出通过标准和失败信号。

### 10.1 基础显示与双缓冲

- 两个 feed 同时显示不同摄像头，连续更新。
- 通过：画面稳定，无交替黑帧、无前一帧残影；front/back 交换后显示器采样旧帧的语义符合预期。
- 失败：每隔一帧黑/闪；某个 feed 永远显示第一帧；两个 feed 画面串台。

### 10.2 多分辨率 feed

- 覆盖 56×56、112×112、168×56、176×176 等尺寸，以及单行/单列/九宫格。
- 通过：每个尺寸独立正确，UV 切片和横纵比正确；切换尺寸后画面重建，不污染其他 feed。
- 失败：小屏借大屏分辨率；切换后黑屏；其他 feed 被 resize 影响；UV 拉伸。

### 10.3 远程摄像头与新 region

- 把摄像头放到远处或让 feed 观察未加载区域，移动触发新 chunk/region 构建。
- 通过：新区域逐步出现，mesh 格式正常，无崩溃、无长时间卡死；主世界光照/AO 不突变。
- 失败：新 region mesh 花屏/格式错乱；`reloadRequired` 反复触发；chunk worker 异常；feed 永久空白。

### 10.4 天空、云、雨、实体、透明、水

- 在 feed 中观察晴天、雨天、云、日月星辰、实体、玻璃/水/透明方块。
- 通过：这些内容均由原版路径可见；深度遮挡正确；原版实体阴影存在。
- 失败：天空全黑；云/天气缺失；透明排序错误；水面不可见；实体阴影消失。

### 10.5 主视角无残留

- feed 运行中/停止后观察主视角 HUD、世界颜色、深度、透明、光影效果。
- 通过：主视角与未启用显示器时一致；没有残留 FBO 绑定、错误 program、错误 viewport、颜色偏移；关闭显示器后主世界正常。
- 失败：主视角变暗/变亮；HUD 被离屏内容覆盖；主世界 pipeline 被替换成 Vanilla；切换显示器后需要重载资源才恢复。

### 10.6 光影/资源 reload 与窗口 resize

- 切换光影包开关、按 F3+T 重载资源、切换窗口大小/全屏。
- 通过：feed 自动重建；主视角 pipeline 正确恢复；无 GL 错误、无重复 pipeline 泄漏、无持续 `reloadRequired`。
- 失败：reload 后黑屏；Iris 报错创建 `veil_perspective_*`；窗口 resize 后 feed 尺寸/UV 错；显存持续增长。

### 10.7 TAA 光影包

- 使用启用 TAA/temporal 的光影包，主视角正常，feed 显示。
- 通过：feed 始终走 Vanilla pipeline，不受主视角 TAA history 影响；不出现跨镜头残影；主视角 TAA 仍正常。
- 失败：feed 出现主视角运动拖影；两个 feed 互相污染；主视角 TAA 因 feed 渲染而重置/抖动。

### 10.8 其他组合

- Iris 未安装：通过。无 mixin 应用、无 `NoClassDefFoundError`、显示器正常。
- Iris 已安装但未启用光影包：通过。feed 正常，共享 Vanilla 路径工作。
- 暂停/恢复、维度切换、登出/重进：通过。feed 重置，pipeline 状态不残留。
- 多个摄像头互相拍摄：通过。不会递归渲染，显示上一帧语义。
- 性能：通过。20 FPS 限速和 8M 像素预算生效；feed 不再触发 Iris colortex/shadow 的反复 resize；主世界帧率无持续下降。

### 10.9 状态不变量（建议在开发构建中断言/记录）

- feed 作用域前后 `PipelineManager.pipeline` 仍指向主世界 Iris pipeline。
- feed 期间 `WorldRenderingSettings.reloadRequired` 不被置位。
- `WorldRenderingSettings` 的 vertex format、AO、separate AO/entity draws、block type ids 在 feed 前后不变。
- `LevelRenderer.pipeline` 在 Veil 返回后恢复为原值/清空，不残留 Vanilla。
- 所有 feed 结束后没有 Iris framebuffer 处于绑定状态。

---

## 11. 调查结论与限制

- 本文结论基于静态源码/字节码：
  - `run/mods/iris-neoforge-1.8.14-beta.1+mc1.21.1.jar`。
  - Gradle 缓存中的 Veil `4.3.2` sources jar 与 binary jar。
  - Sodium `0.8.13` 相关兼容目标。
  - 当前 `src/main` 中的 `ClientCameraFeeds`、`SodiumCameraRenderState`、`CreateShiningStageClient`。
- 本次调查**没有修改代码、没有构建、没有启动游戏**；没有做 GL 帧捕获或运行时日志验证。
- 文中黑屏、闪屏、残影、卡顿等具体表现是从状态不一致推导出的合理现象，已明确标为“推断”；机制性缺陷（depth version、wrapper ID、共享目标、主相机 uniform、构造器副作用）由代码路径确认。
- `build/classes/java/main/.../mixin/IrisCameraPipelineMixin.class` 和 `build/tmp/...` 中的旧编译产物不属于当前功能：
  - `src/main` 中没有对应的 `IrisCameraPipelineMixin.java`。
  - `src/main/resources/create_shining_stage.mixins.json` 的 client 列表中没有它。
  - `build/resources/main/create_shining_stage.mixins.json` 中仍列有它，是旧构建的残留。
  - 旧 class 中可见 `createShiningStage$useVanillaCameraPipeline(Object, CallbackInfoReturnable)`，只能说明过去做过实验，不能作为当前已实现兼容层的依据。

---

## 12. 上游参考

以下链接统一固定到调查使用的提交，避免分支移动导致行号/内容漂移。

### Iris `eb7afb99f747cc8ed5ee4072119539035d33cefd`

- `PipelineManager`：<https://github.com/IrisShaders/Iris/blob/eb7afb99f747cc8ed5ee4072119539035d33cefd/common/src/main/java/net/irisshaders/iris/pipeline/PipelineManager.java>
- `VanillaRenderingPipeline`：<https://github.com/IrisShaders/Iris/blob/eb7afb99f747cc8ed5ee4072119539035d33cefd/common/src/main/java/net/irisshaders/iris/pipeline/VanillaRenderingPipeline.java>
- `IrisRenderingPipeline`：<https://github.com/IrisShaders/Iris/blob/eb7afb99f747cc8ed5ee4072119539035d33cefd/common/src/main/java/net/irisshaders/iris/pipeline/IrisRenderingPipeline.java>
- `WorldRenderingPipeline`：<https://github.com/IrisShaders/Iris/blob/eb7afb99f747cc8ed5ee4072119539035d33cefd/common/src/main/java/net/irisshaders/iris/pipeline/WorldRenderingPipeline.java>
- `RenderTargets`：<https://github.com/IrisShaders/Iris/blob/eb7afb99f747cc8ed5ee4072119539035d33cefd/common/src/main/java/net/irisshaders/iris/targets/RenderTargets.java>
- `MixinRenderTarget`：<https://github.com/IrisShaders/Iris/blob/eb7afb99f747cc8ed5ee4072119539035d33cefd/common/src/main/java/net/irisshaders/iris/mixin/MixinRenderTarget.java>
- `MixinLevelRenderer`：<https://github.com/IrisShaders/Iris/blob/eb7afb99f747cc8ed5ee4072119539035d33cefd/common/src/main/java/net/irisshaders/iris/mixin/MixinLevelRenderer.java>
- `MixinShaderChunkRenderer`（Sodium 兼容）：<https://github.com/IrisShaders/Iris/blob/eb7afb99f747cc8ed5ee4072119539035d33cefd/common/src/main/java/net/irisshaders/iris/compat/sodium/mixin/MixinShaderChunkRenderer.java>
- `CapturedRenderingState`：<https://github.com/IrisShaders/Iris/blob/eb7afb99f747cc8ed5ee4072119539035d33cefd/common/src/main/java/net/irisshaders/iris/uniforms/CapturedRenderingState.java>
- `CameraUniforms`：<https://github.com/IrisShaders/Iris/blob/eb7afb99f747cc8ed5ee4072119539035d33cefd/common/src/main/java/net/irisshaders/iris/uniforms/CameraUniforms.java>
- `ShadowRenderer`：<https://github.com/IrisShaders/Iris/blob/eb7afb99f747cc8ed5ee4072119539035d33cefd/common/src/main/java/net/irisshaders/iris/shadows/ShadowRenderer.java>
- `ShadowRenderTargets`：<https://github.com/IrisShaders/Iris/blob/eb7afb99f747cc8ed5ee4072119539035d33cefd/common/src/main/java/net/irisshaders/iris/shadows/ShadowRenderTargets.java>
- `FinalPassRenderer`：<https://github.com/IrisShaders/Iris/blob/eb7afb99f747cc8ed5ee4072119539035d33cefd/common/src/main/java/net/irisshaders/iris/pipeline/FinalPassRenderer.java>
- `WorldRenderingSettings`：<https://github.com/IrisShaders/Iris/blob/eb7afb99f747cc8ed5ee4072119539035d33cefd/common/src/main/java/net/irisshaders/iris/shaderpack/materialmap/WorldRenderingSettings.java>

### Veil `540ad3778c1a5dafe905420adb21cb05e459b5c4`

- `VeilLevelPerspectiveRenderer`：<https://github.com/FoundryMC/Veil/blob/540ad3778c1a5dafe905420adb21cb05e459b5c4/common/src/main/java/foundry/veil/api/client/render/VeilLevelPerspectiveRenderer.java>
- `IrisPipelineAccess`：<https://github.com/FoundryMC/Veil/blob/540ad3778c1a5dafe905420adb21cb05e459b5c4/common/src/main/java/foundry/veil/impl/client/render/perspective/IrisPipelineAccess.java>
- `PipelineRenderTargetMixin`：<https://github.com/FoundryMC/Veil/blob/540ad3778c1a5dafe905420adb21cb05e459b5c4/common/src/main/java/foundry/veil/mixin/pipeline/client/PipelineRenderTargetMixin.java>
- `IrisRenderingPipelineExtension`：<https://github.com/FoundryMC/Veil/blob/540ad3778c1a5dafe905420adb21cb05e459b5c4/common/src/main/java/foundry/veil/ext/iris/IrisRenderingPipelineExtension.java>
- `PipelineManagerMixin`（NeoForge）：<https://github.com/FoundryMC/Veil/blob/540ad3778c1a5dafe905420adb21cb05e459b5c4/neoforge/src/main/java/foundry/veil/forge/mixin/client/perspective/iris/PipelineManagerMixin.java>
- `ShaderWrapperMixin`（NeoForge）：<https://github.com/FoundryMC/Veil/blob/540ad3778c1a5dafe905420adb21cb05e459b5c4/neoforge/src/main/java/foundry/veil/forge/mixin/compat/iris/ShaderWrapperMixin.java>
- `IrisRenderingPipelineMixin`（NeoForge）：<https://github.com/FoundryMC/Veil/blob/540ad3778c1a5dafe905420adb21cb05e459b5c4/neoforge/src/main/java/foundry/veil/forge/mixin/compat/iris/IrisRenderingPipelineMixin.java>

## 13. 实施补充：feed 中恢复 mesh 明暗

静态核对后更正第 1、4 节关于“现有 light/AO mesh 可直接使用”的前提：Iris shaderpack mesh 可能与 Sodium 原生 shader 的顶点颜色约定不同。Iris separate AO 会将 AO 写入压缩顶点颜色的 alpha，而 Sodium 原生 opaque shader 会把该 alpha 当材质透明度；Iris 禁用方向阴影时，mesh 也没有原版按面写入的亮度。因此 feed 虽继续使用原 lightmap 采样，方块面明暗与角落 AO 仍需单独恢复。

实现只在 Iris feed 作用域内为 Sodium `ShaderChunkRenderer` 编译兼容 opaque shader：separate AO 开启时把顶点 alpha 乘回 RGB 并将该通道恢复为不透明；方向阴影被禁用时，通过 fragment world-position 导数估计面法线，近似应用原版上下/东西/南北亮度。兼容程序用克隆的 `TerrainRenderPass` 作为独立 cache key，并留在 Sodium renderer 自己的 program map 中，由其原有销毁流程释放。主视角 program、`WorldRenderingSettings` 和 chunk mesh 不切换、不重建。

方向 shade 是从片元导数重建的近似；非轴对齐面、模型显式 `shade:false`（该标记没有保留在 compact mesh 中）以及 shaderpack 特有的 block lighting 不能保证完全还原，仍需游戏内画面验收。本次只完成编译验证，未启动游戏。

补充 lightmap 坐标边界：Iris `XHFPTerrainVertex` 把 block/sky light 字节限制到 `[0,240]`，所以 0 光编码成 UV 0；Sodium compact 编码使用 `[8,248]`。Sodium 光照纹理线性过滤且未显式设 wrap，OpenGL 默认 `REPEAT`，UV 0 会跨 lightmap 首尾采样。Iris XHFP feed shader 因此把坐标限制到 `[8,248]/256` 的 texel 中心；中间等级和主视角路径不变。

Iris XHFP `packLightAndData` 也没有保存 Sodium material byte 中的 alpha cutoff bits。Iris mesh 因此会让 `USE_FRAGMENT_DISCARD` 下 Sodium shader 的阈值退化到 0，cutout 草纹理的透明像素会被着色而不是丢弃。仅对 `supportsFragmentDiscard()` 且 Iris XHFP 的 feed pass 使用本地 BSL 配置的 `0.1` cutoff；translucent pass 保留原 alpha 混合。

Monitor 的 aperture quad 保留模型面前 `1/128` 的 world-space separation，并在它自己的 render type 使用 `POLYGON_OFFSET_LAYERING`。这是针对 pack terrain shader 的 TAA clip-space jitter 与自定义 Veil quad 未 jitter、远处深度量化导致屏幕表面间歇遮挡的静态修正；未做游戏内画面验证。
