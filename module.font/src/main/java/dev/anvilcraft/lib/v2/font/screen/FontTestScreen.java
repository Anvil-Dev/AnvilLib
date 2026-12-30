package dev.anvilcraft.lib.v2.font.screen;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import dev.anvilcraft.lib.v2.font.ALFont;
import dev.anvilcraft.lib.v2.font.AnvilLibFont;
import dev.anvilcraft.lib.v2.font.FontSpec;
import dev.anvilcraft.lib.v2.font.LogicalFont;
import dev.anvilcraft.lib.v2.font.sdf.SdfGuiFont;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.ApiStatus;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

@ApiStatus.Internal
public class FontTestScreen extends Screen {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final float[] HEADING_SCALES = {3.0f, 2.5f, 2.0f, 1.5f, 1.15f};
    private static final int COLUMN_GAP = 24;
    private static final List<String> WINDOWS = List.of("正在准备Windows");
    private static final List<String> ARTICLE = """
        中国传播家文化的主题餐厅
        心灵家港，幸福味道记忆处
        一群人，一辈子，干好传播家是本文化这件事
        家是本+传播共识+城市宣传+产品+店面+服务+可复制文化商业模式
        （具有社会标杆示范作用 自带两大永久生命力的大流量内容）
        新形势、新商业、新方向
        新模式、新机遇、新选择、新人生
        就业创业招商的智选
        方向大于努力，平台比能力更重要
        """.lines().toList();
    private static final List<Component> POWERSHELL = List.of(
        Component.literal("Windows PowerShell"),
        Component.literal("Copyright (C) Microsoft Corporation. All rights reserved."),
        Component.empty(),
        Component.literal("Install the latest PowerShell for new features and improvements!"),
        Component.literal("https://aka.ms/PSWindows"),
        Component.empty(),
        Component.literal("Loading personal and system profiles took 2700ms."),
        Component.empty(),
        starshipPrompt("HEAD (8b5d726)", "[!+?]"),
        command("cl"),
        Component.literal("用于 x86 的 Microsoft (R) C/C++ 优化编译器 19.50.35723 版"),
        Component.literal("版权所有(C) Microsoft Corporation。保留所有权利。"),
        Component.empty(),
        Component.literal("用法: cl [ 选项... ] 文件名... [ /link 链接选项... ]"),
        starshipPrompt("better/font", "[✘!?]"),
        command("./gradlew"),
        Component.literal("Starting a Gradle Daemon, 1 busy and 1 incompatible and 1 stopped Daemons"),
        Component.literal("could not be reused, use --status for details"),
        Component.literal("Calculating task graph as no cached configuration is available for tasks:"),
        Component.empty(),
        Component.literal("> Task :help").withStyle(ChatFormatting.BOLD),
        Component.empty(),
        Component.literal("Welcome to Gradle 9.7.1."),
        Component.empty(),
        Component.empty()
            .append(Component.literal("BUILD SUCCESSFUL").withStyle(ChatFormatting.BOLD).withColor(0x54D94B))
            .append(" in 8s"),
        Component.literal("1 actionable task: 1 executed"),
        Component.literal("Configuration cache entry stored.")
    );
    private static final List<String> LYRICS = """
        綺麗なものだけ見たいよ
        見下ろす世界は要らないもので溢れていたから
        涙なんかさ流せたら　洗い流せるかな
        色の無い貴方には　傷が目立つようで
        全部、全部このまま　分かったフリをしようよ
        出てこないね　ないね　このまま

        I AM THE STORM THAT IS APPROACHING
        Provoking black clouds in isolation
        I am reclaimer of my name
        Born in flames, I have been blessed
        My family crest is a demon of death!

        昨日一去不复回 哦耶
        开心比什么都贵
        覆水不能再收回 哦耶
        桃花谢了有玫瑰
        人生几十年总会有风雨来陪
        潇潇洒洒赴会今不醉不归
        往事后不后悔慢慢去体会
        此刻朋友这杯酒最珍贵
        快把酒满上干了这杯大声歌唱
        好朋友好朋友今宵多欢畅
        AWTError AVTError
        """.lines().toList();
    private static final String MISSING_GLYPH = Character.toString(0x10FFFF);
    private static final List<String> WINDOWS_INSIDER = List.of(
        "Windows 预" + MISSING_GLYPH + "体验成员内" + MISSING_GLYPH + "版本遇到问题，需要重启。",
        "我们只收集某些错误信息，然后你可以重新启动。"
    );

    private static final FontSpec TERMINAL_FONT = LogicalFont.MONOSPACED.at(FontSpec.PLAIN, 1);

    protected final Screen lastScreen;
    private final List<FontSpec> sampleFontChain;
    private final ALFont sampleFont;
    private final ALFont terminalFont = new ALFont(TERMINAL_FONT);
    private final Font sampleGuiFont;
    private final Font terminalGuiFont;
    private final List<TextBlock> blocks = new ArrayList<>();
    private int contentWidth;
    private int contentHeight;

    /**
     * 使用当前全局配置字体链创建文字渲染测试界面。
     *
     * @param parent 返回时的上一级界面
     */
    public FontTestScreen(final Screen parent) {
        this(parent, AnvilLibFont.getSelectedFontSpecs());
    }

    /**
     * 使用指定字体回退链创建文字渲染测试界面。
     *
     * @param parent          返回时的上一级界面
     * @param sampleFontChain 用于预览的字体回退链；为空时回退至当前全局配置
     */
    public FontTestScreen(final Screen parent, final List<FontSpec> sampleFontChain) {
        super(Component.literal("Font Test"));
        this.lastScreen = parent;
        this.sampleFontChain = sampleFontChain.isEmpty() ? AnvilLibFont.getSelectedFontSpecs() : List.copyOf(sampleFontChain);
        this.sampleFont = new ALFont(this.sampleFontChain.getFirst());
        this.sampleGuiFont = SdfGuiFont.create(() -> this.sampleFontChain);
        this.terminalGuiFont = SdfGuiFont.create(() -> List.of(TERMINAL_FONT));
    }

    private static Component starshipPrompt(String branch, String status) {
        return Component.empty()
            .append(Component.literal("AnvilLib").withColor(0x38D4C9))
            .append(" on ")
            .append(Component.literal(" " + branch).withColor(0xC79BF5))
            .append(" ")
            .append(Component.literal(status).withColor(0xFF6475))
            .append(" via ")
            .append(Component.literal("🅶 v9.7.1").withColor(0x36F5E5))
            .append(" via ")
            .append(Component.literal("☕").withColor(0xD1B8AC))
            .append(" ")
            .append(Component.literal("v25.0.2").withColor(0xC36C66));
    }

    private static Component command(String text) {
        return Component.empty()
            .append(Component.literal("❯ ").withColor(0xFF6475))
            .append(Component.literal(text).withColor(0xFFDF00));
    }

    @Override
    protected void init() {
        this.blocks.clear();
        this.contentWidth = 0;
        this.contentHeight = 0;
        int y = 0;
        for (int i = 0; i < HEADING_SCALES.length; i++) {
            float scale = HEADING_SCALES[i];
            int labelY = y + Math.round(this.font.lineHeight * (scale - 1) / 2);
            this.addBlock(this.terminalGuiFont, List.of("H" + (i + 1)), 0, labelY, 1f, 0xFFB3BDCE);
            y = this.addBlock(this.sampleGuiFont, WINDOWS, 16, y, scale, 0xFFFFFFFF) + 7;
        }
        y = this.addBlock(this.sampleGuiFont, List.of("家是本"), 0, y + 18, HEADING_SCALES[0], 0xFFFFFFFF);
        y = this.addBlock(this.sampleGuiFont, ARTICLE, 0, y + 6, 1f, 0xFFFFFFFF);
        this.addBlock(this.sampleGuiFont, WINDOWS_INSIDER, 0, y + 12, 1.25f, 0xFFFFFFFF);
        this.addStyledBlock(this.terminalGuiFont, POWERSHELL, this.contentWidth + COLUMN_GAP, 0, 1.25f, 0xFFFFFFFF);
        this.addBlock(this.sampleGuiFont, LYRICS, this.contentWidth + COLUMN_GAP, 0, 1f, 0xFFFFFFFF);
    }

    private int addBlock(Font font, List<String> lines, int x, int y, float scale, int color) {
        return this.addStyledBlock(font, lines.stream().<Component>map(Component::literal).toList(), x, y, scale, color);
    }

    private int addStyledBlock(Font font, List<Component> lines, int x, int y, float scale, int color) {
        float width = 0;
        for (Component line : lines) {
            width = Math.max(width, font.width(line));
        }
        int step = this.font.lineHeight + 2;
        int bottom = y + Math.round(lines.size() * step * scale);
        this.contentWidth = Math.max(this.contentWidth, x + (int) Math.ceil(width * scale));
        this.contentHeight = Math.max(this.contentHeight, bottom);
        this.blocks.add(new TextBlock(font, lines, x, y, scale, step, color));
        return bottom;
    }

    public void logLayout() {
        LOGGER.info("{}", this.sampleFont.debugLayout(WINDOWS.getFirst()));
        LOGGER.info("{}", this.terminalFont.debugLayout(POWERSHELL.getFirst().getString()));
        LOGGER.info("{}", this.sampleFont.debugLayout(LYRICS.getLast()));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_F8) {
            this.logLayout();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.fill(0, 0, this.width, this.height, 0x99000000);
        graphics.flush();
        float fit = Math.min(
            1f,
            Math.min((this.width - 24f) / this.contentWidth, (this.height - 24f) / this.contentHeight)
        );
        PoseStack pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(
                Math.round((this.width - this.contentWidth * fit) / 2),
                Math.round((this.height - this.contentHeight * fit) / 2),
                0
            );
            pose.scale(fit, fit, 1f);
            for (TextBlock block : this.blocks) block.draw(graphics);
        } finally {
            pose.popPose();
        }
    }

    private record TextBlock(Font font, List<Component> lines, int x, int y, float scale, int step, int color) {
        void draw(GuiGraphics graphics) {
            PoseStack pose = graphics.pose();
            pose.pushPose();
            try {
                pose.translate(this.x, this.y, 0);
                pose.scale(this.scale, this.scale, 1f);
                for (int i = 0; i < this.lines.size(); i++) {
                    graphics.drawString(this.font, this.lines.get(i), 0, i * this.step, this.color, false);
                }
            } finally {
                pose.popPose();
            }
        }
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(this.lastScreen);
    }
}
