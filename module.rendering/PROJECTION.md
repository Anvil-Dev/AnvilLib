# Native structure projections (26.4)

The `dev.anvilcraft.lib.v2.rendering.projection` package ports the 1.21.1 renderer contract to the existing native rendering module. It does not require OpenGL vertex-buffer calls or a second renderer module.

Populate a `ProjectionScene` with local block positions, optional block entities, and entities. Populate all neighbors before calling `ProjectionRenderer.rebuild(scene, alpha)`; alpha is in `[0, 255]`. The scene preserves model data, shifted fluid neighbors and a customizable tint callback. Entities remain caller-owned and are never spawned or ticked by the renderer. Supply render-ready entities: on 26.4.1 even a preview-only entity needs an assigned ID before vanilla render-state extraction.

Use the client render thread. `rebuild` uploads geometry: never call it in an active render pass. Rebuild after scene/layer changes or whenever `isValid()` becomes false after resource reload or world unload. Movement requires only a new pose. Call `close()` on replacement, world exit and permanent removal; repeated close is safe.

## Borrowed pass (classic transparency)

Extract preview data into `LevelRenderState` in `ExtractLevelRenderStateEvent`. In `PrepareRenderBuffersEvent`, update/rebuild the renderers and collect placements into a fresh list for that view. The level model-view already includes camera rotation here; do not multiply by the view rotation twice.

```java
var camera = event.getLevelRenderState().cameraRenderState;
var pose = new PoseStack();
pose.translate(origin.getX() - camera.pos.x, origin.getY() - camera.pos.y, origin.getZ() - camera.pos.z);
var placement = renderer.prepare(pose, camera);
// Alternatively: renderer.prepare(pose, camera, level, origin) for missing blocks and error overlays.
if (placement != null) placements.add(placement);
// Once, after collecting all placements:
ProjectionRenderer.prepareRenderBuffers(placements);
```

In `RenderLevelStageEvent.AfterTranslucentBlocks`, use the same frame's list:

```java
ProjectionRenderer.renderAll(event.getRenderPass(), placements);
```

For a single placement, `placement.prepareRenderBuffers()` and then `placement.render(pass)` are equivalent. Use one batch for shared occlusion: all depth draws precede all colors, then overlays. A caller-created pass works too: prepare before opening it, with the intended model-view active. The active subpass must be compatible with `RenderPassLayouts.COLOR_DEPTH`. The caller owns and closes the pass. Draws set pipeline, uniforms, textures and vertex/index bindings just like vanilla `PreparedRenderType`; rebind these for subsequent custom draws. Do not rebuild or dispose of the renderer between preparation and execution. Discard the list at frame end, including on skipped views. Do not reuse frame-local uniforms across frames.

## Standalone pass (AfterLevel, shader packs and OIT)

`render(pose, camera)`, `render(pose, camera, level, origin)` and `renderAll(placements)` prepare outstanding work and own a pass on the main target. They require **no active pass**. Old binaries still link, but callers inside an active pass must migrate.

When `Minecraft.getInstance().gameRenderer.useImprovedTransparency()` is true, `AfterTranslucentBlocks` does not fire. Do not submit non-OIT projections to `OitTranslucent`: its stages target different attachments. For OIT or a shader pack, route the preview directly to `AfterLevel` using the extracted level data, not a flag set by `AfterTranslucentBlocks`. Skip shadow views. Collect and draw there with `ProjectionRenderer.renderAll(placements)`. At `AfterLevel` the level model-view has been popped: push the model-view stack, set it to identity, multiply a fresh pose by `event.getModelViewMatrix()` before camera-relative translation and restore the stack in `finally`. Choose only one route per view.

`ProjectionFeatures` provides native block-entity/entity submission for GUI previews too. Alpha 255 preserves the original render type. Call `clear()` to drop retained per-scene state without destroying its reusable native dispatcher, and `close()` when the owner is disposed. `ProjectionRenderTypes.blocks()` avoids applying entity diffuse lighting a second time to already shaded block/fluid quads.

The original 26.1 validation: module `compileJava`, `jar`, `check`, plus the paired Ageratum `runStructureTest` real-client fixture (33 checks covering cached rendering, layers, fluid neighbors, entities, movement, resource reload, replacement and cleanup). Ageratum contains repeatable 1.21.1 preview/projection captures. Custom resource packs, shader packs and other platforms were not validated in this node.
