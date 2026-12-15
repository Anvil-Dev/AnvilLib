package dev.anvilcraft.lib.v2.recipe.util;

import com.google.common.collect.ForwardingIterator;
import org.jspecify.annotations.Nullable;

import java.util.AbstractSet;
import java.util.Comparator;
import java.util.Iterator;
import java.util.SortedSet;

/**
 * 公开的多值映射可以通过子集、迭代器和批量操作改写。所有视图共用同一个失效回调，
 * 由 AbstractSet 将批量操作归入单项插入、删除和迭代器删除。
 */
final class RecipeSet<E> extends AbstractSet<E> implements SortedSet<E> {
    private final SortedSet<E> entries;
    private final Runnable invalidate;

    RecipeSet(SortedSet<E> entries, Runnable invalidate) {
        this.entries = entries;
        this.invalidate = invalidate;
    }

    @Override
    public int size() {
        return this.entries.size();
    }

    @Override
    public boolean contains(@Nullable Object value) {
        return this.entries.contains(value);
    }

    @Override
    public boolean add(E value) {
        if (!this.entries.add(value)) {
            return false;
        }
        this.invalidate.run();
        return true;
    }

    @Override
    public boolean remove(@Nullable Object value) {
        if (!this.entries.remove(value)) {
            return false;
        }
        this.invalidate.run();
        return true;
    }

    @Override
    public void clear() {
        this.entries.clear();
        this.invalidate.run();
    }

    @Override
    public Iterator<E> iterator() {
        Iterator<E> iterator = this.entries.iterator();
        return new ForwardingIterator<>() {
            @Override
            protected Iterator<E> delegate() {
                return iterator;
            }

            @Override
            public void remove() {
                iterator.remove();
                RecipeSet.this.invalidate.run();
            }
        };
    }

    @Override
    public @Nullable Comparator<? super E> comparator() {
        return this.entries.comparator();
    }

    @Override
    public E first() {
        return this.entries.first();
    }

    @Override
    public E last() {
        return this.entries.last();
    }

    @Override
    public SortedSet<E> subSet(E from, E to) {
        return new RecipeSet<>(this.entries.subSet(from, to), this.invalidate);
    }

    @Override
    public SortedSet<E> headSet(E to) {
        return new RecipeSet<>(this.entries.headSet(to), this.invalidate);
    }

    @Override
    public SortedSet<E> tailSet(E from) {
        return new RecipeSet<>(this.entries.tailSet(from), this.invalidate);
    }
}
