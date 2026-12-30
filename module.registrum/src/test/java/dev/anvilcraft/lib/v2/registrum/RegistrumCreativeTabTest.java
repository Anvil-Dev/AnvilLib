package dev.anvilcraft.lib.v2.registrum;

import dev.anvilcraft.lib.v2.registrum.builders.AbstractCreativeTabBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.AbstractItemBuilder;
import dev.anvilcraft.lib.v2.registrum.builders.Builder;
import dev.anvilcraft.lib.v2.registrum.builders.BuilderCallback;
import dev.anvilcraft.lib.v2.registrum.builders.ItemBuilder;
import dev.anvilcraft.lib.v2.registrum.providers.DataGenContext;
import dev.anvilcraft.lib.v2.registrum.providers.GeneratorType;
import dev.anvilcraft.lib.v2.registrum.providers.ProviderType;
import dev.anvilcraft.lib.v2.registrum.providers.RegistrumLangProvider;
import dev.anvilcraft.lib.v2.registrum.util.entry.RegistryEntry;
import dev.anvilcraft.lib.v2.util.nullness.NonNullBiConsumer;
import dev.anvilcraft.lib.v2.util.nullness.NonNullFunction;
import dev.anvilcraft.lib.v2.util.nullness.NonNullSupplier;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.PackOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegistrumCreativeTabTest {
    private static final class TestRegistrum extends AbstractRegistrum<TestRegistrum> {
        private TestRegistrum(String modid) {
            super(modid);
        }
    }

    private static final BuilderCallback NOOP_CALLBACK = new BuilderCallback() {
        @Override
        public <R, T extends R> RegistryEntry<R, T> accept(
            String name,
            ResourceKey<? extends Registry<R>> type,
            Builder<R, T, ?, ?> builder,
            NonNullSupplier<? extends T> creator,
            NonNullFunction<DeferredHolder<R, T>, ? extends RegistryEntry<R, T>> entryFactory
        ) {
            throw new UnsupportedOperationException("Not used in pure unit test");
        }
    };

    private static final class TestCreativeTabBuilder
        extends AbstractCreativeTabBuilder<TestRegistrum, TestCreativeTabBuilder> {
        private TestCreativeTabBuilder(TestRegistrum owner, String name) {
            super(owner, owner, name, NOOP_CALLBACK);
        }

        @Override
        public <D> TestCreativeTabBuilder setData(
            GeneratorType<? extends D> type,
            NonNullBiConsumer<DataGenContext<CreativeModeTab, CreativeModeTab>, D> cons
        ) {
            DataGenContext<CreativeModeTab, CreativeModeTab> ctx = new DataGenContext<>(
                this::createEntry,
                this.getName(),
                this.getResourceKey().identifier()
            );
            this.getOwner().setDataGenerator(this, type, prov -> cons.accept(ctx, prov));
            return this;
        }

        @Override
        public CreativeModeTab getEntry() {
            return this.createEntry();
        }
    }

    @Test
    void defaultCreativeTabNullDisablesAutoTabWhileGetterFallsBackToSearch() throws Exception {
        TestRegistrum registrum = new TestRegistrum("testmod");
        ResourceKey<CreativeModeTab> customTab = ResourceKey.create(
            Registries.CREATIVE_MODE_TAB,
            Identifier.fromNamespaceAndPath("testmod", "custom")
        );

        registrum.defaultCreativeTab(customTab);
        assertEquals(customTab, registrum.getDefaultCreativeModeTab());

        ItemBuilder<Item, TestRegistrum> withDefault = registrum.item("with_default", Item::new);
        assertTrue(creativeModeTabs(withDefault).containsKey(customTab));

        registrum.defaultCreativeTab((ResourceKey<CreativeModeTab>) null);
        assertEquals(CreativeModeTabs.SEARCH, registrum.getDefaultCreativeModeTab());

        ItemBuilder<Item, TestRegistrum> withoutDefault = registrum.item("without_default", Item::new);
        assertTrue(
            creativeModeTabs(withoutDefault).isEmpty(),
            "defaultCreativeTab(null) must not automatically add items to CreativeModeTabs.SEARCH"
        );
    }

    @Test
    void creativeTabTitleStringOverridesDefaultLangGenerator(@TempDir Path tempDir) throws Exception {
        TestRegistrum registrum = new TestRegistrum("testmod");
        enableDatagen(registrum);
        TestCreativeTabBuilder builder = new TestCreativeTabBuilder(registrum, "my_tools")
            .defaultTitle()
            .title("My Custom Tools");

        CreativeModeTab tab = builder.getEntry();
        assertEquals(Component.translatable("itemGroup.testmod.my_tools"), tab.getDisplayName());

        Map<String, String> generated = new HashMap<>();
        RegistrumLangProvider fakeProvider = new RegistrumLangProvider(registrum, new PackOutput(tempDir)) {
            @Override
            public void add(String key, String value) {
                if (generated.containsKey(key)) {
                    throw new IllegalStateException("Duplicate translation key: " + key);
                }
                generated.put(key, value);
            }
        };

        registrum.genData(ProviderType.LANG, fakeProvider);

        assertEquals(Map.of("itemGroup.testmod.my_tools", "My Custom Tools"), generated);
    }

    @Test
    void registerEventListenersRegistersLateCreativeTabListenerAtLowestPriority() {
        TestRegistrum registrum = new TestRegistrum("testmod");
        List<EventPriority> buildTabPriorities = new ArrayList<>();

        IEventBus bus = (IEventBus) Proxy.newProxyInstance(
            IEventBus.class.getClassLoader(),
            new Class<?>[]{IEventBus.class},
            (_, method, args) -> {
                if ("addListener".equals(method.getName()) && args != null) {
                    if (args.length == 1) {
                        buildTabPriorities.add(EventPriority.NORMAL);
                    } else if (args.length >= 2 && args[0] instanceof EventPriority priority) {
                        if (args.length == 2 || (args.length >= 3 && args[2] == BuildCreativeModeTabContentsEvent.class)) {
                            buildTabPriorities.add(priority);
                        }
                    }
                }
                return null;
            }
        );

        registrum.registerEventListeners(bus);

        assertTrue(buildTabPriorities.contains(EventPriority.NORMAL));
        assertTrue(buildTabPriorities.contains(EventPriority.LOWEST));
    }

    private static void enableDatagen(AbstractRegistrum<?> registrum) throws Exception {
        Field field = AbstractRegistrum.class.getDeclaredField("doDatagen");
        field.setAccessible(true);
        field.set(registrum, (NonNullSupplier<Boolean>) () -> true);
    }

    @SuppressWarnings("unchecked")
    private static Map<ResourceKey<CreativeModeTab>, ?> creativeModeTabs(AbstractItemBuilder<?, ?, ?> builder)
        throws Exception {
        Field field = AbstractItemBuilder.class.getDeclaredField("creativeModeTabs");
        field.setAccessible(true);
        return (Map<ResourceKey<CreativeModeTab>, ?>) field.get(builder);
    }
}
