package com.vng.bm.debs2014.aggregator;

import com.vng.bm.debs2014.aggregator.model.AggregationModel;
import com.vng.bm.debs2014.common.thrift.THouseAvgMeasurement;
import com.vng.bm.debs2014.common.thrift.TMeasurement;
import com.vng.bm.debs2014.common.thrift.TPlugAvgMeasurement;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AggregationModelTest {

    @Test
    void testSliceCalculation() {
        assertEquals(4593288, AggregationModel.computeSlice(1377986401L, 5));
        assertEquals(4593288, AggregationModel.computeSlice(1377986699L, 5));
        assertEquals(4593289, AggregationModel.computeSlice(1377986700L, 5));
    }

    @Test
    void testPlugAndHouseAveraging() {
        List<TPlugAvgMeasurement> plugs = new ArrayList<>();
        List<THouseAvgMeasurement> houses = new ArrayList<>();
        AggregationModel model = new AggregationModel(plugs::add, houses::add, plugs::add, houses::add);

        model.process(new TMeasurement(1, 1377986401L, 10.0, true, 1, 0, 0));
        model.process(new TMeasurement(2, 1377986405L, 20.0, true, 1, 0, 0));
        model.process(new TMeasurement(3, 1377986410L, 30.0, true, 2, 0, 0));

        // 3rd plug event: plug 1 avg = 15.0, plug 2 avg = 30.0 -> house avg = 45.0
        THouseAvgMeasurement latestHouse = houses.get(houses.size() - 1);
        assertEquals(4593288, latestHouse.slice);
        assertEquals(4593288L * 300L, latestHouse.startTime);
        assertEquals(5, latestHouse.windowSize);
        assertEquals(45.0, latestHouse.avgLoad, 1e-9);
    }
}
