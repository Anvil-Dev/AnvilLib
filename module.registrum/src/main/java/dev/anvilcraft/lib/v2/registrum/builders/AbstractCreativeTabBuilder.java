/*
 *
 * Original work copyright (c) 2026 Anvil-Dev (AnvilLib-Registrum)
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *
 */

package dev.anvilcraft.lib.v2.registrum.builders;

import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabSection;
import dev.anvilcraft.lib.v2.registrum.util.CreativeTabSections;
import net.minecraft.Util;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.neoforged.neoforge.registries.DeferredHolder;

import java.util.Collection;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

@SuppressWarnings(
    {
        "unused",
        "UnusedReturnValue"
    }
)
public abstract class AbstractCreativeTabBuilder<P, B extends AbstractCreativeTabBuilder<P, B>>
    extends AbstractBuilder<CreativeModeTab, CreativeModeTab, P, B> {
    private CreativeModeTab.Builder builder = CreativeModeTab.builder();

    protected AbstractCreativeTabBuilder(AbstractRegistrum<?> owner, P parent, String name, BuilderCallback callback) {
        super(owner, parent, name, callback, Registries.CREATIVE_MODE_TAB);
    }

    public B defaultTitle() {
        // 1.21.1 的 AbstractBuilder 无 getResourceKey()，直接由 modid + name 构造条目 id
        String descriptionId = Util.makeDescriptionId("itemGroup", ResourceLocation.fromNamespaceAndPath(getOwner().getModid(), getName()));
        lang(ignored -> descriptionId);
        this.title(Component.translatable(descriptionId));
        return self();
    }

    /**
     * Sets the creative tab title to a translatable component for {@code itemGroup.<modid>.<name>}
     * and generates the given localized name in the language provider, replacing any default title entry.
     *
     * @param localizedName The localized display name to generate for this creative tab
     * @return this builder
     */
    public B title(String localizedName) {
        String descriptionId = Util.makeDescriptionId(
            "itemGroup",
            ResourceLocation.fromNamespaceAndPath(this.getOwner().getModid(), this.getName())
        );
        this.lang(ignored -> descriptionId, localizedName);
        this.title(Component.translatable(descriptionId));
        return this.self();
    }

    public B title(Component displayName) {
        this.builder = this.builder.title(displayName);
        return self();
    }

    public B icon(Supplier<ItemStack> iconGenerator) {
        this.builder = this.builder.icon(iconGenerator);
        return self();
    }

    public B displayItems(CreativeModeTab.DisplayItemsGenerator displayItemsGenerator) {
        this.builder = this.builder.displayItems(displayItemsGenerator);
        return self();
    }

    public B sectionedDisplayItems(Consumer<CreativeTabSections> displayItems) {
        ResourceLocation tabId = ResourceLocation.fromNamespaceAndPath(this.getOwner().getModid(), this.getName());
        return this.displayItems((parameters, output) -> CreativeTabSections.build(tabId, parameters, output, displayItems));
    }

    /**
     * Declares the display order of {@link CreativeTabSection}s for this creative tab when populated via
     * item or block builder section assignments.
     *
     * <p>
     * Duplicate sections are ignored while preserving first-seen order. Any section referenced by items
     * that is not declared here is appended after declared sections in registration order, and empty
     * sections are automatically omitted.
     *
     * @param sections The ordered {@link CreativeTabSection}s for this tab
     * @return this builder
     */
    public B sections(CreativeTabSection... sections) {
        this.getOwner().addCreativeTabSections(this.tabKey(), sections);
        return this.self();
    }

    /**
     * Declares the display order of {@link CreativeTabSection}s for this creative tab when populated via
     * item or block builder section assignments.
     *
     * <p>
     * Duplicate sections are ignored while preserving first-seen order. Any section referenced by items
     * that is not declared here is appended after declared sections in registration order, and empty
     * sections are automatically omitted.
     *
     * @param sections The ordered {@link CreativeTabSection}s for this tab
     * @return this builder
     */
    public B sections(Collection<CreativeTabSection> sections) {
        this.getOwner().addCreativeTabSections(this.tabKey(), sections);
        return this.self();
    }

    private ResourceKey<CreativeModeTab> tabKey() {
        return ResourceKey.create(
            Registries.CREATIVE_MODE_TAB,
            ResourceLocation.fromNamespaceAndPath(this.getOwner().getModid(), this.getName())
        );
    }

    public B alignedRight() {
        this.builder = this.builder.alignedRight();
        return self();
    }

    public B hideTitle() {
        this.builder = this.builder.hideTitle();
        return self();
    }

    public B noScrollBar() {
        this.builder = this.builder.noScrollBar();
        return self();
    }

    public B backgroundTexture(ResourceLocation backgroundTexture) {
        this.builder = this.builder.backgroundTexture(backgroundTexture);
        return self();
    }

    public B withSearchBar() {
        this.builder = this.builder.withSearchBar();
        return self();
    }

    public B withSearchBar(int searchBarWidth) {
        this.builder = this.builder.withSearchBar(searchBarWidth);
        return self();
    }

    public B withScrollBarSpriteLocation(ResourceLocation scrollBarSpriteLocation) {
        this.builder = this.builder.withScrollBarSpriteLocation(scrollBarSpriteLocation);
        return self();
    }

    public B withTabsImage(ResourceLocation tabsImage) {
        this.builder = this.builder.withTabsImage(tabsImage);
        return self();
    }

    public B withLabelColor(int labelColor) {
        this.builder = this.builder.withLabelColor(labelColor);
        return self();
    }

    public B withTabFactory(Function<CreativeModeTab.Builder, CreativeModeTab> tabFactory) {
        this.builder = this.builder.withTabFactory(tabFactory);
        return self();
    }

    public B withTabsBefore(ResourceLocation... tabs) {
        this.builder = this.builder.withTabsBefore(tabs);
        return self();
    }

    public B withTabsAfter(ResourceLocation... tabs) {
        this.builder = this.builder.withTabsAfter(tabs);
        return self();
    }

    @SuppressWarnings("unchecked")
    public B withTabsBefore(DeferredHolder<CreativeModeTab, CreativeModeTab>... tabs) {
        @SuppressWarnings("unchecked") ResourceKey<CreativeModeTab>[] array = (ResourceKey<CreativeModeTab>[]) new ResourceKey[tabs.length];
        for (int i = 0; i < tabs.length; i++) {
            array[i] = tabs[i].getKey();
        }
        this.withTabsBefore(array);
        return self();
    }

    @SuppressWarnings("unchecked")
    public B withTabsAfter(DeferredHolder<CreativeModeTab, CreativeModeTab>... tabs) {
        @SuppressWarnings("unchecked") ResourceKey<CreativeModeTab>[] array = (ResourceKey<CreativeModeTab>[]) new ResourceKey[tabs.length];
        for (int i = 0; i < tabs.length; i++) {
            array[i] = tabs[i].getKey();
        }
        this.withTabsAfter(array);
        return self();
    }

    @SuppressWarnings("unchecked")
    public B withTabsBefore(ResourceKey<CreativeModeTab>... tabs) {
        this.builder = this.builder.withTabsBefore(tabs);
        return self();
    }

    @SuppressWarnings("unchecked")
    public B withTabsAfter(ResourceKey<CreativeModeTab>... tabs) {
        this.builder = this.builder.withTabsAfter(tabs);
        return self();
    }

    public B displayItems(Collection<? extends Holder<? extends ItemLike>> collection) {
        this.builder = this.builder.displayItems(collection);
        return self();
    }

    public B displayItems(ItemLike... itemLikes) {
        this.displayItems((parameters, output) -> {
            for (ItemLike itemLike : itemLikes) {
                output.accept(itemLike);
            }
        });
        return self();
    }

    @Override
    protected CreativeModeTab createEntry() {
        return this.builder.build();
    }
}
