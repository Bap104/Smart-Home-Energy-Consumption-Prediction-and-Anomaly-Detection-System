package com.vng.bm.debs2014.predictor.model;

import com.vng.bm.debs2014.common.redis.RedisClient;
import com.vng.bm.debs2014.common.thrift.THouseAvgMeasurement;
import com.vng.bm.debs2014.common.thrift.TPlugAvgMeasurement;
import com.vng.bm.debs2014.common.util.ConvertUtils;
import com.vng.bm.debs2014.common.util.KeyUtils;
import com.vng.bm.debs2014.common.util.MedianUtils;
import com.vng.bm.debs2014.predictor.notifier.HousePredictionNotifier;
import com.vng.bm.debs2014.predictor.notifier.PlugPredictionNotifier;
import redis.clients.jedis.Jedis;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * DEBS 2014 Weighted Average (WA) predictor using 30-day same-timeslot historical median.
 */
public class PredictionModel {

    public static final int HISTORY_DAYS = 30;
    public static final int HORIZON_SLICES = 2;

    private static final class Holder {
        private static final RedisClient REDIS_CLIENT = new RedisClient();
        private static final PredictionModel INST = new PredictionModel(
                keys -> {
                    try (Jedis jedis = REDIS_CLIENT.getResource()) {
                        return jedis.mget(keys);
                    }
                },
                msg -> HousePredictionNotifier.INST.send(msg),
                msg -> SaveModel.INST.saveHousePrediction(msg),
                msg -> PlugPredictionNotifier.INST.send(msg),
                msg -> SaveModel.INST.savePlugPrediction(msg)
        );
    }

    public static PredictionModel getInstance() {
        return Holder.INST;
    }

    private final Function<String[], List<String>> mgetFn;
    private final Consumer<THouseAvgMeasurement> housePublisher;
    private final Consumer<THouseAvgMeasurement> houseSaver;
    private final Consumer<TPlugAvgMeasurement> plugPublisher;
    private final Consumer<TPlugAvgMeasurement> plugSaver;

    public PredictionModel(
            Function<String[], List<String>> mgetFn,
            Consumer<THouseAvgMeasurement> housePublisher,
            Consumer<THouseAvgMeasurement> houseSaver,
            Consumer<TPlugAvgMeasurement> plugPublisher,
            Consumer<TPlugAvgMeasurement> plugSaver
    ) {
        this.mgetFn = mgetFn;
        this.housePublisher = housePublisher;
        this.houseSaver = houseSaver;
        this.plugPublisher = plugPublisher;
        this.plugSaver = plugSaver;
    }

    public static double computeForecast(double currentAvgLoad, Double historyMedian) {
        return historyMedian == null ? currentAvgLoad : (currentAvgLoad + historyMedian) / 2.0;
    }

    public static int computeNumSlicesPerDay(int windowSizeMinutes) {
        return (int) Math.ceil((double) TimeUnit.DAYS.toMinutes(1) / windowSizeMinutes);
    }

    public void predictHouse(THouseAvgMeasurement houseAvgMeasurement) {
        int numSlicesPerDay = computeNumSlicesPerDay(houseAvgMeasurement.windowSize);
        int targetSlice = houseAvgMeasurement.slice + HORIZON_SLICES;

        List<String> keys = new ArrayList<>(HISTORY_DAYS);
        for (int i = 1; i <= HISTORY_DAYS; i++) {
            keys.add(KeyUtils.buildHouseKey(
                    houseAvgMeasurement.windowSize,
                    houseAvgMeasurement.houseId,
                    targetSlice - i * numSlicesPerDay
            ));
        }

        Double median = fetchMedian(keys);
        double prediction = computeForecast(houseAvgMeasurement.avgLoad, median);

        THouseAvgMeasurement out = new THouseAvgMeasurement(houseAvgMeasurement)
                .setAvgLoad(prediction)
                .setSlice(targetSlice)
                .setStartTime((long) targetSlice * houseAvgMeasurement.windowSize * 60L);

        housePublisher.accept(out);
        houseSaver.accept(out);
    }

    public void predictPlug(TPlugAvgMeasurement plugAvgMeasurement) {
        int numSlicesPerDay = computeNumSlicesPerDay(plugAvgMeasurement.windowSize);
        int targetSlice = plugAvgMeasurement.slice + HORIZON_SLICES;

        List<String> keys = new ArrayList<>(HISTORY_DAYS);
        for (int i = 1; i <= HISTORY_DAYS; i++) {
            keys.add(KeyUtils.buildPlugKey(
                    plugAvgMeasurement.windowSize,
                    plugAvgMeasurement.houseId,
                    plugAvgMeasurement.householdId,
                    plugAvgMeasurement.plugId,
                    targetSlice - i * numSlicesPerDay
            ));
        }

        Double median = fetchMedian(keys);
        double prediction = computeForecast(plugAvgMeasurement.avgLoad, median);

        TPlugAvgMeasurement out = new TPlugAvgMeasurement(plugAvgMeasurement)
                .setAvgLoad(prediction)
                .setSlice(targetSlice)
                .setStartTime((long) targetSlice * plugAvgMeasurement.windowSize * 60L);

        plugPublisher.accept(out);
        plugSaver.accept(out);
    }

    private Double fetchMedian(List<String> keys) {
        List<String> raw = mgetFn.apply(keys.toArray(new String[0]));
        if (raw == null) {
            return null;
        }
        List<Double> values = raw.stream()
                .filter(Objects::nonNull)
                .map(ConvertUtils::toDouble)
                .collect(Collectors.toList());
        return MedianUtils.findMedian(values);
    }
}
