package dev.anvilcraft.lib.v2.power;

import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 维护相交元件的无向图。增删操作和查询均在同一世界线程执行。 */
public final class PowerTopology<N extends PowerNode<?>> {
    private final Map<N, Vertex<N>> vertices = new HashMap<>();
    private final Set<N> nodes = Collections.unmodifiableSet(this.vertices.keySet());
    private final PowerArea area;

    /** 传入独占的空覆盖范围，拓扑负责后续的增删。 */
    public PowerTopology(PowerArea area) {
        this.area = area;
    }

    public Set<N> nodes() {
        return this.nodes;
    }

    /** 记录入网时的形状，拆除时元件可能已经失去世界或改变配置。 */
    public boolean add(N node) {
        if (this.vertices.containsKey(node)) {
            return false;
        }
        AABB shape = node.getShape();
        Set<N> neighbors = new HashSet<>();
        this.vertices.forEach((other, vertex) -> {
            if (shape.intersects(vertex.shape)) {
                neighbors.add(other);
                vertex.neighbors.add(node);
            }
        });
        this.vertices.put(node, new Vertex<>(shape, neighbors));
        this.area.add(shape);
        return true;
    }

    /**
     * 批量移除元件，只保留最大的连通分量。调用方为其余各组分配新电网。
     * 调用前网络应连通，以便通过检查边界避免遍历整张图。
     */
    public List<Set<N>> remove(Collection<N> removed) {
        Set<N> boundary = new HashSet<>();
        Set<N> detached = new HashSet<>(removed);
        for (N node : detached) {
            boundary.addAll(this.detach(node));
        }
        boundary.removeAll(detached);
        if (this.connected(boundary)) {
            return List.of();
        }
        List<Set<N>> groups = new ArrayList<>();
        Set<N> remaining = new HashSet<>(this.nodes);
        while (!remaining.isEmpty()) {
            Set<N> group = new HashSet<>();
            ArrayDeque<N> queue = new ArrayDeque<>();
            N first = remaining.iterator().next();
            remaining.remove(first);
            queue.add(first);
            while (!queue.isEmpty()) {
                N node = queue.removeFirst();
                group.add(node);
                for (N neighbor : this.vertices.get(node).neighbors) {
                    if (remaining.remove(neighbor)) {
                        queue.addLast(neighbor);
                    }
                }
            }
            groups.add(group);
        }
        groups.sort(Comparator.comparingInt(Set<N>::size).reversed());
        groups.removeFirst();
        for (Set<N> group : groups) {
            group.forEach(this::detach);
        }
        return groups;
    }

    private Set<N> detach(N node) {
        @Nullable Vertex<N> vertex = this.vertices.remove(node);
        if (vertex == null) {
            return Set.of();
        }
        for (N neighbor : vertex.neighbors) {
            this.vertices.get(neighbor).neighbors.remove(node);
        }
        this.area.remove(vertex.shape);
        return vertex.neighbors;
    }

    private boolean connected(Set<N> boundary) {
        if (boundary.size() <= 1) {
            return true;
        }
        Set<N> visited = new HashSet<>();
        ArrayDeque<N> queue = new ArrayDeque<>();
        N start = boundary.iterator().next();
        boundary.remove(start);
        visited.add(start);
        queue.add(start);
        while (!queue.isEmpty()) {
            for (N neighbor : this.vertices.get(queue.removeFirst()).neighbors) {
                if (!visited.add(neighbor)) {
                    continue;
                }
                if (boundary.remove(neighbor) && boundary.isEmpty()) {
                    return true;
                }
                queue.addLast(neighbor);
            }
        }
        return false;
    }

    private record Vertex<N>(AABB shape, Set<N> neighbors) {
    }
}
