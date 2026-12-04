package com.vng.bm.debs2014.aggregator.watcher;

import com.vng.bm.debs2014.aggregator.model.AggregationModel;
import com.vng.bm.debs2014.common.rabbitmq.RabbitMQWatcher;
import com.vng.bm.debs2014.common.thrift.TMeasurement;

public class AggregationWatcher extends RabbitMQWatcher<TMeasurement> {

    public AggregationWatcher() {
        super("measurement", "measurement", TMeasurement::new);
    }

    @Override
    protected void handleMessage(String consumerTag, TMeasurement measurement) {
        AggregationModel.getInstance().process(measurement);
    }
}
