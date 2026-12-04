package com.vng.bm.debs2014.common.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Exact median calculation matching original Predictor and Predictor-Mangal behavior.
 */
public final class MedianUtils {

    private MedianUtils() {
    }

    public static Double findMedian(List<Double> nums) {
        if (nums == null || nums.isEmpty()) {
            return null;
        }
        List<Double> sorted = new ArrayList<>(nums);
        Collections.sort(sorted);
        int n = sorted.size();
        if (n % 2 != 0) {
            return sorted.get(n / 2);
        }
        double mid1 = sorted.get(n / 2 - 1);
        double mid2 = sorted.get(n / 2);
        return (mid1 + mid2) / 2.0;
    }
}
