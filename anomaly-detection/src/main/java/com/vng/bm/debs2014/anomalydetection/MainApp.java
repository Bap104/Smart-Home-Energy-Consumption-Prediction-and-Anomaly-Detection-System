package com.vng.bm.debs2014.anomalydetection;

import com.vng.bm.debs2014.anomalydetection.watcher.AnomalyDetectionWatcher;
import com.vng.bm.debs2014.common.logging.LogSetup;

public class MainApp {
    public static void main(String[] args) {
        LogSetup.init("anomaly-detection");
        new AnomalyDetectionWatcher().setupAndStart();
    }
}
