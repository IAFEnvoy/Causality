package com.iafenvoy.causality.data.simulation;

import com.iafenvoy.causality.data.world.Geography;

/**
 * Called on worker threads. A region's anchor must map back to the same key.
 */
@FunctionalInterface
public interface RegionProvider {
    RegionProvider GRID = (dimension, x, z, size, _) -> {
        int rx = Math.floorDiv(x, size), rz = Math.floorDiv(z, size);
        return new Region("region:" + dimension + "/" + rx + "/" + rz, rx * size, rz * size);
    };
    RegionProvider WHOLE_DIMENSION = (dimension, _, _, _, _) -> new Region("region:" + dimension, 0, 0);
    RegionProvider ATLAS = new RegionProvider() {
        @Override
        public boolean requiresAtlas() {
            return true;
        }

        @Override
        public Region locate(String dimension, int x, int z, int size, Geography place) {
            return place == null || place.domain().isEmpty() ? null : new Region("domain:" + place.domain(), x, z);
        }
    };

    default boolean requiresAtlas() {
        return false;
    }

    /**
     * Return null for chunks outside the provider's coverage. All coordinates are chunks.
     */
    Region locate(String dimension, int x, int z, int size, Geography place);

    record Region(String key, int anchorX, int anchorZ) {
    }
}
