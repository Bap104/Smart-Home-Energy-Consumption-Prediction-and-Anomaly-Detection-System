package com.vng.bm.debs2014.predictor;

import com.vng.bm.debs2014.common.logging.LogSetup;
import com.vng.bm.debs2014.predictor.notifier.HousePredictionNotifier;
import com.vng.bm.debs2014.predictor.notifier.PlugPredictionNotifier;
import com.vng.bm.debs2014.predictor.watcher.PredictHouseWatcher;
import com.vng.bm.debs2014.predictor.watcher.PredictPlugWatcher;

public class MainApp {
    public static void main(String[] args) {
        LogSetup.init("predictor");
        // Declare outbound exchanges immediately on startup
        HousePredictionNotifier.INST.toString();
        PlugPredictionNotifier.INST.toString();
        new PredictHouseWatcher().setupAndStart();
        new PredictPlugWatcher().setupAndStart();
    }
}
