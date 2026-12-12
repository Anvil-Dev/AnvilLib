package dev.anvilcraft.lib.v2.power;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** 电网覆盖的碰撞箱集合，允许多个元件占用同一范围。 */
public class PowerArea {
    private final List<AABB> shapes;

    public PowerArea(List<AABB> shapes) {
        this.shapes = new ArrayList<>(shapes);
    }

    public boolean inRange(Vec3 pos) {
        for (AABB shape : this.shapes) {
            if (shape.contains(pos)) {
                return true;
            }
        }
        return false;
    }

    public boolean intersects(AABB box) {
        for (AABB shape : this.shapes) {
            if (shape.intersects(box)) {
                return true;
            }
        }
        return false;
    }

    public void add(AABB shape) {
        this.shapes.add(shape);
    }

    public void remove(AABB shape) {
        this.shapes.remove(shape);
    }
}
