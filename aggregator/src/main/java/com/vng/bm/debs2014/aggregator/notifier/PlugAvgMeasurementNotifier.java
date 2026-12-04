package com.vng.bm.debs2014.aggregator.notifier;

import com.vng.bm.debs2014.common.rabbitmq.RabbitMQNotifier;
import com.vng.bm.debs2014.common.thrift.TPlugAvgMeasurement;

public class PlugAvgMeasurementNotifier extends RabbitMQNotifier<TPlugAvgMeasurement> {

    public static final PlugAvgMeasurementNotifier INST = new PlugAvgMeasurementNotifier();

    private PlugAvgMeasurementNotifier() {
        super("plugAvgMeasurement");
    }
}
