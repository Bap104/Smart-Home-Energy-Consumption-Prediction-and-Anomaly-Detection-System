package com.vng.bm.debs2014.predictor.watcher;

import com.vng.bm.debs2014.common.rabbitmq.RabbitMQWatcher;
import com.vng.bm.debs2014.common.thrift.THouseAvgMeasurement;
import com.vng.bm.debs2014.predictor.model.PredictionModel;

public class PredictHouseWatcher extends RabbitMQWatcher<THouseAvgMeasurement> {

    public PredictHouseWatcher() {
        super("houseAvgMeasurement", "houseAvgMeasurement", THouseAvgMeasurement::new);
    }

    @Override
    protected void handleMessage(String consumerTag, THouseAvgMeasurement message) {
        PredictionModel.getInstance().predictHouse(message);
    }
}
