package net.realisticdismemberment.bodypart;

/**
 * Axis-aligned box of one body segment in the creature's model space, measured in model pixels
 * (1/16 of a block for a creature of standard size). Axes: {@code x} towards the creature's right hand,
 * {@code y} up from the feet, {@code z} forward (the direction the body faces).
 */
public record PartZone(BodyPart part, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {

    public PartZone mirrored(BodyPart mirroredPart) {
        return new PartZone(mirroredPart, -this.maxX, this.minY, this.minZ, -this.minX, this.maxY, this.maxZ);
    }

    public PartZone inflate(float amount) {
        return new PartZone(this.part, this.minX - amount, this.minY - amount, this.minZ - amount,
                this.maxX + amount, this.maxY + amount, this.maxZ + amount);
    }

    public float centerX() {
        return (this.minX + this.maxX) * 0.5F;
    }

    public float centerY() {
        return (this.minY + this.maxY) * 0.5F;
    }

    public float centerZ() {
        return (this.minZ + this.maxZ) * 0.5F;
    }

    /** Squared distance from a point to this box (0 when inside). */
    public float distanceSq(float x, float y, float z) {
        float dx = Math.max(Math.max(this.minX - x, 0.0F), x - this.maxX);
        float dy = Math.max(Math.max(this.minY - y, 0.0F), y - this.maxY);
        float dz = Math.max(Math.max(this.minZ - z, 0.0F), z - this.maxZ);
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * Slab-method ray intersection.
     * @return entry distance along the ray (in the ray's units), or {@code Float.NaN} when missed.
     */
    public float intersect(float ox, float oy, float oz, float dx, float dy, float dz) {
        float tMin = Float.NEGATIVE_INFINITY;
        float tMax = Float.POSITIVE_INFINITY;
        float[] o = {ox, oy, oz};
        float[] d = {dx, dy, dz};
        float[] min = {this.minX, this.minY, this.minZ};
        float[] max = {this.maxX, this.maxY, this.maxZ};
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(d[axis]) < 1.0E-6F) {
                if (o[axis] < min[axis] || o[axis] > max[axis]) {
                    return Float.NaN;
                }
            } else {
                float inv = 1.0F / d[axis];
                float t1 = (min[axis] - o[axis]) * inv;
                float t2 = (max[axis] - o[axis]) * inv;
                if (t1 > t2) {
                    float tmp = t1;
                    t1 = t2;
                    t2 = tmp;
                }
                tMin = Math.max(tMin, t1);
                tMax = Math.min(tMax, t2);
                if (tMin > tMax) {
                    return Float.NaN;
                }
            }
        }
        if (tMax < 0.0F) {
            return Float.NaN;
        }
        return Math.max(tMin, 0.0F);
    }
}
