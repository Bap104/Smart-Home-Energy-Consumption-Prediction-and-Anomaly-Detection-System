package com.vng.bm.debs2014.anomalydetection;

import com.google.gson.JsonObject;
import com.vng.bm.debs2014.anomalydetection.common.MedianContainer;
import com.vng.bm.debs2014.anomalydetection.model.AnomalyDetectionModel;
import com.vng.bm.debs2014.common.thrift.TMeasurement;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AnomalyDetectionTest {

    @Test
    void testMedianContainerAddDelete() {
        MedianContainer container = new MedianContainer();
        container.add(1.0);
        container.add(2.0);
        container.add(3.0);
        container.add(3.0);
        container.add(5.0);
        container.add(6.0);
        assertEquals(3.0, container.findMedian(), 1e-9);

        container.delete(6.0);
        assertEquals(3.0, container.findMedian(), 1e-9);
        container.delete(3.0);
        assertEquals(2.5, container.findMedian(), 1e-9);
        assertEquals(4, container.getSize());
    }

    @Test
    void testSlidingWindowAndPercentageChangeEvent() {
        List<JsonObject> events = new ArrayList<>();
        AnomalyDetectionModel model = new AnomalyDetectionModel(events::add);

        // Plug 1: 10.0 at t=1000
        model.process(new TMeasurement(1, 1000L, 10.0, true, 1, 0, 0));
        // Plug 2: 50.0 at t=1001 -> global median=30.0, plug 2 (50) > 30 -> 50%
        model.process(new TMeasurement(2, 1001L, 50.0, true, 2, 0, 0));
        // Plug 1 expires at t=4601 (4601 - 1000 = 3601 > 3600), replaced by 100.0 -> global median=(50+100)/2=75, plug 1 (100) > 75 -> 50%
        // Next Plug 2 gets 100.0 at t=4602 (expired 50.0) -> global=100, plug1=100, plug2=100 -> 0%
        model.process(new TMeasurement(3, 4601L, 100.0, true, 1, 0, 0));
        model.process(new TMeasurement(4, 4602L, 100.0, true, 2, 0, 0));

        assertFalse(events.isEmpty());
        JsonObject last = events.get(events.size() - 1);
        assertEquals(0, last.get("houseId").getAsInt());
        assertEquals(0.0, last.get("percentage").getAsDouble(), 1e-9);
        assertEquals(4602L, last.get("ts_stop").getAsLong());
    }
}
