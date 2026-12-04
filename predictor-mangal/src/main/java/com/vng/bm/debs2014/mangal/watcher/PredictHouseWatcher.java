package com.vng.bm.debs2014.mangal.watcher;

import com.vng.bm.debs2014.common.rabbitmq.RabbitMQWatcher;
import com.vng.bm.debs2014.common.thrift.THouseAvgMeasurement;
import com.vng.bm.debs2014.mangal.model.PredictionModel;

public class PredictHouseWatcher extends RabbitMQWatcher<THouseAvgMeasurement> {

    public PredictHouseWatcher() {
        super("houseAvgMeasurementMangal", "houseAvgMeasurement", THouseAvgMeasurement::new);
    }

    @Override
    protected void handleMessage(String consumerTag, THouseAvgMeasurement message) {
        PredictionModel.getInstance().predictHouse(message);
    }
}
