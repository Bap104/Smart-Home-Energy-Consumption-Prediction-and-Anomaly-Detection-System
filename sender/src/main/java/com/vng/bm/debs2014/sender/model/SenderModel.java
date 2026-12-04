package com.vng.bm.debs2014.sender.model;

import com.vng.bm.debs2014.common.config.AppConfig;
import com.vng.bm.debs2014.common.sql.SqlDao;
import com.vng.bm.debs2014.common.thrift.TMeasurement;
import com.vng.bm.debs2014.common.util.ConvertUtils;
import com.vng.bm.debs2014.sender.notifier.MeasurementNotifier;
import org.apache.log4j.Logger;

import java.io.File;
import java.io.FileWriter;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Streams CSV measurements from house-0.csv preserving exact checkpoint, filtering, and speedup timing.
 */
public class SenderModel {

    private static final Logger LOG = Logger.getLogger(SenderModel.class);

    private final SqlDao sqlDao;
    private final MeasurementNotifier notifier;
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(32);
    private final ScheduledExecutorService checkpointTimer = Executors.newSingleThreadScheduledExecutor();
    private final Semaphore semaphore = new Semaphore(1_000_000);
    private final AtomicLong checkpoint = new AtomicLong(0L);
    private final AtomicLong sentCount = new AtomicLong(0L);

    public SenderModel() {
        this.sqlDao = new SqlDao();
        this.notifier = new MeasurementNotifier();
        long checkpointValue = ConvertUtils.toLong(sqlDao.executeScalar("select value from config where id = ?", "checkpoint"));
        this.checkpoint.set(checkpointValue);
    }

    public static TMeasurement parseCsvLine(String line) {
        if (line == null || line.isBlank()) {
            return null;
        }
        String[] parts = line.split(",");
        if (parts.length < 7) {
            throw new IllegalArgumentException("Malformed CSV row (expected 7 columns): " + line);
        }
        TMeasurement measurement = new TMeasurement();
        measurement.setId(Long.parseLong(parts[0].trim()));
        measurement.setTimestamp(Long.parseLong(parts[1].trim()));
        measurement.setValue(Double.parseDouble(parts[2].trim()));
        measurement.setProperty(Objects.equals(parts[3].trim(), "1"));
        measurement.setPlugId(Integer.parseInt(parts[4].trim()));
        measurement.setHouseholdId(Integer.parseInt(parts[5].trim()));
        measurement.setHouseId(Integer.parseInt(parts[6].trim()));
        return measurement;
    }

    public static long computeSleepMs(long measurementTsSec, long timestampDeltaMs, long currentTimeMs, double speedup) {
        long sleepMs = Math.max(0L, measurementTsSec * 1000L - (currentTimeMs - timestampDeltaMs));
        if (speedup > 0) {
            return (long) (sleepMs / speedup);
        }
        return 0L;
    }

    private void persistCheckpointAndStatus(String filePath, long fileSize, double speedup, boolean running, boolean finished) {
        long cp = checkpoint.get();
        sqlDao.update("update config set value = ? where id = ?", String.valueOf(cp), "checkpoint");
        writeStatusFile(filePath, fileSize, speedup, cp, running, finished);
    }

    private void writeStatusFile(String filePath, long fileSize, double speedup, long cp, boolean running, boolean finished) {
        String logDir = AppConfig.get("LOG_DIR", "log.dir", "logs");
        File dir = new File(logDir);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        File statusFile = new File(dir, "sender-status.json");
        String json = String.format(
                "{\"running\":%s,\"finished\":%s,\"speedup\":%s,\"checkpoint\":%d,\"fileSize\":%d,\"sentCount\":%d,\"filePath\":\"%s\",\"updatedAt\":\"%s\"}%n",
                running,
                finished,
                speedup,
                cp,
                fileSize,
                sentCount.get(),
                filePath.replace("\\", "\\\\").replace("\"", "\\\""),
                Instant.now().toString()
        );
        try (FileWriter fw = new FileWriter(statusFile, StandardCharsets.UTF_8, false)) {
            fw.write(json);
        } catch (Exception e) {
            LOG.warn("Failed to write sender status file: " + e.getMessage());
        }
    }

    public void processFile() {
        String filePath = AppConfig.get("DEBS_DATA_FILE", "debs.file", "data/house-0.csv");
        double speedup = AppConfig.getDouble("DEBS_SPEEDUP", "debs.speedup", 1.0);
        File csvFile = new File(filePath);
        long fileSize = csvFile.exists() ? csvFile.length() : 0L;

        checkpointTimer.scheduleAtFixedRate(
                () -> persistCheckpointAndStatus(filePath, fileSize, speedup, true, false),
                1, 1, TimeUnit.SECONDS
        );

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            persistCheckpointAndStatus(filePath, fileSize, speedup, false, false);
            checkpointTimer.shutdownNow();
            scheduler.shutdownNow();
            sqlDao.close();
        }));

        boolean firstMeasurement = true;
        long timestampDelta = 0L;

        try (RandomAccessFile file = new RandomAccessFile(filePath, "r")) {
            long startOffset = checkpoint.get();
            if (startOffset > 0 && startOffset <= file.length()) {
                file.seek(startOffset);
            } else if (startOffset > file.length()) {
                LOG.warn("Checkpoint " + startOffset + " exceeds file length " + file.length() + "; clamping to EOF.");
                file.seek(file.length());
            }
            LOG.info("CHECKPOINT\t" + checkpoint.get() + "\tSPEEDUP\t" + speedup + "\tFILE\t" + filePath);

            String line;
            while ((line = file.readLine()) != null) {
                long fp = file.getFilePointer();
                TMeasurement measurement;
                try {
                    measurement = parseCsvLine(line);
                } catch (Exception parseEx) {
                    LOG.warn("Skipping malformed CSV line at offset " + fp + ": " + parseEx.getMessage());
                    continue;
                }
                if (measurement == null) {
                    continue;
                }

                if (firstMeasurement) {
                    timestampDelta = System.currentTimeMillis() - measurement.timestamp * 1000L;
                    firstMeasurement = false;
                }

                if (!measurement.property) {
                    continue;
                }

                long sleepMs = computeSleepMs(measurement.timestamp, timestampDelta, System.currentTimeMillis(), speedup);
                semaphore.acquire();
                scheduler.schedule(() -> {
                    try {
                        notifier.send(measurement);
                        sentCount.incrementAndGet();
                        checkpoint.accumulateAndGet(fp, Math::max);
                    } finally {
                        semaphore.release();
                    }
                }, sleepMs, TimeUnit.MILLISECONDS);
            }

            scheduler.shutdown();
            // Wait for remaining scheduled tasks to complete
            //noinspection ResultOfMethodCallIgnored
            scheduler.awaitTermination(24, TimeUnit.HOURS);
            persistCheckpointAndStatus(filePath, fileSize, speedup, false, true);
            LOG.info("Finished streaming file. Total sent=" + sentCount.get() + ", final checkpoint=" + checkpoint.get());
        } catch (Exception e) {
            LOG.error("Sender error: " + e.getMessage(), e);
            persistCheckpointAndStatus(filePath, fileSize, speedup, false, false);
        } finally {
            checkpointTimer.shutdownNow();
        }
    }
}
