package com.vng.bm.debs2014.mangal;

import com.vng.bm.debs2014.common.thrift.THouseAvgMeasurement;
import com.vng.bm.debs2014.mangal.model.PredictionModel;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MangalPredictionModelTest {

    @Test
    void testAdaptWeightFormulaAndClamping() {
        double w = PredictionModel.adaptWeight(120.0, 100.0, 150.0, 0.5);
        double expected = (0.5 * 2.0 - (120.0 - 100.0) * (150.0 - 100.0)) / (2.0 + Math.pow(50.0, 2));
        assertEquals(Math.max(0.0, Math.min(1.0, expected)), w, 1e-12);
        assertEquals(0.0, w, 1e-12); // clamped at 0

        double wHigh = PredictionModel.adaptWeight(200.0, 100.0, 50.0, 0.9);
        assertTrue(wHigh >= 0.0 && wHigh <= 1.0);
    }

    @Test
    void testNullMedianThenAdaptiveWeightTransition() {
        List<THouseAvgMeasurement> saved = new ArrayList<>();
        List<Double> weights = new ArrayList<>();

        // Step 1: no history -> prediction = avgLoad, weight = null
        PredictionModel noHistModel = new PredictionModel(
                keys -> Collections.nCopies(keys.length, null),
                (m, w) -> { saved.add(m); weights.add(w); }
        );
        noHistModel.predictHouse(new THouseAvgMeasurement(0, 10, 100.0, 3000L, 5));
        assertEquals(100.0, saved.get(0).avgLoad, 1e-9);
        assertNull(weights.get(0));
        assertEquals(12, saved.get(0).slice);

        // Step 2: with history median = 200.0
        saved.clear();
        weights.clear();
        PredictionModel histModel = new PredictionModel(
                keys -> {
                    List<String> vals = new ArrayList<>(Collections.nCopies(keys.length, null));
                    vals.set(0, "200.0");
                    return vals;
                },
                (m, w) -> { saved.add(m); weights.add(w); }
        );

        // Slice 10: no slice 8 state -> INITIAL_WEIGHT = 0.5 -> 0.5*200 + 0.5*100 = 150.0
        histModel.predictHouse(new THouseAvgMeasurement(0, 10, 100.0, 3000L, 5));
        assertEquals(0.5, weights.get(0), 1e-9);
        assertEquals(150.0, saved.get(0).avgLoad, 1e-9);

        // Slice 12: uses slice 10 state (currentAvg=100, historyMedian=200, weight=0.5)
        histModel.predictHouse(new THouseAvgMeasurement(0, 12, 180.0, 3600L, 5));
        double expectedWeight = PredictionModel.adaptWeight(180.0, 100.0, 200.0, 0.5);
        assertEquals(expectedWeight, weights.get(1), 1e-9);
        assertEquals(expectedWeight * 200.0 + (1.0 - expectedWeight) * 180.0, saved.get(1).avgLoad, 1e-9);
    }
}
