package com.vng.bm.debs2014.anomalydetection.watcher;

import com.vng.bm.debs2014.anomalydetection.model.AnomalyDetectionModel;
import com.vng.bm.debs2014.common.rabbitmq.RabbitMQWatcher;
import com.vng.bm.debs2014.common.thrift.TMeasurement;

public class AnomalyDetectionWatcher extends RabbitMQWatcher<TMeasurement> {

    public AnomalyDetectionWatcher() {
        super("measurementToCheckAnomaly", "measurement", TMeasurement::new);
    }

    @Override
    protected void handleMessage(String consumerTag, TMeasurement measurement) {
        AnomalyDetectionModel.INST.process(measurement);
    }
}
