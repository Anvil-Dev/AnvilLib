package dev.anvilcraft.lib.v2.rendering.cachedber.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

public class CachedBlockEntityRenderDispatcher {
    public static final CachedBlockEntityRenderDispatcher INSTANCE = new CachedBlockEntityRenderDispatcher();

    private final Map<BlockEntityType<?>, CachedBlockEntityRenderer<?, ?>> renderers = new HashMap<>();
    private final Logger logger = LogUtils.getLogger();
    private final Map<Identifier, Predicate<BlockEntity>> extractionExclusions = new ConcurrentHashMap<>();

    /**
     * 注册缓存重建时的实体排除规则，供预览等需要临时隐藏原实体的场景使用。
     * 相同标识替换旧规则，任一规则匹配时跳过本次提取。可见性改变后由调用方请求缓存重建。
     */
    public void registerExtractionExclusion(Identifier id, Predicate<BlockEntity> exclusion) {
        this.extractionExclusions.put(id, exclusion);
    }

    public <T extends BlockEntity, S extends CachedBlockEntityRenderState> void registerRenderer(
        BlockEntityType<T> type,
        CachedBlockEntityRenderer<T, S> renderer
    ) {
        CachedBlockEntityRenderer<?, ?> old = renderers.put(type, renderer);
        if (old != null) {
            logger.warn("Replacing old CachedBlockEntityRenderDispatcher {} with {}", old, renderer);
        }
    }

    public <T extends BlockEntity, S extends CachedBlockEntityRenderState> void registerRenderer(
        Supplier<BlockEntityType<T>> type,
        CachedBlockEntityRenderer<T, S> renderer
    ) {
        registerRenderer(type.get(), renderer);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public <E extends BlockEntity, S extends CachedBlockEntityRenderState> @Nullable S tryExtractRenderState(
        E blockEntity,
        float partialTicks,
        Camera camera
    ) {
        BlockEntityType<?> type = blockEntity.getType();
        CachedBlockEntityRenderer<E, S> renderer = (CachedBlockEntityRenderer) renderers.get(type);
        if (renderer == null) {
            return null;
        }
        for (Predicate<BlockEntity> exclusion : this.extractionExclusions.values()) {
            if (exclusion.test(blockEntity)) {
                return null;
            }
        }
        S state = renderer.createRenderState();
        return renderer.extractRenderState(blockEntity, state, partialTicks, camera);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public <S extends CachedBlockEntityRenderState> void submit(
        S renderState,
        PoseStack poseStack,
        SubmitNodeCollector submitNodeCollector,
        CameraRenderState camera
    ) {
        BlockEntityType<?> type = renderState.blockEntityType;
        CachedBlockEntityRenderer<?, S> renderer = (CachedBlockEntityRenderer) renderers.get(type);
        if (renderer == null) return;

        renderer.submit(renderState, poseStack, submitNodeCollector, camera);
    }

    public boolean hasRenderer(BlockEntity be) {
        return renderers.containsKey(be.getType());
    }
}
