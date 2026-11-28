package net.realisticdismemberment.combat.direction;

import org.jetbrains.annotations.Nullable;

/**
 * Turns a mouse gesture (accumulated movement, right and down positive) into one of the eight slash directions.
 * The gesture is split into eight 45° sectors centred on the directions; a gesture shorter than {@code minimum}
 * is no gesture (the caller then uses its default or a thrust).
 */
public final class DirectionClassifier {
    private static final AttackDirection[] SECTORS = {
            AttackDirection.LEFT_TO_RIGHT, // 0°: moving right
            AttackDirection.DIAGONAL_DOWN_RIGHT, // 45°: right and down
            AttackDirection.OVERHEAD, // 90°: down
            AttackDirection.DIAGONAL_DOWN_LEFT, // 135°
            AttackDirection.RIGHT_TO_LEFT, // 180°
            AttackDirection.DIAGONAL_UP_LEFT, // 225°: left and up
            AttackDirection.UPPERCUT, // 270°: up
            AttackDirection.DIAGONAL_UP_RIGHT}; // 315°

    private DirectionClassifier() {}

    @Nullable
    public static AttackDirection classify(double dx, double dy, double minimum) {
        double length = Math.sqrt(dx * dx + dy * dy);
        if (length < minimum || length < 1.0E-9) {
            return null;
        }
        double angle = Math.toDegrees(Math.atan2(dy, dx));
        if (angle < 0.0) {
            angle += 360.0;
        }
        int sector = (int) Math.floor((angle + 22.5) / 45.0) % 8;
        return SECTORS[sector];
    }
}
