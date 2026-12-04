package com.vng.bm.debs2014.aggregator;

import com.vng.bm.debs2014.aggregator.notifier.HouseAvgMeasurementNotifier;
import com.vng.bm.debs2014.aggregator.notifier.PlugAvgMeasurementNotifier;
import com.vng.bm.debs2014.aggregator.watcher.AggregationWatcher;
import com.vng.bm.debs2014.common.logging.LogSetup;

public class MainApp {
    public static void main(String[] args) {
        LogSetup.init("aggregator");
        // Declare outbound exchanges immediately on startup
        PlugAvgMeasurementNotifier.INST.toString();
        HouseAvgMeasurementNotifier.INST.toString();
        new AggregationWatcher().setupAndStart();
    }
}
