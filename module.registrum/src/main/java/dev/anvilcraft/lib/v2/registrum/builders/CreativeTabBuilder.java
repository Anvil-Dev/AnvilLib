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
import net.minecraft.core.Holder;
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
public class CreativeTabBuilder<P>
    extends AbstractCreativeTabBuilder<P, CreativeTabBuilder<P>> {
    public CreativeTabBuilder(AbstractRegistrum<?> owner, P parent, String name, BuilderCallback callback) {
        super(owner, parent, name, callback);
    }

    public static <P> CreativeTabBuilder<P> create(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback,
        Supplier<ItemLike> icon
    ) {
        return new CreativeTabBuilder<>(owner, parent, name, callback).defaultTitle().icon(() -> icon.get().asItem().getDefaultInstance());
    }

    @Override
    public CreativeTabBuilder<P> defaultTitle() {
        return super.defaultTitle();
    }

    @Override
    public CreativeTabBuilder<P> title(String localizedName) {
        return super.title(localizedName);
    }

    @Override
    public CreativeTabBuilder<P> title(Component displayName) {
        return super.title(displayName);
    }

    @Override
    public CreativeTabBuilder<P> icon(Supplier<ItemStack> iconGenerator) {
        return super.icon(iconGenerator);
    }

    @Override
    public CreativeTabBuilder<P> displayItems(CreativeModeTab.DisplayItemsGenerator displayItemsGenerator) {
        return super.displayItems(displayItemsGenerator);
    }

    @Override
    public CreativeTabBuilder<P> sectionedDisplayItems(Consumer<CreativeTabSections> displayItems) {
        return super.sectionedDisplayItems(displayItems);
    }

    @Override
    public CreativeTabBuilder<P> sections(CreativeTabSection... sections) {
        return super.sections(sections);
    }

    @Override
    public CreativeTabBuilder<P> sections(Collection<CreativeTabSection> sections) {
        return super.sections(sections);
    }

    @Override
    public CreativeTabBuilder<P> alignedRight() {
        return super.alignedRight();
    }

    @Override
    public CreativeTabBuilder<P> hideTitle() {
        return super.hideTitle();
    }

    @Override
    public CreativeTabBuilder<P> noScrollBar() {
        return super.noScrollBar();
    }

    @Override
    public CreativeTabBuilder<P> backgroundTexture(ResourceLocation backgroundTexture) {
        return super.backgroundTexture(backgroundTexture);
    }

    @Override
    public CreativeTabBuilder<P> withSearchBar() {
        return super.withSearchBar();
    }

    @Override
    public CreativeTabBuilder<P> withSearchBar(int searchBarWidth) {
        return super.withSearchBar(searchBarWidth);
    }

    @Override
    public CreativeTabBuilder<P> withScrollBarSpriteLocation(ResourceLocation scrollBarSpriteLocation) {
        return super.withScrollBarSpriteLocation(scrollBarSpriteLocation);
    }

    @Override
    public CreativeTabBuilder<P> withTabsImage(ResourceLocation tabsImage) {
        return super.withTabsImage(tabsImage);
    }

    @Override
    public CreativeTabBuilder<P> withLabelColor(int labelColor) {
        return super.withLabelColor(labelColor);
    }

    @Override
    public CreativeTabBuilder<P> withTabFactory(Function<CreativeModeTab.Builder, CreativeModeTab> tabFactory) {
        return super.withTabFactory(tabFactory);
    }

    @Override
    public CreativeTabBuilder<P> withTabsBefore(ResourceLocation... tabs) {
        return super.withTabsBefore(tabs);
    }

    @Override
    public CreativeTabBuilder<P> withTabsAfter(ResourceLocation... tabs) {
        return super.withTabsAfter(tabs);
    }

    @Override
    @SafeVarargs
    public final CreativeTabBuilder<P> withTabsBefore(DeferredHolder<CreativeModeTab, CreativeModeTab>... tabs) {
        return super.withTabsBefore(tabs);
    }

    @Override
    @SafeVarargs
    public final CreativeTabBuilder<P> withTabsAfter(DeferredHolder<CreativeModeTab, CreativeModeTab>... tabs) {
        return super.withTabsAfter(tabs);
    }

    @Override
    @SafeVarargs
    public final CreativeTabBuilder<P> withTabsBefore(ResourceKey<CreativeModeTab>... tabs) {
        return super.withTabsBefore(tabs);
    }

    @Override
    @SafeVarargs
    public final CreativeTabBuilder<P> withTabsAfter(ResourceKey<CreativeModeTab>... tabs) {
        return super.withTabsAfter(tabs);
    }

    @Override
    public CreativeTabBuilder<P> displayItems(Collection<? extends Holder<? extends ItemLike>> collection) {
        return super.displayItems(collection);
    }

    @Override
    public CreativeTabBuilder<P> displayItems(ItemLike... itemLikes) {
        return super.displayItems(itemLikes);
    }
}
