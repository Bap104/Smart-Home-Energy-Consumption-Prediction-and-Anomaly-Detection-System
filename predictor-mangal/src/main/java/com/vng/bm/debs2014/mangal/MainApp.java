package com.vng.bm.debs2014.mangal;

import com.vng.bm.debs2014.common.logging.LogSetup;
import com.vng.bm.debs2014.mangal.watcher.PredictHouseWatcher;

public class MainApp {
    public static void main(String[] args) {
        LogSetup.init("predictor-mangal");
        new PredictHouseWatcher().setupAndStart();
    }
}
