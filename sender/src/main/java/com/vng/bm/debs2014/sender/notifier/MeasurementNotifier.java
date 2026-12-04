package com.vng.bm.debs2014.sender.notifier;

import com.vng.bm.debs2014.common.rabbitmq.RabbitMQNotifier;
import com.vng.bm.debs2014.common.thrift.TMeasurement;

public class MeasurementNotifier extends RabbitMQNotifier<TMeasurement> {

    public MeasurementNotifier() {
        super("measurement");
    }
}
