package com.vng.bm.debs2014.predictor.notifier;

import com.vng.bm.debs2014.common.rabbitmq.RabbitMQNotifier;
import com.vng.bm.debs2014.common.thrift.TPlugAvgMeasurement;

public class PlugPredictionNotifier extends RabbitMQNotifier<TPlugAvgMeasurement> {

    public static final PlugPredictionNotifier INST = new PlugPredictionNotifier();

    private PlugPredictionNotifier() {
        super("plugPrediction");
    }
}
