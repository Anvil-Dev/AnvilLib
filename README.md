# AnvilLib **中文** | [English](README.en.md)

[![Minecraft](https://img.shields.io/badge/Minecraft-26.4-green.svg)](https://minecraft.net/)
[![Maven Central](https://img.shields.io/maven-central/v/dev.anvilcraft.lib/anvillib-neoforge-26.4)](https://central.sonatype.com/search?q=anvillib)
[![NeoForge](https://img.shields.io/badge/NeoForge-26.4.x-orange.svg)](https://neoforged.net/)
[![License](https://img.shields.io/badge/License-MIT%20License-blue.svg)](https://opensource.org/licenses/MIT)

**AnvilLib** 是一个由 [Anvil Dev](https://github.com/Anvil-Dev) 开发的 NeoForge 模组库，为 Minecraft 模组开发者提供一系列实用的工具和框架。

## 特性

AnvilLib 采用模块化设计，包含以下功能模块：

| 模块                        | 说明             |
|---------------------------|----------------|
| **Config**                | 基于注解的配置系统      |
| **Codec**                 | 数据编解码与网络序列化工具  |
| **Collision**             | AABB 与三角形碰撞检测 |
| **Cube**                  | 模型斜棱线高亮与精确拾取 |
| **Explosion**             | 分层球形爆炸与熔化替换 |
| **Font**                  | 自定义字体与 SDF 文本 |
| **Rendering**             | 渲染、Bloom、Compute 与 SDF 工具 |
| **RPC**                   | 双向远程调用与虚拟线程同步等待 |
| **Space Select**          | 空间选区管理 |
| **Sync**                  | 字段、惰性差分与配置同步 |
| **Integration**           | 模组兼容性集成框架      |
| **Math**                  | 可序列化的数学表达式解析与回写       |
| **Network**               | 网络通信与数据包自动注册框架 |
| **Recipe**                | 世界内配方系统        |
| **Moveable Entity Block** | 可被活塞推动的方块实体支持  |
| **Multiblock**            | 动态多方块系统        |
| **Registrum**             | 简化的注册系统        |
| **UI**                    | 基于九宫格切图的柔性控件渲染        |
| **Util**                  | 可共享的工具方法       |
| **Wheel**                 | 轮盘菜单客户端 API    |
| **Main**                  | 聚合模块（包含全部子模块）  |

## 模块介绍

### Config 模块

提供基于注解的配置管理系统，简化模组配置的定义和管理。

**主要特性：**

- 使用 `@Config` 注解定义配置类
- 使用 `@Comment` 添加配置注释
- 使用 `@BoundedDiscrete` 定义数值范围
- 使用 `@CollapsibleObject` 创建嵌套配置
- 自动生成客户端配置界面

**使用示例：**

```java

@Config(name = "my_mod", type = ModConfig.Type.LOCAL)
public class MyModConfig {
    @Comment("启用调试模式")
    public boolean debugMode = false;

    @Comment("最大数量")
    @BoundedDiscrete(min = 1, max = 100)
    public int maxCount = 10;
}

// 注册配置
MyModConfig config = ConfigManager.register("my_mod", MyModConfig::new);
```

**侧栏配置界面（26.3+）：**

在配置类上设置 `@Config(name = "my_mod", screenStyle = ConfigScreenStyle.SIDEBAR)`，
照常调用 `ConfigManager.register` 即可自动启用。
首层 `@CollapsibleObject` 配置组显示在左侧；根层普通项目集中到“常规”，更深的组在弹窗中逐级浏览。
`group` 参数用于配置文件目录，不表示界面选项卡。
枚举配置项使用下拉菜单，支持方向键选择、Enter 确认与 Esc 取消。

同一模组的多个文件可分别选择 `DEFAULT` 或 `SIDEBAR`。
入口保留 NeoForge 文件选择页；新界面右上角可以切换其他启用侧栏的文件。
切换选项卡或返回弹窗会保留修改，切换文件、点击“完成”或在主界面按 Esc 时保存。
撤销与恢复默认值作用于当前页的直接配置项；保存文件后清空撤销历史。
服务端配置遵守 NeoForge 的本地世界、远程服务器和局域网编辑限制。

### Codec 模块

提供围绕 Mojang `Codec` 与 `StreamCodec` 的实用工具，减少网络包、配方数据与注册表对象序列化时的样板代码。

**主要特性：**

- 常用对象编解码：`Item` / `Block` / `BlockState` / `EntityType` / `Vec3` / `Vec3i`
- `Codec` 与 `StreamCodec` 互转（支持注册表上下文 + NBT 中间格式）
- `ContextIntProvider` / `ContextFloatProvider` 的原生 JSON 与网络编码（支持嵌套及扩展类型）
- `composite(...)` 高阶重载（支持 `Function7` 到 `Function16`）

**使用示例：**

```java
public record ExamplePayload(Item item, int count) {
    public static final StreamCodec<RegistryFriendlyByteBuf, ExamplePayload> STREAM_CODEC =
        StreamCodec.composite(
            StreamCodecUtil.ITEM,
            ExamplePayload::item,
            ByteBufCodecs.VAR_INT,
            ExamplePayload::count,
            ExamplePayload::new
        );
}
```

### Cube 模块

提供旋转模型的斜棱线高亮和精确准星拾取，支持父模型、反向描边壳、随机变体、multipart、资源重载和 BER 动态部件。
通过 `CubeSelection.enableNamespace("your_mod")` 启用；`registerTargetExclusion` 可按 ID 注册、替换和注销运行时排除规则，而无需丢弃模型缓存。
几何共享、BVH 射线检测和后台轮廓任务均有数量及内存预算。26.4 使用 `CuboidModelElement`、`BlockStateModel` 和高亮状态提取接口。

Cube 资源配置位于 `assets/<namespace>/anvillib/cube_selection.json`。KubeJS 整合包可使用
`kubejs/assets/example/anvillib/cube_selection.json`，通过 `F3+T` 与模型一起重载：

```json
{
  "namespaces": { "kubejs": "model" },
  "blocks": {
    "kubejs:example": "outline",
    "kubejs:interaction_proxy": "vanilla"
  }
}
```

- `model`：精确模型选取与模型描边；`outline`：原有选取与模型描边；`vanilla`：原有选取与描边。
- 方块规则优先于命名空间规则，未配置项使用 Java API 注册的默认值，默认不启用其他方块。
- 按资源包从低到高逐项合并，同一资源包内按配置资源 ID 的字典序合并，后者覆盖同一键；缺省项保留。
- 配置文件移除后，下次重载恢复下层配置或 Java 默认值。非法字段、模式或资源 ID 会记录配置路径和资源包，整份文件不生效。
- 可以预先配置未安装模组的方块 ID；配置不会注册方块。配置内容仅控制客户端模型选取，不改变服务端碰撞与玩法逻辑。
- `exclude` 的程序排除优先于配置；`registerTargetExclusion` 仍同时排除精确选取与默认描边，不删除模型缓存。
- `registerDynamic` 继续提供动态部件，资源规则不会覆盖 provider；其 `includeStaticModel` 参数仍决定是否合并静态模型。
- `target` 仅返回精确选取目标；`outlineTarget` 同时支持 `model` 与 `outline`，供描边和预览使用；`isEnabled` 表示是否启用模型几何。
- 配置与模型在同一次资源重载完成后发布；不支持的模型或超出既有限额的几何保留原版行为。此配置不增加自定义模型加载器或 BER 的自动解析能力。


### RPC 模块

提供 `@RemoteCallable` 方法注册、双向调用、异步返回值以及 `RPC.invokeSync` / `invokeSyncByName` 同步等待。
同步调用适合在虚拟线程执行，支持 0–16 个参数、返回值、异常、超时和断连传播；等待期间仍需由游戏主线程处理网络响应。

### Integration 模块

提供模组间集成的框架，支持根据其他模组的存在与否自动加载集成代码。

**主要特性：**

- 使用 `@Integration` 注解声明集成类
- 支持版本范围匹配
- 支持不同运行环境（CLIENT / DEDICATED_SERVER / DATA）

**使用示例：**

```java

@Integration(value = "jei", version = "[19.0,)")
public class JEIIntegration {
    public void init() {
        // JEI 集成逻辑
    }
}
```

### Moveable Entity Block 模块

允许带有方块实体的方块被活塞推动，同时保留其数据。

**使用示例：**

```java
public class MyBlock extends Block implements IMoveableEntityBlock {
    @Override
    public CompoundTag clearData(Level level, BlockPos pos) {
        // 返回需要保留的方块实体数据
        BlockEntity be = level.getBlockEntity(pos);
        return be != null ? be.saveWithoutMetadata(level.registryAccess()) : new CompoundTag();
    }

    @Override
    public void setData(Level level, BlockPos pos, CompoundTag nbt) {
        // 在新位置恢复方块实体数据
        BlockEntity be = level.getBlockEntity(pos);
        if (be != null) {
            be.loadAdditional(nbt, level.registryAccess());
        }
    }
}
```

### Multiblock 模块

提供用于创建与管理动态多方块结构的灵活系统——将多个方块组合为一个逻辑单元，并支持在运行时改变形态。

**主要特性：**

- 使用声明式构建器或数据驱动（JSON）定义多方块结构
- 支持动态重配置（在运行时添加/移除构件）
- 与方块实体与自定义渲染的集成
- 提供放置、校验与激活等事件钩子

**使用示例：**

```java
// 数据包初始化时注册定义
public static void bootstrap(BootstrapContext<MultiblockDefinition> ctx) {
    // 从构建器构建一个简单的多方块
    MultiblockDefinition furnaceArray = MultiblockDefinition.seriaBuilder()
        .layer( // 底层
            "###",
            "#0#",
            "###"
        )
        .mapController(Blocks.DISPENSER)
        .map('#', Blocks.STONE)
        .build();
    ctx.register(
        RESOURCE_KEY, // 多方块的资源键
        furnaceArray
    );
}

// 初始化时注册控制器
public static void init() {
    ControllerRecord.register(new SimpleController(
        Blocks.DISPENSER,
        RESOURCE_KEY // 多方块的资源键
    ) {
        @Override
        public void onFormed(Level level, MultiblockState state) {
            // 成形时……
        }

        @Override
        public void onUnformed(Level level, MultiblockState state) {
            // 未成形时……
        }
    });
}
```

### Math 模块

提供**可序列化的数学表达式系统**：表达式是普通对象树，既能按 JSON 对象读写，也能写成一段人类可读的 flat 文本。

**主要特性：**

- flat 语法：`x*2`、`2x`（隐式乘法）、`x^2`、`$(name)` 按名取值、`$(name...)` 取整份变参列表、`x -> $(x)*2` 匿名函数，乘号可写 `*`、`×`、`·`
- 反向回写：表达式树可以写回 flat 文本，写出前会自校验「再解析一次、再写一次文本完全相同」，写不出来时自动退回对象形式，不会写出一段读不回来的文本
- 双注册表：函数类型（`function_type`）与数据包函数（`function`，可用数据包/JSON 注册）都开放给下游扩展
- 内建函数：四则运算、`pow`、`abs`、`floor`、`ceil`、`round`、`sqrt`、`min`、`max`、`foreach`
- 自定义函数支持变参（`"x..."`，Java 变参语义，下限为 0），且可以不在末位
- 三种内联编码形式：数字、flat 文本、对象，由 `IExpression.CODEC` 自动选择

**使用示例：**

```java
// 解析一段 flat 文本并求值（functions 是函数注册表的查询入口）
IExpression expression = IExpression.of(functions, "2x+1");
double value = expression.evaluate(3);   // 7.0

// 序列化：IExpression.CODEC 会自动在 flat 文本与对象两种形式之间选择，
// 写不出 flat 文本时退回对象形式，不会写出一段读不回来的文本
JsonElement json = IExpression.CODEC
    .encodeStart(RegistryOps.create(JsonOps.INSTANCE, registryAccess), expression)
    .getOrThrow();

// 带变参的自定义函数："x..." 与 Java 变参同义，下限为 0，且可以不在末位
CustomFunction smallest = CustomFunction.of(
    List.of("x..."),
    LibBuiltInFunctions.MIN.call(IExpression.ref("x..."))
);
```

> 完整语法与用法见 [anvil-lib-docs](https://github.com/Anvil-Dev/anvil-lib-docs) 的 Math 章节。

### Network 模块

提供面向 NeoForge 的网络通信抽象，支持按包扫描并自动注册数据包。

**主要特性：**

- 使用 `IClientboundPacket` / `IServerboundPacket` / `IInsensitiveBiPacket` 定义通信方向
- 通过 `NetworkRegistrar.register(...)` 自动注册同一包下的数据包
- 支持 `PLAY` / `CONFIGURATION` / `COMMON` 三种协议通道

**使用示例：**

```java

@SubscribeEvent
public static void onRegisterPayload(RegisterPayloadHandlersEvent event) {
    PayloadRegistrar registrar = event.registrar("1");
    NetworkRegistrar.register(registrar, "my_mod");
}
```

### Recipe 模块

按触发器共享方块约束判定，对不可能匹配的配方提前剪枝；属性、NBT 和完整谓词仍由正式匹配检查。
匹配失败会回滚本轮谓词快照，资源槽位同步仅应用必要差量。


提供世界内配方系统，允许定义在世界中（而非工作台）执行的配方。

**主要特性：**

- 支持自定义配方触发器 (Trigger)
- 支持配方谓词 (Predicate) 进行条件判断
- 支持多种配方结果 (Outcome)
- 内置优先级系统
- 完整的数据包支持

**配方组成：**

- **Trigger**: 触发配方的条件（如物品落地、爆炸等）
- **Predicate**: 配方匹配条件
- **Outcome**: 配方执行结果（如生成物品、设置方块等）

### Registrum 模块

支持 `CreativeTabBuilder.sectionedDisplayItems` 分区横幅、文字对齐与悬停提示，以及右键打开的 4×4 变体选择叠加层。
`CreativeVariantPickerRegistry` 可折叠完整变体组并按配置启用原版 16 色物品族；不完整组保持可见，搜索栏仍保留完整内容。


基于 [Registrate](https://github.com/IThundxr/Registrate) 的注册系统，简化物品、方块、实体等的注册流程。

**主要特性：**

- 链式 API 设计
- 自动生成语言文件
- 自动生成数据包
- 支持各类 Builder

**使用示例：**

```java
public static final Registrum REGISTRUM = Registrum.create("my_mod");

public static final RegistryEntry<Item> MY_ITEM = REGISTRUM
    .item("my_item", Item::new)
    .properties(p -> p.stacksTo(16))
    .register();
```

### Util 模块

`util` 模块包含一组小巧且经过良好测试的实用工具，这些工具在不同模组间通用，旨在减少样板代码并提供可靠的原语。

**主要特性：**

- 集合与迭代辅助（空安全操作、带索引的转换）
- NBT 与 Tag 工具（安全读写、迁移助手）
- 常用数学与几何助手（向量工具、角度/数学工具）
- 物品 / 仓位辅助（常见的物品搬运、合并逻辑）

**使用示例：**

```java
// 示例：安全地进行类型转换
public AClass(Level level, BlockPos pos) {
    this(Util.castSafely(level.getBlockEntity(pos), ChestBlockEntity.class).orElse(null));
}

// 示例：使用 ShapeUtil 构造体素形状
VoxelShape shape = ShapeUtil.merge(
    new AABB(0, 0, 0, 10, 10, 10),
    new AABB(1, 10, 1, 9, 16, 9)
);
```

### Wheel 模块

提供轮盘菜单的客户端 API，用于快速选择并触发操作。

**主要特性：**

- 两种打开方式：`TAP` 与 `HOLD`（松开触发）
- 内置分页（`slotsPerPage`，默认 `8`）
- `TAP` 模式支持子菜单
- 通过 `WheelMenuBuilder` 定义条目渲染与回调

**使用示例：**

```java
WheelMenuModel model = WheelMenuBuilder.create()
    .slotsPerPage(8)
    .action(
        "heal", Component.literal("Heal"), iconRenderer, ctx -> {
        }
    )
    .build();

WheelScreenController controller = new WheelScreenController();
controller.openTap(model);
// HOLD 模式：按键按下/松开边沿分别调用
controller.onHoldKeyPressed(model);
controller.onHoldKeyReleased();
```

### UI 模块

提供基于九宫格切图的柔性控件渲染器：主题、风格、阴影与交互变体四维组合，
控件尺寸可随文本自适应，浮窗还能在任意一边绘制指针。

**主要特性：**

- 主题（浅色/深色）、风格（立体/扁平）、阴影（无/1px/2px）与变体（常态/高亮/按压）自由组合
- `flexSize` 依据文本尺寸与切图内边距自动计算控件大小
- `basedOnMouse` 按悬停与按压状态自动切换变体，需显式设置 `ButtonType.CLICK`、`ButtonType.MOMENTARY` 或 `ButtonType.TOGGLE`
- `FlyoutRenderer` 在控件任意一边贴指针，位置按百分比取值
- 贴图位于 `anvillib_ui` 命名空间的 `textures/gui` 下

**使用示例：**

```java
ButtonRenderer button = new ButtonRenderer();
button.shaded1px().buttonType(ButtonType.MOMENTARY).basedOnMouse();

try (ButtonRenderer.Scope scope = button.open()) {
    scope.graphics(graphics).font(font).pos(x, y).mousePos(mouseX, mouseY)
        .literal("确定").flexSize(3);
    scope.render();
}
// 按压起点要在按下时记录、松开时清空，且这两次调用都要发生在下一次 render() 之前。
// 若在渲染后紧挨着调用 onPress 与 onRelease，basedOnMouse 只会在常态与高亮态之间切换，
// 永远画不出按压态。
@Override
public boolean mouseClicked(double mouseX, double mouseY, int button) {
    this.button.onPress((int) mouseX, (int) mouseY);
    return super.mouseClicked(mouseX, mouseY, button);
}

@Override
public boolean mouseReleased(double mouseX, double mouseY, int button) {
    this.button.onRelease();
    return super.mouseReleased(mouseX, mouseY, button);
}
```

### Main 模块

`anvillib-neoforge-26.4` 为聚合发行模块，默认打包并重导出以下子模块：

- `config`
- `codec`
- `integration`
- `math`
- `network`
- `recipe`
- `moveable-entity-block`
- `multiblock`
- `registrum`
- `util`
- `wheel`

`anvillib-test-neoforge-26.4` 为开发/测试模块，不包含在聚合运行时产物中。

### 使用 RenderDoc 抓帧

```sh
./gradlew :anvillib-test-neoforge-26.4:runClientRenderDoc
```

使用 Iris 兼容配置时，将任务名换成 `runClientRenderDocIrisWorkaround`。Windows 默认使用仓库中的 `libs/renderdoc.dll`。Linux 需要安装 RenderDoc，让系统动态加载器能找到 `librenderdoc.so`；抓取 Vulkan 时还需要注册 RenderDoc 的 Vulkan 捕获层（可在 RenderDoc 界面操作）。

自定义库可通过 `-Prenderdoc.library.path=/绝对路径/原生库` 指定。Linux 下这个路径不能包含空白或冒号；抓取 Vulkan 时，已注册的捕获层也应指向同一份库。

在 Linux 的 Wayland 会话里，如果 RenderDoc 不支持原生 Wayland 抓帧，改用 `runClientRenderDocXWayland`（IDE 中为 `ClientRenderDocXWayland`）。这个启动项需要可用的 XWayland（`DISPLAY` 已设置），只切换本次游戏的 SDL 窗口后端。窗口缩放由合成器和 XWayland 决定，游戏 UI 仍使用 Minecraft 的 GUI 缩放设置。

## 依赖引入

### Gradle (Groovy DSL)

```groovy
repositories {
    mavenCentral() // 本项目已经上传至 Maven Central
}

dependencies {
    // 完整库
    implementation "dev.anvilcraft.lib:anvillib-neoforge-26.4:2.0.0"

    // 或按需引入单独模块
    implementation "dev.anvilcraft.lib:anvillib-config-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-codec-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-integration-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-math-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-moveable-entity-block-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-multiblock-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-network-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-recipe-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-registrum-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-ui-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-util-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-wheel-neoforge-26.4:2.0.0"
}
```

### Gradle (Kotlin DSL)

```kotlin
repositories {
    mavenCentral() // 本项目已经上传至 Maven Central
}

dependencies {
    implementation("dev.anvilcraft.lib:anvillib-neoforge-26.4:2.0.0")

    // 按需引入示例
    implementation("dev.anvilcraft.lib:anvillib-config-neoforge-26.4:2.0.0")
    implementation("dev.anvilcraft.lib:anvillib-codec-neoforge-26.4:2.0.0")
    implementation("dev.anvilcraft.lib:anvillib-integration-neoforge-26.4:2.0.0")
    implementation("dev.anvilcraft.lib:anvillib-math-neoforge-26.4:2.0.0")
    implementation("dev.anvilcraft.lib:anvillib-moveable-entity-block-neoforge-26.4:2.0.0")
    implementation("dev.anvilcraft.lib:anvillib-multiblock-neoforge-26.4:2.0.0")
    implementation("dev.anvilcraft.lib:anvillib-network-neoforge-26.4:2.0.0")
    implementation("dev.anvilcraft.lib:anvillib-recipe-neoforge-26.4:2.0.0")
    implementation("dev.anvilcraft.lib:anvillib-registrum-neoforge-26.4:2.0.0")
    implementation("dev.anvilcraft.lib:anvillib-ui-neoforge-26.4:2.0.0")
    implementation("dev.anvilcraft.lib:anvillib-util-neoforge-26.4:2.0.0")
    implementation("dev.anvilcraft.lib:anvillib-wheel-neoforge-26.4:2.0.0")
}
```

> 版本号建议与项目发布版本保持一致（当前工程配置为 `mod_version=2.0.0`）。

## 构建项目

```bash
# 克隆仓库
git clone https://github.com/Anvil-Dev/AnvilLib.git
cd AnvilLib

# macOS / Linux 构建
./gradlew build

# Windows PowerShell / CMD 构建
gradlew.bat build
```

## 环境要求

- Java 25+
- Minecraft 26.4
- NeoForge 26.4.x

## 许可证

本项目采用 [MIT License](https://www.opensource.org/licenses/MIT) 许可证。

Registrum 模块部分代码基于 [Registrate](https://github.com/tterrag1098/Registrate)，遵循 Mozilla Public License 2.0。

## 作者

- **Gugle** - 主要开发者

## 相关链接

- [GitHub 仓库](https://github.com/Anvil-Dev/AnvilLib)
- [问题反馈](https://github.com/Anvil-Dev/AnvilLib/issues)
