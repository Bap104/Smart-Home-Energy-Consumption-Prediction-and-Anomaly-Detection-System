package com.vng.bm.debs2014.aggregator.model;

import com.vng.bm.debs2014.common.batch.SaveWorker;
import com.vng.bm.debs2014.common.redis.RedisClient;
import com.vng.bm.debs2014.common.sql.SqlDao;
import com.vng.bm.debs2014.common.thrift.THouseAvgMeasurement;
import com.vng.bm.debs2014.common.thrift.TPlugAvgMeasurement;
import com.vng.bm.debs2014.common.util.ConvertUtils;
import com.vng.bm.debs2014.common.util.KeyUtils;
import redis.clients.jedis.Jedis;

import java.sql.Timestamp;
import java.util.concurrent.TimeUnit;

/**
 * Batch-persists aggregated 5-minute windows every 15 seconds into Redis and MySQL.
 */
public class SaveModel {

    public static final SaveModel INST = new SaveModel();

    private final SqlDao sqlDao = new SqlDao();
    private final RedisClient redisClient = new RedisClient();
    private final SaveWorker<THouseAvgMeasurement> saveHouseWorker;
    private final SaveWorker<TPlugAvgMeasurement> savePlugWorker;

    private SaveModel() {
        saveHouseWorker = new SaveWorker<>("SaveHouseWorker") {
            @Override
            protected long persist(THouseAvgMeasurement house) {
                try (Jedis jedis = redisClient.getResource()) {
                    jedis.set(
                            KeyUtils.buildHouseKey(house.windowSize, house.houseId, house.slice),
                            ConvertUtils.asString(house.avgLoad)
                    );
                }
                return sqlDao.insert(
                        "insert into house(window_size, house_id, slice, start_time, avg_load, updated_at) values (?, ?, ?, ?, ?, ?)"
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

        savePlugWorker = new SaveWorker<>("SavePlugWorker") {
            @Override
            protected long persist(TPlugAvgMeasurement plug) {
                try (Jedis jedis = redisClient.getResource()) {
                    jedis.set(
                            KeyUtils.buildPlugKey(plug.windowSize, plug.houseId, plug.householdId, plug.plugId, plug.slice),
                            ConvertUtils.asString(plug.avgLoad)
                    );
                }
                return sqlDao.insert(
                        "insert into plug(window_size, house_id, household_id, plug_id, start_time, slice, avg_load, updated_at) values (?, ?, ?, ?, ?, ?, ?, ?)"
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

        saveHouseWorker.start(0, 15, TimeUnit.SECONDS);
        savePlugWorker.start(0, 15, TimeUnit.SECONDS);
    }

    public void saveHouse(THouseAvgMeasurement houseAvgMeasurement) {
        saveHouseWorker.put(
                KeyUtils.buildHouseKey(houseAvgMeasurement.windowSize, houseAvgMeasurement.houseId, houseAvgMeasurement.slice),
                houseAvgMeasurement
        );
    }

    public void savePlug(TPlugAvgMeasurement plugAvgMeasurement) {
        savePlugWorker.put(
                KeyUtils.buildPlugKey(plugAvgMeasurement.windowSize, plugAvgMeasurement.houseId,
                        plugAvgMeasurement.householdId, plugAvgMeasurement.plugId, plugAvgMeasurement.slice),
                plugAvgMeasurement
        );
    }
}
