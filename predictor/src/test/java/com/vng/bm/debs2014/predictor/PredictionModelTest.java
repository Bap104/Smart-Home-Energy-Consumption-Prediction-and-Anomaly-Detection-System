package com.vng.bm.debs2014.predictor;

import com.vng.bm.debs2014.common.thrift.THouseAvgMeasurement;
import com.vng.bm.debs2014.common.thrift.TPlugAvgMeasurement;
import com.vng.bm.debs2014.predictor.model.PredictionModel;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PredictionModelTest {

    @Test
    void testFallbackWhenNoHistory() {
        List<THouseAvgMeasurement> published = new ArrayList<>();
        List<THouseAvgMeasurement> saved = new ArrayList<>();

        PredictionModel model = new PredictionModel(
                keys -> {
                    assertEquals(30, keys.length);
                    return Collections.nCopies(keys.length, null);
                },
                published::add,
                saved::add,
                p -> {},
                p -> {}
        );

        model.predictHouse(new THouseAvgMeasurement(0, 4593288, 250.0, 4593288L * 300L, 5));
        assertEquals(1, published.size());
        assertEquals(4593290, published.get(0).slice);
        assertEquals(4593290L * 300L, published.get(0).startTime);
        assertEquals(250.0, published.get(0).avgLoad, 1e-9);
    }

    @Test
    void testWeightedAverageWith30DayHistoryMedian() {
        List<TPlugAvgMeasurement> published = new ArrayList<>();
        PredictionModel model = new PredictionModel(
                keys -> {
                    // Verify slice+2 - i*288 key construction
                    assertTrue(keys[0].endsWith(":slice:4593002"));
                    assertTrue(keys[29].endsWith(":slice:4584650"));
                    List<String> vals = new ArrayList<>(Collections.nCopies(keys.length, null));
                    vals.set(0, "100.0");
                    vals.set(1, "200.0");
                    vals.set(2, "300.0");
                    return vals; // median = 200.0
                },
                h -> {},
                h -> {},
                published::add,
                p -> {}
        );

        model.predictPlug(new TPlugAvgMeasurement(11, 0, 0, 4593288, 300.0, 4593288L * 300L, 5));
        assertEquals(1, published.size());
        // (300.0 + 200.0) / 2 = 250.0
        assertEquals(250.0, published.get(0).avgLoad, 1e-9);
        assertEquals(4593290, published.get(0).slice);
    }
}
