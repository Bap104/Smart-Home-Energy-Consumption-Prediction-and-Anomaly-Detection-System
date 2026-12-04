package com.vng.bm.debs2014.common.util;

/**
 * Safe conversion utilities preserving original parsing semantics.
 */
public final class ConvertUtils {

    private ConvertUtils() {
    }

    public static long toLong(Object o) {
        if (o == null) {
            return 0L;
        }
        if (o instanceof Number) {
            return ((Number) o).longValue();
        }
        try {
            return Long.parseLong(o.toString().trim());
        } catch (Exception e) {
            return 0L;
        }
    }

    public static double toDouble(Object o) {
        if (o == null) {
            return 0.0;
        }
        if (o instanceof Number) {
            return ((Number) o).doubleValue();
        }
        try {
            return Double.parseDouble(o.toString().trim());
        } catch (Exception e) {
            return 0.0;
        }
    }

    public static String asString(Object o) {
        return o == null ? "" : o.toString();
    }
}
