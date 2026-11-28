package net.realisticdismemberment.client.combat;

import org.jetbrains.annotations.Nullable;
import net.realisticdismemberment.combat.direction.AttackDirection;
import net.realisticdismemberment.combat.direction.DirectionClassifier;

/**
 * Collects raw mouse movement during a wind-up and decides the attack direction from the gesture, not from a single
 * delta: the movement of the last {@link #WINDOW_MS} is summed (an averaged recent trajectory, so a correction at
 * the end of the gesture wins over an early wobble); if that is below the minimum, the whole wind-up's movement is
 * used. Counts are raw mouse counts (independent of the game's camera sensitivity), scaled by the combat
 * sensitivity settings.
 */
public final class MouseMotionTracker {
    public static final long WINDOW_MS = 300;
    private static final int CAPACITY = 128;

    private final double[] dx = new double[CAPACITY];
    private final double[] dy = new double[CAPACITY];
    private final long[] time = new long[CAPACITY];
    private int count;
    private int head;
    private double totalX;
    private double totalY;

    public void reset() {
        this.count = 0;
        this.head = 0;
        this.totalX = 0.0;
        this.totalY = 0.0;
    }

    public void add(double x, double y, long nowMs) {
        if (x == 0.0 && y == 0.0) {
            return;
        }
        this.dx[this.head] = x;
        this.dy[this.head] = y;
        this.time[this.head] = nowMs;
        this.head = (this.head + 1) % CAPACITY;
        this.count = Math.min(CAPACITY, this.count + 1);
        this.totalX += x;
        this.totalY += y;
    }

    /** Summed movement within the window ending at {@code nowMs}: {x, y, duration ms}. */
    public double[] recent(long nowMs) {
        double x = 0.0;
        double y = 0.0;
        long oldest = nowMs;
        for (int i = 0; i < this.count; i++) {
            int index = Math.floorMod(this.head - 1 - i, CAPACITY);
            if (nowMs - this.time[index] > WINDOW_MS) {
                break;
            }
            x += this.dx[index];
            y += this.dy[index];
            oldest = this.time[index];
        }
        return new double[] {x, y, Math.max(1, nowMs - oldest)};
    }

    public double[] total() {
        return new double[] {this.totalX, this.totalY};
    }

    /** The direction of the gesture, or null when the mouse barely moved. */
    @Nullable
    public AttackDirection direction(long nowMs, double minimum) {
        double[] r = this.recent(nowMs);
        AttackDirection recent = DirectionClassifier.classify(r[0], r[1], minimum);
        return recent != null ? recent : DirectionClassifier.classify(this.totalX, this.totalY, minimum);
    }

    /** Gesture speed over the recent window, counts per second (for debugging and charge feedback). */
    public double speed(long nowMs) {
        double[] r = this.recent(nowMs);
        return Math.sqrt(r[0] * r[0] + r[1] * r[1]) * 1000.0 / r[2];
    }
}
