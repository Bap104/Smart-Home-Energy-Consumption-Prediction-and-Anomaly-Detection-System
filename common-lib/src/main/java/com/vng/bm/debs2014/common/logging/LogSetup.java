package com.vng.bm.debs2014.common.logging;

import com.vng.bm.debs2014.common.config.AppConfig;
import org.apache.log4j.ConsoleAppender;
import org.apache.log4j.Logger;
import org.apache.log4j.PatternLayout;
import org.apache.log4j.RollingFileAppender;

import java.io.File;
import java.io.IOException;

/**
 * Configures Log4j to output to both stdout and a rotating file under LOG_DIR.
 */
public final class LogSetup {

    private static volatile boolean initialized = false;

    private LogSetup() {
    }

    public static synchronized void init(String serviceName) {
        if (initialized) {
            return;
        }
        Logger root = Logger.getRootLogger();
        root.removeAllAppenders();
        PatternLayout layout = new PatternLayout("%d{yyyy-MM-dd HH:mm:ss} [%t] %-5p %c{1} - %m%n");
        root.addAppender(new ConsoleAppender(layout));

        String logDir = AppConfig.get("LOG_DIR", "log.dir", "logs");
        File dir = new File(logDir);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        String logFile = new File(dir, serviceName + ".log").getPath();
        try {
            RollingFileAppender fileAppender = new RollingFileAppender(layout, logFile, true);
            fileAppender.setMaxFileSize("20MB");
            fileAppender.setMaxBackupIndex(5);
            root.addAppender(fileAppender);
        } catch (IOException e) {
            System.err.println("[LogSetup] Could not initialize file appender at " + logFile + ": " + e.getMessage());
        }
        initialized = true;
    }

    public static Logger getLogger(Class<?> clazz) {
        return Logger.getLogger(clazz);
    }
}
