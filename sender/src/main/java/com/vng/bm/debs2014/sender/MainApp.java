package com.vng.bm.debs2014.sender;

import com.vng.bm.debs2014.common.logging.LogSetup;
import com.vng.bm.debs2014.sender.model.SenderModel;
import org.apache.log4j.Logger;

public class MainApp {
    public static void main(String[] args) {
        LogSetup.init("sender");
        Logger log = LogSetup.getLogger(MainApp.class);
        log.info("<--------------- Started sender worker --------------->");
        SenderModel model = new SenderModel();
        model.processFile();
    }
}
