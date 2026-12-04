package com.vng.bm.debs2014.mangal.model;

import com.vng.bm.debs2014.common.redis.RedisClient;
import com.vng.bm.debs2014.common.thrift.THouseAvgMeasurement;
import com.vng.bm.debs2014.common.util.ConvertUtils;
import com.vng.bm.debs2014.common.util.KeyUtils;
import com.vng.bm.debs2014.common.util.MedianUtils;
import redis.clients.jedis.Jedis;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Mangal Adaptive Weighted Average (WA+) predictor preserving exact weight update and bounds.
 */
public class PredictionModel {

    public static final double INITIAL_WEIGHT = 0.5;
    public static final double LAMBDA = 2.0;
    public static final int HISTORY_DAYS = 30;
    public static final int HORIZON_SLICES = 2;

    public static class WeightState {
        public final double currentAvg;
        public final double historyMedian;
        public final double weight;

        public WeightState(double currentAvg, double historyMedian, double weight) {
            this.currentAvg = currentAvg;
            this.historyMedian = historyMedian;
            this.weight = weight;
        }
    }

    private static final class Holder {
        private static final RedisClient REDIS_CLIENT = new RedisClient();
        private static final PredictionModel INST = new PredictionModel(
                keys -> {
                    try (Jedis jedis = REDIS_CLIENT.getResource()) {
                        return jedis.mget(keys);
                    }
                },
                (msg, weight) -> SaveModel.INST.saveHousePrediction(msg, weight)
        );
    }

    public static PredictionModel getInstance() {
        return Holder.INST;
    }

    private final ConcurrentHashMap<String, WeightState> weightMap = new ConcurrentHashMap<>();
    private final Function<String[], List<String>> mgetFn;
    private final BiConsumer<THouseAvgMeasurement, Double> saver;

    public PredictionModel(
            Function<String[], List<String>> mgetFn,
            BiConsumer<THouseAvgMeasurement, Double> saver
    ) {
        this.mgetFn = mgetFn;
        this.saver = saver;
    }

    public static double adaptWeight(double actualLoad, double currentAvg, double historyMedian, double weight) {
        double numerator = weight * LAMBDA - (actualLoad - currentAvg) * (historyMedian - currentAvg);
        double denominator = LAMBDA + Math.pow(historyMedian - currentAvg, 2);
        return Math.max(0.0, Math.min(1.0, numerator / denominator));
    }

    public void predictHouse(THouseAvgMeasurement houseAvgMeasurement) {
        int numSlicesPerDay = (int) Math.ceil((double) TimeUnit.DAYS.toMinutes(1) / houseAvgMeasurement.windowSize);
        int targetSlice = houseAvgMeasurement.slice + HORIZON_SLICES;

        List<String> keys = new ArrayList<>(HISTORY_DAYS);
        for (int i = 1; i <= HISTORY_DAYS; i++) {
            keys.add(KeyUtils.buildHouseKey(
                    houseAvgMeasurement.windowSize,
                    houseAvgMeasurement.houseId,
                    targetSlice - i * numSlicesPerDay
            ));
        }

        List<String> rs = mgetFn.apply(keys.toArray(new String[0]));
        List<Double> values = rs == null ? List.of() : rs.stream()
                .filter(Objects::nonNull)
                .map(ConvertUtils::toDouble)
                .collect(Collectors.toList());

        Double historyMedian = MedianUtils.findMedian(values);

        double prediction;
        Double weight = null;

        if (historyMedian == null) {
            prediction = houseAvgMeasurement.avgLoad;
        } else {
            String prevKey = KeyUtils.buildHouseKey(
                    houseAvgMeasurement.windowSize,
                    houseAvgMeasurement.houseId,
                    houseAvgMeasurement.slice - HORIZON_SLICES
            );
            WeightState prev = weightMap.get(prevKey);
            if (prev != null) {
                weight = adaptWeight(houseAvgMeasurement.avgLoad, prev.currentAvg, prev.historyMedian, prev.weight);
            } else {
                weight = INITIAL_WEIGHT;
            }

            String currKey = KeyUtils.buildHouseKey(
                    houseAvgMeasurement.windowSize,
                    houseAvgMeasurement.houseId,
                    houseAvgMeasurement.slice
            );
            weightMap.put(currKey, new WeightState(houseAvgMeasurement.avgLoad, historyMedian, weight));

            prediction = weight * historyMedian + (1.0 - weight) * houseAvgMeasurement.avgLoad;
        }

        THouseAvgMeasurement out = new THouseAvgMeasurement(houseAvgMeasurement)
                .setAvgLoad(prediction)
                .setSlice(targetSlice)
                .setStartTime((long) targetSlice * houseAvgMeasurement.windowSize * 60L);

        saver.accept(out, weight);
    }
}
