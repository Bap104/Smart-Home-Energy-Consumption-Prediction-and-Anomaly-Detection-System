package com.vng.bm.debs2014.aggregator.notifier;

import com.vng.bm.debs2014.common.rabbitmq.RabbitMQNotifier;
import com.vng.bm.debs2014.common.thrift.THouseAvgMeasurement;

public class HouseAvgMeasurementNotifier extends RabbitMQNotifier<THouseAvgMeasurement> {

    public static final HouseAvgMeasurementNotifier INST = new HouseAvgMeasurementNotifier();

    private HouseAvgMeasurementNotifier() {
        super("houseAvgMeasurement");
    }
}
