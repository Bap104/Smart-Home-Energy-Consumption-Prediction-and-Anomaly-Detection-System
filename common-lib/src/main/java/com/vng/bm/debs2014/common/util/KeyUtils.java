package com.vng.bm.debs2014.common.util;

/**
 * Builds exact Redis keys matching the original debs2014 conventions.
 */
public final class KeyUtils {

    private KeyUtils() {
    }

    public static String buildHouseKey(int windowSize, int houseId, int slice) {
        return "house/window_size:" + windowSize + ":house_id:" + houseId + ":slice:" + slice;
    }

    public static String buildPlugKey(int windowSize, int houseId, int householdId, int plugId, int slice) {
        return "plug/window_size:" + windowSize
                + ":house_id:" + houseId
                + ":household_id:" + householdId
                + ":plug_id:" + plugId
                + ":slice:" + slice;
    }
}
