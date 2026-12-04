package com.vng.bm.debs2014.aggregator.model;

import com.vng.bm.debs2014.aggregator.notifier.HouseAvgMeasurementNotifier;
import com.vng.bm.debs2014.aggregator.notifier.PlugAvgMeasurementNotifier;
import com.vng.bm.debs2014.aggregator.thrift.TPlugKey;
import com.vng.bm.debs2014.aggregator.thrift.TState;
import com.vng.bm.debs2014.aggregator.thrift.TStateKey;
import com.vng.bm.debs2014.common.thrift.THouseAvgMeasurement;
import com.vng.bm.debs2014.common.thrift.TMeasurement;
import com.vng.bm.debs2014.common.thrift.TPlugAvgMeasurement;
import org.apache.log4j.Logger;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Aggregates measurements into 5-minute fixed windows preserving exact original slice and load formulas.
 */
public class AggregationModel {

    public static final int WINDOW_SIZE_MINUTES = 5;
    private static final Logger LOG = Logger.getLogger(AggregationModel.class);
    private static final class Holder {
        private static final AggregationModel INST = new AggregationModel(
                msg -> PlugAvgMeasurementNotifier.INST.send(msg),
                msg -> HouseAvgMeasurementNotifier.INST.send(msg),
                msg -> SaveModel.INST.savePlug(msg),
                msg -> SaveModel.INST.saveHouse(msg)
        );
    }

    public static AggregationModel getInstance() {
        return Holder.INST;
    }

    @FunctionalInterface
    public interface PlugPublisher {
        void publish(TPlugAvgMeasurement msg);
    }

    @FunctionalInterface
    public interface HousePublisher {
        void publish(THouseAvgMeasurement msg);
    }

    private final ConcurrentHashMap<TStateKey, TState> stateCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Integer, Set<TPlugKey>> houseIdToPlugKeys = new ConcurrentHashMap<>();

    private final PlugPublisher plugPublisher;
    private final HousePublisher housePublisher;
    private final PlugPublisher plugSaver;
    private final HousePublisher houseSaver;

    public AggregationModel(PlugPublisher plugPublisher, HousePublisher housePublisher,
                            PlugPublisher plugSaver, HousePublisher houseSaver) {
        this.plugPublisher = plugPublisher;
        this.housePublisher = housePublisher;
        this.plugSaver = plugSaver;
        this.houseSaver = houseSaver;
    }

    public static int computeSlice(long timestampSec, int windowSizeMinutes) {
        return (int) Math.floor((double) timestampSec / (windowSizeMinutes * 60));
    }

    public void process(TMeasurement measurement) {
        TPlugKey plugKey = new TPlugKey()
                .setHouseId(measurement.houseId)
                .setHouseholdId(measurement.householdId)
                .setPlugId(measurement.plugId);
        houseIdToPlugKeys.computeIfAbsent(measurement.houseId, k -> ConcurrentHashMap.newKeySet()).add(plugKey);

        int slice = computeSlice(measurement.timestamp, WINDOW_SIZE_MINUTES);
        long startTime = (long) slice * WINDOW_SIZE_MINUTES * 60L;

        TStateKey stateKey = new TStateKey()
                .setPlugId(measurement.plugId)
                .setHouseholdId(measurement.householdId)
                .setHouseId(measurement.houseId)
                .setSlice(slice);

        // Atomic per-key update preserves exact avgLoad = sumLoad / count without race conditions
        TState updatedState = stateCache.compute(stateKey, (k, existing) -> {
            double sum = existing == null ? measurement.value : existing.sumLoad + measurement.value;
            int count = existing == null ? 1 : existing.count + 1;
            return new TState()
                    .setSumLoad(sum)
                    .setCount(count)
                    .setStartTime(startTime)
                    .setAvgLoad(sum / count);
        });

        TPlugAvgMeasurement plugAvgMeasurement = new TPlugAvgMeasurement()
                .setHouseId(stateKey.houseId)
                .setHouseholdId(stateKey.householdId)
                .setPlugId(stateKey.plugId)
                .setSlice(stateKey.slice)
                .setAvgLoad(updatedState.avgLoad)
                .setStartTime(updatedState.startTime)
                .setWindowSize(WINDOW_SIZE_MINUTES);

        plugPublisher.publish(plugAvgMeasurement);
        LOG.info("Sent plug avg measurement\t" + plugAvgMeasurement);
        plugSaver.publish(plugAvgMeasurement);

        double houseAvgLoad = 0.0;
        Set<TPlugKey> plugKeysInHouse = houseIdToPlugKeys.get(plugAvgMeasurement.houseId);
        if (plugKeysInHouse != null) {
            for (TPlugKey plugKeyInHouse : plugKeysInHouse) {
                TState stateInHouse = stateCache.get(
                        new TStateKey()
                                .setHouseId(plugKeyInHouse.houseId)
                                .setHouseholdId(plugKeyInHouse.householdId)
                                .setPlugId(plugKeyInHouse.plugId)
                                .setSlice(plugAvgMeasurement.slice)
                );
                if (stateInHouse != null) {
                    houseAvgLoad += stateInHouse.avgLoad;
                }
            }
        }

        THouseAvgMeasurement houseAvgMeasurement = new THouseAvgMeasurement()
                .setHouseId(plugAvgMeasurement.houseId)
                .setSlice(plugAvgMeasurement.slice)
                .setAvgLoad(houseAvgLoad)
                .setStartTime(plugAvgMeasurement.startTime)
                .setWindowSize(WINDOW_SIZE_MINUTES);

        housePublisher.publish(houseAvgMeasurement);
        LOG.info("Sent house avg measurement\t" + houseAvgMeasurement);
        houseSaver.publish(houseAvgMeasurement);
    }
}
