package com.vng.bm.debs2014.anomalydetection.common;

import com.google.common.collect.TreeMultiset;

/**
 * Two-heap streaming median container backed by Guava TreeMultiset.
 */
public class MedianContainer {
    private final TreeMultiset<Double> lowerHalf;
    private final TreeMultiset<Double> upperHalf;
    private final Object lock = new Object();

    public MedianContainer() {
        this.lowerHalf = TreeMultiset.create((a, b) -> Double.compare(b, a));
        this.upperHalf = TreeMultiset.create();
    }

    public int getSize() {
        synchronized (lock) {
            return lowerHalf.size() + upperHalf.size();
        }
    }

    public void add(double value) {
        synchronized (lock) {
            if (lowerHalf.isEmpty() || value <= lowerHalf.firstEntry().getElement()) {
                lowerHalf.add(value);
            } else {
                upperHalf.add(value);
            }
            balanceHeaps();
        }
    }

    public void delete(double value) {
        synchronized (lock) {
            int removed = lowerHalf.remove(value, 1);
            if (removed <= 0) {
                removed = upperHalf.remove(value, 1);
            }
            if (removed > 0) {
                balanceHeaps();
            }
        }
    }

    private void balanceHeaps() {
        if (lowerHalf.size() > upperHalf.size() + 1) {
            double elem = lowerHalf.firstEntry().getElement();
            upperHalf.add(elem);
            lowerHalf.remove(elem, 1);
        } else if (upperHalf.size() > lowerHalf.size()) {
            double elem = upperHalf.firstEntry().getElement();
            lowerHalf.add(elem);
            upperHalf.remove(elem, 1);
        }
    }

    public double findMedian() {
        synchronized (lock) {
            if (lowerHalf.isEmpty() && upperHalf.isEmpty()) {
                return 0.0;
            }
            if (lowerHalf.size() > upperHalf.size()) {
                return lowerHalf.firstEntry().getElement();
            }
            return (lowerHalf.firstEntry().getElement() + upperHalf.firstEntry().getElement()) / 2.0;
        }
    }
}
