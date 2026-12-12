package dev.anvilcraft.lib.v2.blueprint.client;

import dev.anvilcraft.lib.v2.blueprint.BlueprintBlockData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** 客户端虚拟方块视图。方块、方块实体和模型查询只使用预览数据，不写入真实世界。 */
public class PreviewWorld implements BlockAndTintGetter {
    private final Map<BlockPos, BlockState> blocks = new HashMap<>();
    private final Map<BlockPos, BlockEntity> blockEntities = new HashMap<>();
    private final Map<BlockPos, CompoundTag> blockEntityData = new HashMap<>();
    private final ClientLevel parent;
    private final List<Entity> entities = new ArrayList<>();
    private final Set<BlockPos> alwaysRendered = new HashSet<>();
    private @Nullable BoundingBox bounds;
    private long revision;
    private int currentVisibleLayer;
    private boolean allLayersVisible = true;

    public PreviewWorld(ClientLevel parent) {
        this.parent = parent;
    }

    protected ClientLevel parent() {
        return this.parent;
    }

    public long getRevision() {
        return this.revision;
    }

    public List<Entity> getEntities() {
        return Collections.unmodifiableList(this.entities);
    }

    public void addEntity(Entity entity) {
        this.entities.add(entity);
        this.revision++;
    }

    public int getCurrentVisibleLayer() {
        return this.currentVisibleLayer;
    }

    public boolean isAllLayersVisible() {
        return this.allLayersVisible;
    }

    public void setAllLayersVisible(boolean visible) {
        if (this.allLayersVisible != visible) {
            this.allLayersVisible = visible;
            this.revision++;
        }
    }

    /** 包围盒包含锚点、空白占位格和全部预览实体。 */
    public AABB getRenderBounds() {
        AABB box = new AABB(BlockPos.ZERO);
        if (this.bounds != null) {
            box = box.minmax(AABB.of(this.bounds));
        }
        for (Entity entity : this.entities) {
            box = box.minmax(entity.getBoundingBox());
        }
        return box;
    }

    public Optional<BlockPos> getMinPos() {
        return Optional.ofNullable(this.bounds).map(box -> new BlockPos(box.minX(), box.minY(), box.minZ()));
    }

    public Optional<BlockPos> getMaxPos() {
        return Optional.ofNullable(this.bounds).map(box -> new BlockPos(box.maxX(), box.maxY(), box.maxZ()));
    }

    public int horizontalSize() {
        if (this.bounds == null) {
            return 0;
        }
        int x = Math.max(0, this.bounds.maxX()) - Math.min(0, this.bounds.minX()) + 1;
        int z = Math.max(0, this.bounds.maxZ()) - Math.min(0, this.bounds.minZ()) + 1;
        return Math.max(x, z);
    }

    public int verticalSize() {
        if (this.bounds == null) {
            return 0;
        }
        return Math.max(0, this.bounds.maxY()) - Math.min(0, this.bounds.minY()) + 1;
    }

    @Override
    public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
        return this.isVisible(pos) ? this.blockEntities.get(pos) : null;
    }

    public void setBlockState(BlockPos pos, BlockState state) {
        this.setBlockState(pos, state, null);
    }

    public void setBlockState(BlockPos pos, BlockState state, @Nullable CompoundTag data) {
        this.store(pos.immutable(), state, data, null);
    }

    /** 对快照副本应用调用方的配置变换。即使没有专属渲染器也保留方块实体，便于相邻模型查询。 */
    public void setSnapshotBlock(BlockPos pos, BlockState state, @Nullable CompoundTag data, BlueprintBlockData.Adapter adapter) {
        this.store(pos.immutable(), state, data, adapter);
    }

    private void store(BlockPos pos, BlockState state, @Nullable CompoundTag data, BlueprintBlockData.@Nullable Adapter adapter) {
        if (this.blocks.put(pos, state) == null) {
            this.expandBounds(pos);
        }
        this.revision++;
        this.alwaysRendered.remove(pos);
        this.blockEntities.remove(pos);
        this.blockEntityData.remove(pos);
        @Nullable CompoundTag prepared = null;
        if (data != null) {
            prepared = BlueprintBlockData.prepare(pos, state, data, adapter);
            this.blockEntityData.put(pos, prepared.copy());
        }
        @Nullable BlockEntity entity = BlueprintBlockData.create(this.parent, pos, state, prepared);
        if (entity == null) {
            return;
        }
        if (adapter == null && data == null && Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(entity) == null) {
            return;
        }
        this.blockEntities.put(pos, entity);
    }

    private void expandBounds(BlockPos pos) {
        @Nullable BoundingBox box = this.bounds;
        if (box == null) {
            this.bounds = BoundingBox.fromCorners(pos, pos);
        } else if (!box.isInside(pos)) {
            this.bounds = new BoundingBox(
                Math.min(box.minX(), pos.getX()), Math.min(box.minY(), pos.getY()), Math.min(box.minZ(), pos.getZ()),
                Math.max(box.maxX(), pos.getX()), Math.max(box.maxY(), pos.getY()), Math.max(box.maxZ(), pos.getZ())
            );
        }
    }

    /** 返回独立的方块实体标签，调用方对它的修改不影响预览。 */
    public @Nullable CompoundTag getBlockEntityData(BlockPos pos) {
        if (!this.isVisible(pos)) {
            return null;
        }
        @Nullable CompoundTag data = this.blockEntityData.get(pos);
        return data == null ? null : data.copy();
    }

    public void setCurrentVisibleLayer(int layer) {
        if (this.currentVisibleLayer != layer) {
            this.currentVisibleLayer = layer;
            this.revision++;
        }
    }

    public void setBlockStateAlwaysRender(BlockPos pos, BlockState state) {
        this.setBlockState(pos, state);
        this.alwaysRendered.add(pos.immutable());
    }

    private boolean isVisible(BlockPos pos) {
        return this.allLayersVisible || this.alwaysRendered.contains(pos) || pos.getY() == this.currentVisibleLayer;
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        if (!this.isVisible(pos)) {
            return Blocks.AIR.defaultBlockState();
        }
        return this.blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
    }

    @Override
    public FluidState getFluidState(BlockPos blockPos) {
        return this.getBlockState(blockPos).getFluidState();
    }

    @Override
    public LevelLightEngine getLightEngine() {
        return LevelLightEngine.EMPTY;
    }

    @Override
    public int getHeight() {
        return 256;
    }

    @Override
    public int getMinY() {
        return -63;
    }

    @Override
    public int getBrightness(LightLayer type, BlockPos pos) {
        return 14;
    }

    @Override
    public int getRawBrightness(BlockPos pos, int amount) {
        return 14 - amount;
    }

    public void nextLayer() {
        if (this.bounds == null) {
            this.setCurrentVisibleLayer(0);
            return;
        }
        int first = Math.min(0, this.bounds.minY());
        int last = Math.max(0, this.bounds.maxY());
        this.setCurrentVisibleLayer(this.currentVisibleLayer >= last ? first : this.currentVisibleLayer + 1);
    }

    public void previousLayer() {
        if (this.bounds == null) {
            this.setCurrentVisibleLayer(0);
            return;
        }
        int first = Math.min(0, this.bounds.minY());
        int last = Math.max(0, this.bounds.maxY());
        this.setCurrentVisibleLayer(this.currentVisibleLayer <= first ? last : this.currentVisibleLayer - 1);
    }

    @Override
    public CardinalLighting cardinalLighting() {
        return CardinalLighting.DEFAULT;
    }

    @Override
    public int getBlockTint(BlockPos pos, ColorResolver color) {
        Biome value = Objects.requireNonNull(
            this.parent.registryAccess().lookupOrThrow(Registries.BIOME).getValue(Biomes.PLAINS)
        );
        return color.getColor(value, pos.getX(), pos.getZ());
    }

}
