package com.vng.bm.debs2014.predictor.model;

import com.vng.bm.debs2014.common.batch.SaveWorker;
import com.vng.bm.debs2014.common.sql.SqlDao;
import com.vng.bm.debs2014.common.thrift.THouseAvgMeasurement;
import com.vng.bm.debs2014.common.thrift.TPlugAvgMeasurement;
import com.vng.bm.debs2014.common.util.KeyUtils;

import java.sql.Timestamp;
import java.util.concurrent.TimeUnit;

public class SaveModel {

    public static final SaveModel INST = new SaveModel();

    private final SqlDao sqlDao = new SqlDao();
    private final SaveWorker<THouseAvgMeasurement> saveHousePredictionWorker;
    private final SaveWorker<TPlugAvgMeasurement> savePlugPredictionWorker;

    private SaveModel() {
        saveHousePredictionWorker = new SaveWorker<>("SaveHousePredictionWorker") {
            @Override
            protected long persist(THouseAvgMeasurement house) {
                return sqlDao.insert(
                        "insert into house_pred_debs2014(window_size, house_id, slice, start_time, avg_load, updated_at) values (?, ?, ?, ?, ?, ?)"
                                + " on duplicate key update avg_load = values(avg_load), updated_at = values(updated_at)",
                        false,
                        house.windowSize,
                        house.houseId,
                        house.slice,
                        new Timestamp(house.startTime * 1000L),
                        house.avgLoad,
                        new Timestamp(System.currentTimeMillis())
                );
            }
        };

        savePlugPredictionWorker = new SaveWorker<>("SavePlugPredictionWorker") {
            @Override
            protected long persist(TPlugAvgMeasurement plug) {
                return sqlDao.insert(
                        "insert into plug_pred_debs2014(window_size, house_id, household_id, plug_id, start_time, slice, avg_load, updated_at) values (?, ?, ?, ?, ?, ?, ?, ?)"
                                + " on duplicate key update avg_load = values(avg_load), updated_at = values(updated_at)",
                        false,
                        plug.windowSize,
                        plug.houseId,
                        plug.householdId,
                        plug.plugId,
                        new Timestamp(plug.startTime * 1000L),
                        plug.slice,
                        plug.avgLoad,
                        new Timestamp(System.currentTimeMillis())
                );
            }
        };

        saveHousePredictionWorker.start(0, 15, TimeUnit.SECONDS);
        savePlugPredictionWorker.start(0, 15, TimeUnit.SECONDS);
    }

    public void saveHousePrediction(THouseAvgMeasurement houseAvgMeasurement) {
        saveHousePredictionWorker.put(
                KeyUtils.buildHouseKey(houseAvgMeasurement.windowSize, houseAvgMeasurement.houseId, houseAvgMeasurement.slice),
                houseAvgMeasurement
        );
    }

    public void savePlugPrediction(TPlugAvgMeasurement plugAvgMeasurement) {
        savePlugPredictionWorker.put(
                KeyUtils.buildPlugKey(plugAvgMeasurement.windowSize, plugAvgMeasurement.houseId,
                        plugAvgMeasurement.householdId, plugAvgMeasurement.plugId, plugAvgMeasurement.slice),
                plugAvgMeasurement
        );
    }
}
