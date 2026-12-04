package com.vng.bm.debs2014.anomalydetection.model;

import com.google.gson.JsonObject;
import com.vng.bm.debs2014.anomalydetection.common.MedianContainer;
import com.vng.bm.debs2014.common.thrift.TMeasurement;
import org.apache.log4j.Logger;

import java.util.LinkedList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Sliding 1-hour (3600s) streaming anomaly detector preserving exact DEBS 2014 median comparison logic.
 */
public class AnomalyDetectionModel {

    public static final long SLIDING_WINDOW_SECONDS = 3600L;
    private static final Logger LOG = Logger.getLogger(AnomalyDetectionModel.class);

    public static final AnomalyDetectionModel INST = new AnomalyDetectionModel(json -> LOG.info(json.toString()));

    private final ConcurrentHashMap<String, LinkedList<TMeasurement>> plugMeasurements = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, MedianContainer> plugMedianContainers = new ConcurrentHashMap<>();
    private final MedianContainer globalMedianContainer = new MedianContainer();
    private final ConcurrentHashMap<Integer, ConcurrentHashMap<String, Double>> houseToMedians = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Integer, Double> housePercentage = new ConcurrentHashMap<>();
    private final Consumer<JsonObject> eventSink;

    public AnomalyDetectionModel(Consumer<JsonObject> eventSink) {
        this.eventSink = eventSink;
    }

    public void process(TMeasurement measurement) {
        String plugKey = measurement.houseId + "." + measurement.householdId + "." + measurement.plugId;
        MedianContainer plugMedianContainer = plugMedianContainers.computeIfAbsent(plugKey, k -> new MedianContainer());
        ConcurrentHashMap<String, Double> plugToMedian = houseToMedians.computeIfAbsent(measurement.houseId, k -> new ConcurrentHashMap<>());
        LinkedList<TMeasurement> measurementsQueue = plugMeasurements.computeIfAbsent(plugKey, k -> new LinkedList<>());

        synchronized (measurementsQueue) {
            while (true) {
                TMeasurement oldest = measurementsQueue.peek();
                if (oldest == null) {
                    break;
                }
                if (measurement.timestamp - oldest.timestamp > SLIDING_WINDOW_SECONDS) {
                    measurementsQueue.poll();
                    plugMedianContainer.delete(oldest.value);
                    globalMedianContainer.delete(oldest.value);
                } else {
                    break;
                }
            }
            measurementsQueue.add(measurement);
        }

        plugMedianContainer.add(measurement.value);
        globalMedianContainer.add(measurement.value);

        plugToMedian.put(plugKey, plugMedianContainer.findMedian());
        double globalMedian = globalMedianContainer.findMedian();

        int cntPlugGreaterThanGlobal = (int) plugToMedian.values().stream()
                .filter(plugMedian -> plugMedian > globalMedian)
                .count();
        int cntPlugInHouse = plugToMedian.size();

        Double percentage = (double) cntPlugGreaterThanGlobal / cntPlugInHouse * 100.0;
        housePercentage.compute(measurement.houseId, (key, oldPercentage) -> {
            if (!percentage.equals(oldPercentage)) {
                JsonObject log = new JsonObject();
                log.addProperty("houseId", measurement.houseId);
                log.addProperty("percentage", percentage);
                if (oldPercentage != null) {
                    log.addProperty("oldPercentage", oldPercentage);
                }
                log.addProperty("cntPlugGreaterThanGlobal", cntPlugGreaterThanGlobal);
                log.addProperty("cntPlugInHouse", cntPlugInHouse);
                log.addProperty("ts_stop", measurement.timestamp);
                eventSink.accept(log);
                return percentage;
            }
            return oldPercentage;
        });
    }
}
