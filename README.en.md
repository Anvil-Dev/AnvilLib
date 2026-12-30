# AnvilLib [中文](README.md) | **English**

[![Minecraft](https://img.shields.io/badge/Minecraft-26.4-green.svg)](https://minecraft.net/)
[![Maven Central](https://img.shields.io/maven-central/v/dev.anvilcraft.lib/anvillib-neoforge-26.4)](https://central.sonatype.com/search?q=anvillib)
[![NeoForge](https://img.shields.io/badge/NeoForge-26.4.x-orange.svg)](https://neoforged.net/)
[![License](https://img.shields.io/badge/License-MIT%20License-blue.svg)](https://opensource.org/licenses/MIT)

**AnvilLib** is a NeoForge mod library developed by [Anvil Dev](https://github.com/Anvil-Dev), providing Minecraft mod developers with a
series of practical tools and frameworks.

## Features

AnvilLib adopts a modular design and includes the following functional modules:

| Module                    | Description                                       |
|---------------------------|---------------------------------------------------|
| **Config**                | Annotation-based configuration system             |
| **Codec**                 | Data codecs and network serialization helpers     |
| **Collision**             | AABB/triangle collision tests |
| **Cube**                  | Slanted model outlines and precise picking |
| **Explosion**             | Layered spherical explosions and melting |
| **Font**                  | Custom fonts and SDF text |
| **UI**                    | Flexible widgets rendered from nine-slice sprites |
| **Rendering**             | Rendering, bloom, compute and SDF utilities |
| **RPC**                   | Bidirectional remote calls and synchronous waiting |
| **Space Select**          | Spatial selection management |
| **Sync**                  | Field, lazy delta and configuration synchronization |
| **Integration**           | Mod compatibility integration framework           |
| **Math**                  | Serializable math expression parsing and writing   |
| **Network**               | Networking API with automatic packet registration |
| **Recipe**                | In-world recipe system                            |
| **Moveable Entity Block** | Support for block entities movable by pistons     |
| **Registrum**             | Simplified registration system                    |
| **Wheel**                 | Radial wheel menu client API                      |
| **Main**                  | Aggregated module that bundles all submodules     |

## Module Introduction

### Config Module

Provides an annotation-based configuration management system to simplify the definition and management of mod configurations.

**Key Features:**

- Define configuration classes using `@Config` annotation
- Add configuration comments with `@Comment`
- Define numerical ranges with `@BoundedDiscrete`
- Create nested configurations with `@CollapsibleObject`
- Automatically generate client configuration GUI

**Usage Example:**

```java

@Config(name = "my_mod", type = ModConfig.Type.LOCAL)
public class MyModConfig {
    @Comment("Enable debug mode")
    public boolean debugMode = false;

    @Comment("Maximum count")
    @BoundedDiscrete(min = 1, max = 100)
    public int maxCount = 10;
}

// Register configuration
MyModConfig config = ConfigManager.register("my_mod", MyModConfig::new);
```

**Sidebar configuration screen (26.3+):**

Add `screenStyle = ConfigScreenStyle.SIDEBAR` to `@Config` and register the
configuration with `ConfigManager.register` as usual. First-level
`@CollapsibleObject` groups become sidebar tabs, root values appear under
“General”, and deeper groups open in a modal with back navigation.
The `group` annotation parameter specifies the configuration directory.
Enum values use dropdown menus with arrow-key selection, Enter to confirm, and Esc to cancel.

Each file can independently select `DEFAULT` or `SIDEBAR`. NeoForge's file
selector remains the entry point; the sidebar screen also has a file dropdown
when multiple files opt in. Tab switches and modal navigation retain edits.
Switching files, pressing Done, or pressing Esc on the main editor saves the
current file. Undo and reset affect the current page's direct entries; saving
clears that file's undo history. NeoForge's server configuration editing
restrictions continue to apply.

### Codec Module

Provides practical helpers around Mojang `Codec` and `StreamCodec` to reduce boilerplate in
packet payloads, registry object serialization, and data-driven systems.

**Key Features:**

- Common game-domain codecs: `Item` / `Block` / `BlockState` / `EntityType` / `Vec3` / `Vec3i`
- `Codec` <-> `StreamCodec` bridges (registry-aware, NBT intermediate form)
- Native JSON and network codecs for `ContextIntProvider` / `ContextFloatProvider`, including nested and custom provider types
- High-arity `composite(...)` overloads (`Function7` through `Function16`)

**Usage Example:**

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

### Cube Module

Provides slanted model outlines and precise crosshair picking, including parent models, reversed outline shells, weighted variants, multipart models, resource reloads and dynamic block entity parts.
Enable a namespace with `CubeSelection.enableNamespace("your_mod")`; `registerTargetExclusion` registers, replaces or removes runtime exclusions by ID without discarding the model cache.
Shared geometry, BVH raycasts and background outline work have bounded memory and work budgets. The 26.4 port uses `CuboidModelElement`, `BlockStateModel` and extracted outline render states.

### RPC Module

Provides `@RemoteCallable` registration, bidirectional calls, asynchronous results and synchronous waiting through `RPC.invokeSync` / `invokeSyncByName`.
Synchronous calls support 0–16 arguments, results, exceptions, timeouts and disconnect propagation. Run them on virtual threads while keeping the game thread available to process network responses.

### Integration Module

Provides a framework for mod integrations, supporting automatic loading of integration code based on the presence of other mods.

**Key Features:**

- Declare integration classes with `@Integration` annotation
- Support for version range matching
- Support for different runtime environments (CLIENT / DEDICATED_SERVER / DATA)

**Usage Example:**

```java

@Integration(value = "jei", version = "[19.0,)")
public class JEIIntegration {
    public void init() {
        // JEI integration logic
    }
}
```

### Math Module

Provides a **serializable mathematical expression system**: an expression is an ordinary object tree that can be read from and written to JSON objects, or rendered as a human-readable flat string.

**Key Features:**

- Flat syntax: `x*2`, `2x` (implicit multiplication), `x^2`, `$(name)` to look up by name, `$(name...)` to take a whole varargs list, `x -> $(x)*2` for anonymous functions; the multiplication sign may be written `*`, `×` or `·`
- Reverse writing: an expression tree can be written back out as flat text. Before writing, the result is verified to parse and write back to exactly the same text; if that fails it falls back to the object form, so text that cannot be read back is never emitted
- Two registries: function types (`function_type`) and datapack functions (`function`, registerable from a datapack or JSON) are both open to downstream extension
- Built-in functions: the four basic operations, `pow`, `abs`, `floor`, `ceil`, `round`, `sqrt`, `min`, `max`, `foreach`
- Custom functions support varargs (`"x..."`, with Java varargs semantics and a lower bound of 0), and may appear anywhere in the parameter list
- Three inline encodings: a number, flat text, or an object, chosen automatically by `IExpression.CODEC`

**Usage Example:**

```java
// Parse a snippet of flat text and evaluate it (functions is the lookup entry point of the function registry)
IExpression expression = IExpression.of(functions, "2x+1");
double value = expression.evaluate(3);   // 7.0

// Serialization: IExpression.CODEC picks between flat text and the object form automatically,
// falling back to the object form when the text cannot be written back
JsonElement json = IExpression.CODEC
    .encodeStart(RegistryOps.create(JsonOps.INSTANCE, registryAccess), expression)
    .getOrThrow();

// A custom function with varargs: "x..." means the same as Java varargs, has a lower bound of 0, and may appear anywhere
CustomFunction smallest = CustomFunction.of(
    List.of("x..."),
    LibBuiltInFunctions.MIN.call(IExpression.ref("x..."))
);
```

> See the Math chapter of [anvil-lib-docs](https://github.com/Anvil-Dev/anvil-lib-docs) for the full syntax and usage.

### Network Module

Provides a NeoForge networking abstraction with package-based packet auto-registration.

**Key Features:**

- Define packet direction using `IClientboundPacket` / `IServerboundPacket` / `IInsensitiveBiPacket`
- Automatically register packet classes in a package via `NetworkRegistrar.register(...)`
- Supports `PLAY`, `CONFIGURATION`, and `COMMON` protocols

**Usage Example:**

```java

@SubscribeEvent
public static void onRegisterPayload(RegisterPayloadHandlersEvent event) {
    PayloadRegistrar registrar = event.registrar("1");
    NetworkRegistrar.register(registrar, "my_mod");
}
```

### Recipe Module

Shares block-constraint checks per trigger to prune impossible recipes; full matching still checks properties, NBT and all predicates.
Failed matches roll back only their own predicate snapshots, and resource slots synchronize only the required changes.


Provides an in-world recipe system, allowing recipes to be executed in the world (rather than in crafting tables).

**Key Features:**

- Supports custom recipe triggers (Trigger)
- Supports recipe predicates (Predicate) for conditional checks
- Supports multiple recipe outcomes (Outcome)
- Built-in priority system
- Full datapack support

**Recipe Components:**

- **Trigger**: Conditions to trigger the recipe (e.g., item dropping, explosions)
- **Predicate**: Recipe matching conditions
- **Outcome**: Recipe execution results (e.g., spawning items, setting blocks)

### Moveable Entity Block Module

Allows blocks with block entities to be pushed by pistons while preserving their data.

**Usage Example:**

```java
public class MyBlock extends Block implements IMoveableEntityBlock {
    @Override
    public CompoundTag clearData(Level level, BlockPos pos) {
        // Return block entity data to preserve
        BlockEntity be = level.getBlockEntity(pos);
        return be != null ? be.saveWithoutMetadata(level.registryAccess()) : new CompoundTag();
    }

    @Override
    public void setData(Level level, BlockPos pos, CompoundTag nbt) {
        // Restore block entity data at new position
        BlockEntity be = level.getBlockEntity(pos);
        if (be != null) {
            be.loadAdditional(nbt, level.registryAccess());
        }
    }
}
```

### Registrum Module

`CreativeTabBuilder.sectionedDisplayItems` supports section banners, text alignment and hover tooltips. Right-click a grouped item to open the 4×4 variant picker.
`CreativeVariantPickerRegistry` folds complete variant groups and can enable vanilla 16-color families through a configuration supplier. Incomplete groups remain visible and the search tab retains all items.


A registration system based on [Registrate](https://github.com/IThundxr/Registrate), simplifying the registration process for items, blocks,
entities, etc.

**Key Features:**

- Chain-style API design
- Automatic language file generation
- Automatic datapack generation
- Support for various builders

**Usage Example:**

```java
public static final Registrum REGISTRUM = Registrum.create("my_mod");

public static final RegistryEntry<Item> MY_ITEM = REGISTRUM
    .item("my_item", Item::new)
    .properties(p -> p.stacksTo(16))
    .register();
```

### Wheel Module

Provides a client-side radial menu API for quick action selection.

**Key Features:**

- Two open modes: `TAP` and `HOLD` (trigger on release)
- Built-in pagination (`slotsPerPage`, default `8`)
- Optional submenu support for TAP mode
- Entry renderer + callback model via `WheelMenuBuilder`

**Usage Example:**

```java
WheelMenuModel model = WheelMenuBuilder.create()
    .slotsPerPage(8)
    .action("heal", Component.literal("Heal"), iconRenderer, ctx -> {})
    .build();

WheelScreenController controller = new WheelScreenController();
controller.openTap(model);
// HOLD mode: call on key press/release edges
controller.onHoldKeyPressed(model);
controller.onHoldKeyReleased();
```

### UI Module

Provides flexible widgets rendered from nine-slice sprites: theme, style, shadow and
interaction variant combine freely, sizes can follow the label, and flyouts can carry a pointer
on any edge.

**Key Features:**

- Theme (light/dark), style (three-dimensional/flat), shadow (none/1px/2px) and variant (normal/highlighted/pressed) combine freely
- `flexSize` derives the widget size from the label and the sprite padding
- `basedOnMouse` picks the variant from hover and press state; set `ButtonType.CLICK`, `ButtonType.MOMENTARY` or `ButtonType.TOGGLE` explicitly
- `FlyoutRenderer` draws a pointer on any edge, positioned by a percentage
- Sprites live under `textures/gui` in the `anvillib_ui` namespace

**Usage Example:**

```java
ButtonRenderer button = new ButtonRenderer();
button.shaded1px().buttonType(ButtonType.MOMENTARY).basedOnMouse();

try (ButtonRenderer.Scope scope = button.open()) {
    scope.graphics(graphics).font(font).pos(x, y).mousePos(mouseX, mouseY)
        .literal("Confirm").flexSize(3);
    scope.render();
}
// Record the press origin on press and clear it on release, both before the next render().
// Calling onPress and onRelease back to back after rendering makes basedOnMouse toggle only
// between normal and highlighted, so the pressed state is never drawn.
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

### Main Module

`anvillib-neoforge-26.4` is the aggregate artifact. It bundles and re-exports:

- `config`
- `integration`
- `math`
- `network`
- `recipe`
- `moveable-entity-block`
- `registrum`
- `wheel`

`anvillib-test-neoforge-26.4` is a development/testing module and is not part of the aggregate runtime artifact.

### Capturing frames with RenderDoc

```sh
./gradlew :anvillib-test-neoforge-26.4:runClientRenderDoc
```

Use `runClientRenderDocIrisWorkaround` for the Iris variant. Windows uses the bundled `libs/renderdoc.dll` by default. On Linux, install RenderDoc so the dynamic linker can find `librenderdoc.so`. For Vulkan capture, also register the RenderDoc Vulkan capture layer (available in the RenderDoc UI).

To select a custom library, pass `-Prenderdoc.library.path=/absolute/path/to/library`. On Linux, the path cannot contain whitespace or colons, and the registered Vulkan capture layer should point to the same library.

In a Linux Wayland session, use `runClientRenderDocXWayland` (`ClientRenderDocXWayland` in the IDE) if your RenderDoc build cannot capture native Wayland. This run requires XWayland with `DISPLAY` set and only changes the game's SDL window backend. Window scaling is handled by the compositor and XWayland; the game UI still uses Minecraft's GUI Scale setting.

## Dependency Integration

### Gradle (Groovy DSL)

```groovy
repositories {
    mavenCentral() // This project is already uploaded to Maven Central
}

dependencies {
    // Full library
    implementation "dev.anvilcraft.lib:anvillib-neoforge-26.4:2.0.0"

    // Or import individual modules as needed
    implementation "dev.anvilcraft.lib:anvillib-config-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-codec-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-integration-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-math-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-network-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-recipe-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-moveable-entity-block-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-registrum-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-wheel-neoforge-26.4:2.0.0"
    implementation "dev.anvilcraft.lib:anvillib-ui-neoforge-26.4:2.0.0"
}
```

### Gradle (Kotlin DSL)

```kotlin
repositories {
    mavenCentral() // This project is already uploaded to Maven Central
}

dependencies {
    implementation("dev.anvilcraft.lib:anvillib-neoforge-26.4:2.0.0")

    // Optional single-module example
    implementation("dev.anvilcraft.lib:anvillib-codec-neoforge-26.4:2.0.0")
    implementation("dev.anvilcraft.lib:anvillib-math-neoforge-26.4:2.0.0")
    implementation("dev.anvilcraft.lib:anvillib-network-neoforge-26.4:2.0.0")
    implementation("dev.anvilcraft.lib:anvillib-wheel-neoforge-26.4:2.0.0")
    implementation("dev.anvilcraft.lib:anvillib-ui-neoforge-26.4:2.0.0")
}
```

> Keep the dependency version aligned with release tags (current project property is `mod_version=2.0.0`).

## Building the Project

```bash
# Clone repository
git clone https://github.com/Anvil-Dev/AnvilLib.git
cd AnvilLib

# Build on macOS / Linux
./gradlew build

# Build on Windows (PowerShell / CMD)
gradlew.bat build
```

## Requirements

- Java 25+
- Minecraft 26.4
- NeoForge 26.4.x

## License

This project is licensed under the [MIT License](https://www.opensource.org/licenses/MIT).

Part of the Registrum module code is based on [Registrate](https://github.com/tterrag1098/Registrate) and follows the Mozilla Public License
2.0.

## Author

- **Gugle** - Main developer

## Links

- [GitHub Repository](https://github.com/Anvil-Dev/AnvilLib)
- [Issue Tracking](https://github.com/Anvil-Dev/AnvilLib/issues)
