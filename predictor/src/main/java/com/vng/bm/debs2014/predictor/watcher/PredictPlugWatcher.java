package com.vng.bm.debs2014.predictor.watcher;

import com.vng.bm.debs2014.common.rabbitmq.RabbitMQWatcher;
import com.vng.bm.debs2014.common.thrift.TPlugAvgMeasurement;
import com.vng.bm.debs2014.predictor.model.PredictionModel;

public class PredictPlugWatcher extends RabbitMQWatcher<TPlugAvgMeasurement> {

    public PredictPlugWatcher() {
        super("plugAvgMeasurement", "plugAvgMeasurement", TPlugAvgMeasurement::new);
    }

    @Override
    protected void handleMessage(String consumerTag, TPlugAvgMeasurement message) {
        PredictionModel.getInstance().predictPlug(message);
    }
}
