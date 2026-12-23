package igentuman.nr.radiation.source;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

final class GasCloudIndex {
    // At the default radius cap of 48, a query visits at most nine columns.
    private static final int CELL_SIZE = 64;

    private record Cloud(double x, double y, double z, double radiusSquared, Cloud next) {
        boolean contains(double px, double py, double pz) {
            double dx = x - px, dy = y - py, dz = z - pz;
            return dx * dx + dy * dy + dz * dz <= radiusSquared;
        }
    }

    private final Long2ObjectOpenHashMap<Cloud> columns = new Long2ObjectOpenHashMap<>();
    private Cloud single;
    private double maxRadius;

    private static int cell(double coordinate) {
        return (int) Math.floor(coordinate / CELL_SIZE);
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    void clear() {
        columns.clear();
        single = null;
        maxRadius = 0.0;
    }

    void add(double x, double y, double z, double radius) {
        if (!(radius > 0.0)) return;
        maxRadius = Math.max(maxRadius, radius);
        long key = key(cell(x), cell(z));
        Cloud cloud = new Cloud(x, y, z, radius * radius, columns.get(key));
        single = columns.isEmpty() ? cloud : null;
        columns.put(key, cloud);
    }

    boolean contains(double x, double y, double z) {
        if (single != null) return single.contains(x, y, z);
        int minX = cell(x - maxRadius), maxX = cell(x + maxRadius);
        int minZ = cell(z - maxRadius), maxZ = cell(z + maxRadius);
        for (int cx = minX; cx <= maxX; cx++) {
            for (int cz = minZ; cz <= maxZ; cz++) {
                for (Cloud c = columns.get(key(cx, cz)); c != null; c = c.next) {
                    if (c.contains(x, y, z)) return true;
                }
            }
        }
        return false;
    }
}
