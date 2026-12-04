package com.vng.bm.debs2014.predictor.notifier;

import com.vng.bm.debs2014.common.rabbitmq.RabbitMQNotifier;
import com.vng.bm.debs2014.common.thrift.THouseAvgMeasurement;

public class HousePredictionNotifier extends RabbitMQNotifier<THouseAvgMeasurement> {

    public static final HousePredictionNotifier INST = new HousePredictionNotifier();

    private HousePredictionNotifier() {
        super("housePrediction");
    }
}
