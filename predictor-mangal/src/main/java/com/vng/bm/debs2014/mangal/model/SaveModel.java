package com.vng.bm.debs2014.mangal.model;

import com.vng.bm.debs2014.common.batch.SaveWorker;
import com.vng.bm.debs2014.common.sql.SqlDao;
import com.vng.bm.debs2014.common.thrift.THouseAvgMeasurement;
import com.vng.bm.debs2014.common.util.KeyUtils;

import java.sql.Timestamp;
import java.util.concurrent.TimeUnit;

public class SaveModel {

    public static final SaveModel INST = new SaveModel();

    public record HousePredictionWithWeight(THouseAvgMeasurement measurement, Double weight) {
    }

    private final SqlDao sqlDao = new SqlDao();
    private final SaveWorker<HousePredictionWithWeight> saveHousePredictionWorker;

    private SaveModel() {
        saveHousePredictionWorker = new SaveWorker<>("SaveMangalHousePredictionWorker") {
            @Override
            protected long persist(HousePredictionWithWeight item) {
                THouseAvgMeasurement m = item.measurement();
                return sqlDao.insert(
                        "insert into house_pred_mangal(window_size, house_id, slice, start_time, avg_load, updated_at, weight) values (?, ?, ?, ?, ?, ?, ?)"
                                + " on duplicate key update avg_load = values(avg_load), updated_at = values(updated_at), weight = values(weight)",
                        false,
                        m.windowSize,
                        m.houseId,
                        m.slice,
                        new Timestamp(m.startTime * 1000L),
                        m.avgLoad,
                        new Timestamp(System.currentTimeMillis()),
                        item.weight()
                );
            }
        };

        saveHousePredictionWorker.start(0, 15, TimeUnit.SECONDS);
    }

    public void saveHousePrediction(THouseAvgMeasurement houseAvgMeasurement, Double weight) {
        saveHousePredictionWorker.put(
                KeyUtils.buildHouseKey(houseAvgMeasurement.windowSize, houseAvgMeasurement.houseId, houseAvgMeasurement.slice),
                new HousePredictionWithWeight(houseAvgMeasurement, weight)
        );
    }
}
