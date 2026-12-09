package dev.anvilcraft.lib.v2.test.port;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.anvilcraft.lib.v2.rendering.ALROptimizations;
import dev.anvilcraft.lib.v2.rendering.extension.blaze3d.compute.ALRComputeCapabilities;
import dev.anvilcraft.lib.v2.rendering.optimization.occlusion.noop.NoOpOcclusionCuller;
import dev.anvilcraft.lib.v2.font.AnvilLibFont;
import dev.anvilcraft.lib.v2.test.wheel.WheelDemoMenus;
import dev.anvilcraft.lib.v2.wheel.api.WheelSelectionEffect;
import dev.anvilcraft.lib.v2.wheel.client.gui.screen.WheelScreen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import dev.anvilcraft.lib.v2.rendering.cachedber.pipeline.CachedBlockEntityRenderingPipeline;
import dev.anvilcraft.lib.v2.test.all.TestBlocks;
import dev.anvilcraft.lib.v2.test.client.cber.TestCachedRenderer;
import dev.anvilcraft.lib.v2.test.client.compute.ComputeSupport;
import dev.anvilcraft.lib.v2.test.client.screen.GuiTestScreen;
import dev.anvilcraft.lib.v2.test.client.tesr.TestBloomTESR;
import dev.anvilcraft.lib.v2.test.client.tesr.TestOcclusionTESR;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/** 在真实世界中验证缓存 BER、泛光、遮挡、计算着色器和画中画路径。 */
@net.neoforged.fml.common.EventBusSubscriber(modid = "anvillib_test", value = net.neoforged.api.distmarker.Dist.CLIENT)
public final class PortRenderingVerification {
    private static final Logger LOGGER = LoggerFactory.getLogger(PortRenderingVerification.class);
    private static BlockPos origin;
    private static int ticks;
    private static int phase;
    private static int phaseTicks;
    private static int synchronizationTicks;
    private static boolean synchronizedBlocks;
    private static dev.anvilcraft.lib.v2.rendering.projection.ProjectionRenderer projection;
    private static int projectionFrames;

    public static void prepare() throws Exception {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.gui.setScreen(null);
        origin = minecraft.player.blockPosition().offset(0, 0, 6).immutable();
        minecraft.getSingleplayerServer().submit(() -> {
            var level = minecraft.getSingleplayerServer().overworld();
            for (int dx : new int[]{-3, 0, 3}) {
                level.setBlockAndUpdate(origin.offset(dx, -1, 0), Blocks.STONE.defaultBlockState());
            }
            level.setBlockAndUpdate(origin.offset(-3, 0, 0), TestBlocks.TEST_CACHED_RENDERING.get().defaultBlockState());
            level.setBlockAndUpdate(origin, TestBlocks.TEST_BLOOM.get().defaultBlockState());
            level.setBlockAndUpdate(origin.offset(3, 0, 0), TestBlocks.TEST_OCCLUSION.get().defaultBlockState());
            PortVerification.check(level.getBlockEntity(origin.offset(-3, 0, 0)) != null, "服务端必须创建缓存测试方块实体");
        }).get();
        var scene = new dev.anvilcraft.lib.v2.rendering.projection.ProjectionScene(minecraft.level, origin);
        scene.put(BlockPos.ZERO, Blocks.STONE.defaultBlockState(), null);
        scene.put(new BlockPos(1, 0, 0), Blocks.WATER.defaultBlockState(), null);
        var chestPos = new BlockPos(0, 1, 0);
        var chestState = Blocks.CHEST.defaultBlockState();
        var chest = new net.minecraft.world.level.block.entity.ChestBlockEntity(chestPos, chestState);
        chest.setLevel(minecraft.level);
        scene.put(chestPos, chestState, chest);
        projection = new dev.anvilcraft.lib.v2.rendering.projection.ProjectionRenderer();
        projection.rebuild(scene, 160);
        TestCachedRenderer.submittedFrames = 0;
        TestBloomTESR.submittedFrames = 0;
        TestOcclusionTESR.submittedFrames = 0;
        minecraft.player.setPos(origin.getX() + 0.5, origin.getY(), origin.getZ() - 6.0);
        minecraft.player.setYRot(0);
        minecraft.player.setXRot(0);
    }

    public static boolean tick() throws Exception {
        Minecraft minecraft = Minecraft.getInstance();
        if (!synchronizedBlocks) {
            var blockEntity = minecraft.level.getBlockEntity(origin.offset(-3, 0, 0));
            if (blockEntity == null) {
                if (++synchronizationTicks >= 100) {
                    throw new AssertionError("缓存渲染测试方块同步到客户端: state="
                        + minecraft.level.getBlockState(origin.offset(-3, 0, 0))
                        + ", paused=" + minecraft.isPaused() + ", screen=" + minecraft.gui.screen());
                }
                return false;
            }
            PortVerification.check(true, "缓存渲染测试方块同步到客户端");
            CachedBlockEntityRenderingPipeline.getInstance().update(blockEntity, true);
            synchronizedBlocks = true;
        }
        ticks++;
        if (phase == 0) {
            if (ticks < 50) return false;
            PortVerification.check(TestCachedRenderer.submittedFrames > 0, "缓存 BER 必须实际提交模型");
            PortVerification.check(TestBloomTESR.submittedFrames > 0, "泛光 BER 必须实际提交模型");
            PortVerification.check(TestOcclusionTESR.submittedFrames > 0, "遮挡 BER 必须实际提交模型");
            var region = CachedBlockEntityRenderingPipeline.getInstance().getRenderRegion(ChunkPos.containing(origin.offset(-3, 0, 0)));
            PortVerification.check(!region.isEmpty(), "缓存 BER 必须保留可绘制的顶点缓冲");
            var culler = ALROptimizations.getOcclusionCuller();
            String backendName = RenderSystem.getDevice().getDeviceInfo().backendName();
            LOGGER.info(
                "PortRenderingVerification active backend={}, culler={}, computeSupported={}",
                backendName,
                culler.getClass().getSimpleName(),
                ALRComputeCapabilities.isComputeSupported()
            );
            PortVerification.check(ALRComputeCapabilities.isComputeSupported(), "计算着色器必须在当前后端受支持: " + backendName);
            PortVerification.check(ComputeSupport.INSTANCE != null, "ComputeSupport 必须在当前后端初始化: " + backendName);
            PortVerification.check(!(culler instanceof NoOpOcclusionCuller), "遮挡剔除不得回退为 NoOpOcclusionCuller: " + backendName);
            var statistics = culler.collectStatistics();
            PortVerification.check(statistics != null && statistics.features() > 0, "遮挡器必须收到特性几何：" + statistics);
            PortVerification.check(statistics != null && statistics.rendered() > 0, "无遮挡演示方块必须通过遮挡测试：" + statistics);
            checkGraphicsErrors("世界演示渲染不得产生图形后端错误");
            PortVerification.check(projection.isValid() && projectionFrames > 0, "世界结构投影必须实际绘制方块、流体和方块实体");
            screenshot("port-rendering-world.png");
            setOccluder(true);
            phase = 1;
            phaseTicks = 0;
            return false;
        }
        if (phase == 1) {
            phaseTicks++;
            var statistics = ALROptimizations.getOcclusionCuller().collectStatistics();
            if (statistics != null && statistics.culled() > 0) {
                LOGGER.info("PortRenderingVerification occluded after {} ticks: {}", phaseTicks, statistics);
                screenshot("port-rendering-occluded.png");
                setOccluder(false);
                phase = 2;
                phaseTicks = 0;
                return false;
            }
            if (phaseTicks >= 120) {
                PortVerification.check(false, "实体墙后的演示方块必须被剔除：" + statistics);
            }
            return false;
        }
        if (phase == 2) {
            phaseTicks++;
            var statistics = ALROptimizations.getOcclusionCuller().collectStatistics();
            if (phaseTicks >= 5 && statistics != null && statistics.rendered() > 0 && statistics.culled() == 0) {
                LOGGER.info("PortRenderingVerification un-occluded after {} ticks: {}", phaseTicks, statistics);
                float[] actual = ComputeSupport.INSTANCE.add(new float[]{1, 2, 3, 4}, 2);
                PortVerification.check(java.util.Arrays.equals(actual, new float[]{3, 4, 5, 6}), "GPU 计算及缓冲读回结果");
                minecraft.gui.setScreen(new GuiTestScreen() {
                    @Override
                    public void extractRenderState(GuiGraphicsExtractor graphics) {
                        super.extractRenderState(graphics);
                        graphics.anvillib$text(AnvilLibFont.getSelectFont(), "AnvilLib 26.4 字体渲染", 10, 5, 0xFFFFFFFF);
                    }
                });
                phase = 3;
                phaseTicks = 0;
                return false;
            }
            if (phaseTicks >= 120) {
                PortVerification.check(false, "移除遮挡墙后必须恢复绘制：" + statistics);
            }
            return false;
        }
        phaseTicks++;
        if (phaseTicks == 30) {
            screenshot("port-rendering-gui.png");
            checkGraphicsErrors("画中画与 GUI 渲染不得产生图形后端错误");
        }
        if (phaseTicks == 40) {
            minecraft.gui.setScreen(WheelScreen.tap(WheelDemoMenus.buildTapDemo(8, WheelSelectionEffect.ANNULAR_SECTOR)));
        }
        if (phaseTicks == 70) {
            screenshot("port-rendering-wheel.png");
            checkGraphicsErrors("轮盘模糊与选中效果不得产生图形后端错误");
        }
        if (phaseTicks < 80) return false;
        cleanup();
        return true;
    }

    public static void cleanup() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null && minecraft.gui != null) {
            minecraft.gui.setScreen(null);
        }
        if (projection != null) {
            projection.close();
            projection = null;
        }
    }

    private static void checkGraphicsErrors(String message) {
        var device = RenderSystem.getDevice();
        String backendName = device.getDeviceInfo().backendName();
        if ("OpenGL".equals(backendName)) {
            PortVerification.check(GL11.glGetError() == GL11.GL_NO_ERROR, message);
            return;
        }
        if ("Vulkan".equals(backendName)) {
            List<String> debugMessages = device.getLastDebugMessages();
            for (String debugMessage : debugMessages) {
                if (debugMessage.contains("Validation Error") || debugMessage.contains("VUID-")) {
                    PortVerification.check(false, message + " (" + debugMessage + ")");
                }
            }
            return;
        }
        PortVerification.check(false, "未知图形后端: " + backendName);
    }

    @net.neoforged.bus.api.SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void renderProjection(net.neoforged.neoforge.client.event.RenderLevelStageEvent.AfterLevel event) {
        if (projection == null) return;
        var camera = event.getLevelRenderState().cameraRenderState;
        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.last().pose().set(event.getModelViewMatrix());
        pose.translate(origin.getX() - camera.pos.x - 2, origin.getY() - camera.pos.y + 2, origin.getZ() - camera.pos.z + 1);
        projection.render(pose, camera);
        projectionFrames++;
    }

    private static void screenshot(String name) {
        Minecraft minecraft = Minecraft.getInstance();
        Screenshot.grab(minecraft.gameDirectory, name, minecraft.gameRenderer.mainRenderTarget(), 1, message -> {});
    }

    private static void setOccluder(boolean present) throws Exception {
        Minecraft.getInstance().getSingleplayerServer().submit(() -> {
            var level = Minecraft.getInstance().getSingleplayerServer().overworld();
            for (int x = 1; x <= 4; x++) {
                for (int y = 0; y <= 3; y++) {
                    level.setBlockAndUpdate(origin.offset(x, y, -2),
                        (present ? Blocks.STONE : Blocks.AIR).defaultBlockState());
                }
            }
        }).get();
    }
}
