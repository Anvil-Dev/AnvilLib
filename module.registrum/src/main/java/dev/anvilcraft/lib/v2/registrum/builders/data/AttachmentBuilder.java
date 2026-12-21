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

package dev.anvilcraft.lib.v2.registrum.builders.data;

import com.mojang.serialization.Codec;
import dev.anvilcraft.lib.v2.registrum.AbstractRegistrum;
import dev.anvilcraft.lib.v2.registrum.attachment.AttachmentSyncHandler;
import dev.anvilcraft.lib.v2.registrum.builders.BuilderCallback;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.attachment.IAttachmentCopyHandler;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.attachment.IAttachmentSerializer;

import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

@SuppressWarnings("unused")
public class AttachmentBuilder<E, P>
    extends AbstractAttachmentBuilder<E, P, AttachmentBuilder<E, P>> {
    public AttachmentBuilder(
        AbstractRegistrum<?> owner,
        P parent,
        String name,
        BuilderCallback callback,
        Function<IAttachmentHolder, E> const_
    ) {
        super(owner, parent, name, callback, const_);
    }

    public AttachmentBuilder(AbstractRegistrum<?> owner, P parent, String name, BuilderCallback callback, Supplier<E> const_) {
        super(owner, parent, name, callback, const_);
    }

    @Override
    public AttachmentBuilder<E, P> serialize(IAttachmentSerializer<?, E> serializer) {
        return super.serialize(serializer);
    }

    @Override
    public AttachmentBuilder<E, P> serialize(Codec<E> serializer) {
        return super.serialize(serializer);
    }

    @Override
    public AttachmentBuilder<E, P> serialize(Codec<E> serializer, Predicate<? super E> predicate) {
        return super.serialize(serializer, predicate);
    }

    @Override
    public AttachmentBuilder<E, P> copyOnDeath() {
        return super.copyOnDeath();
    }

    @Override
    public AttachmentBuilder<E, P> copyHandler(IAttachmentCopyHandler<E> cloner) {
        return super.copyHandler(cloner);
    }

    @Override
    public AttachmentBuilder<E, P> sync(AttachmentSyncHandler<E> syncHandler) {
        return super.sync(syncHandler);
    }

    @Override
    public AttachmentBuilder<E, P> sync(StreamCodec<? super RegistryFriendlyByteBuf, E> streamCodec) {
        return super.sync(streamCodec);
    }

    @Override
    public AttachmentBuilder<E, P> sync(
        BiPredicate<IAttachmentHolder, ServerPlayer> sendToPlayer,
        StreamCodec<? super RegistryFriendlyByteBuf, E> streamCodec
    ) {
        return super.sync(sendToPlayer, streamCodec);
    }
}
