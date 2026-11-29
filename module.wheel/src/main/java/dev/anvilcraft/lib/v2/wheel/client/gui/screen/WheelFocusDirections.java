package dev.anvilcraft.lib.v2.wheel.client.gui.screen;

import dev.anvilcraft.lib.v2.wheel.api.WheelFocusSelection;
import net.minecraft.core.Direction;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;

/** 用实际世界投影比较鼠标与六支坐标轴，重合的方向再根据鼠标离白点的距离区分。 */
final class WheelFocusDirections {
    private static final Direction[] DIRECTIONS = Direction.values();
    private final Vector3f[] tips = new Vector3f[DIRECTIONS.length];
    private final int[] candidates = new int[DIRECTIONS.length];
    private final WheelFocusSelection selection;
    private float reach;

    WheelFocusDirections(WheelFocusSelection selection) {
        this.selection = selection;
        for (Direction direction : DIRECTIONS) {
            this.tips[direction.ordinal()] = new Vector3f();
        }
    }

    void project(Matrix4fc matrix, Vector4f origin, float halfWidth, float halfHeight) {
        this.reach = 0;
        if (origin.w <= 0 || !origin.isFinite()) {
            return;
        }
        float x = origin.x / origin.w;
        float y = origin.y / origin.w;
        Vector4f delta = new Vector4f();
        for (Direction direction : DIRECTIONS) {
            matrix.transform(delta.set(direction.getStepX(), direction.getStepY(), direction.getStepZ(), 0));
            // 贴近方块时，朝玩家的一端可能越过相机。沿原投影射线截短，避免端点翻到反侧。
            float length = delta.w < -0.9f * origin.w ? -0.9f * origin.w / delta.w : 1;
            float w = origin.w + length * delta.w;
            Vector3f tip = this.tips[direction.ordinal()];
            tip.set(((origin.x + length * delta.x) / w - x) * halfWidth,
                (y - (origin.y + length * delta.y) / w) * halfHeight, -delta.w);
            this.reach = Math.max(this.reach, (float) Math.hypot(tip.x, tip.y));
        }
    }

    int pick(float x, float y, int current) {
        if (this.reach <= 0) {
            return -1;
        }
        double radius = Math.hypot(x, y);
        float endOn = Math.max(1.5f, this.reach * 0.055f);
        for (Direction direction : DIRECTIONS) {
            this.candidates[direction.ordinal()] = this.selection.select(direction, current);
        }
        int best = -1;
        double bestScore = Double.POSITIVE_INFINITY;
        for (Direction direction : DIRECTIONS) {
            int index = this.candidates[direction.ordinal()];
            if (index < 0) {
                continue;
            }
            Vector3f tip = this.tips[direction.ordinal()];
            Vector3f opposite = this.tips[direction.getOpposite().ordinal()];
            double span = Math.hypot(tip.x, tip.y);
            double score;
            if (span <= endOn && Math.hypot(opposite.x, opposite.y) <= endOn) {
                if (radius > Math.max(6f, this.reach * 0.20f)) {
                    continue;
                }
                // 两端沿视线重合时，白点本身对应近端，紧邻白点的区域对应远端。
                boolean near = radius <= Math.max(2f, this.reach * 0.07f);
                score = (tip.z > 0) == near ? -2 : -1;
            } else {
                if (radius < 2 || span == 0) {
                    continue;
                }
                double cosine = (x * tip.x + y * tip.y) / (radius * span);
                // 不同轴的尖端也可能投到同一个像素。尖端优先命中近轴，沿同一射线再往外选远轴。
                for (Direction other : DIRECTIONS) {
                    Vector3f otherTip = this.tips[other.ordinal()];
                    int otherIndex = this.candidates[other.ordinal()];
                    if (otherIndex >= 0 && otherIndex != index && otherTip.z > tip.z
                        && Math.hypot(otherTip.x - tip.x, otherTip.y - tip.y) < endOn) {
                        span *= 1.55;
                        break;
                    }
                }
                double lengthDifference = (radius - span) / (radius + span);
                score = 1 - cosine + 0.12 * lengthDifference * lengthDifference;
            }
            if (score < bestScore || score == bestScore && index == current) {
                bestScore = score;
                best = index;
            }
        }
        return best;
    }
}
