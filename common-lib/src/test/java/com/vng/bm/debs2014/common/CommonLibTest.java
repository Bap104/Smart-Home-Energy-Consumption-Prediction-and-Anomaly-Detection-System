package com.vng.bm.debs2014.common;

import com.vng.bm.debs2014.common.config.AppConfig;
import com.vng.bm.debs2014.common.thrift.THouseAvgMeasurement;
import com.vng.bm.debs2014.common.thrift.TMeasurement;
import com.vng.bm.debs2014.common.thrift.TPlugAvgMeasurement;
import com.vng.bm.debs2014.common.thrift.ThriftCodec;
import com.vng.bm.debs2014.common.util.ConvertUtils;
import com.vng.bm.debs2014.common.util.KeyUtils;
import com.vng.bm.debs2014.common.util.MedianUtils;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class CommonLibTest {

    @Test
    void testRedisKeysMatchOriginalConvention() {
        assertEquals("house/window_size:5:house_id:0:slice:4593288",
                KeyUtils.buildHouseKey(5, 0, 4593288));
        assertEquals("plug/window_size:5:house_id:0:household_id:1:plug_id:11:slice:4593288",
                KeyUtils.buildPlugKey(5, 0, 1, 11, 4593288));
    }

    @Test
    void testMedianUtils() {
        assertNull(MedianUtils.findMedian(Collections.emptyList()));
        assertEquals(42.5, MedianUtils.findMedian(Collections.singletonList(42.5)));
        assertEquals(3.0, MedianUtils.findMedian(Arrays.asList(5.0, 1.0, 3.0)));
        assertEquals(2.5, MedianUtils.findMedian(Arrays.asList(4.0, 1.0, 3.0, 2.0)));
    }

    @Test
    void testConvertUtils() {
        assertEquals(123L, ConvertUtils.toLong(" 123 "));
        assertEquals(0L, ConvertUtils.toLong(null));
        assertEquals(0L, ConvertUtils.toLong("bad"));
        assertEquals(19.927, ConvertUtils.toDouble("19.927"), 1e-9);
        assertEquals(0.0, ConvertUtils.toDouble(null));
        assertEquals("", ConvertUtils.asString(null));
        assertEquals("12.5", ConvertUtils.asString(12.5));
    }

    @Test
    void testThriftRoundTrip() throws Exception {
        TMeasurement m = new TMeasurement(10L, 1377986401L, 19.927, true, 11, 0, 0);
        byte[] bytes = ThriftCodec.serialize(m);
        TMeasurement decoded = ThriftCodec.deserialize(bytes, TMeasurement::new);
        assertEquals(m, decoded);

        TPlugAvgMeasurement pm = new TPlugAvgMeasurement(11, 0, 0, 4593288, 19.5, 1377986400L, 5);
        assertEquals(pm, ThriftCodec.deserialize(ThriftCodec.serialize(pm), TPlugAvgMeasurement::new));

        THouseAvgMeasurement hm = new THouseAvgMeasurement(0, 4593288, 120.5, 1377986400L, 5);
        assertEquals(hm, ThriftCodec.deserialize(ThriftCodec.serialize(hm), THouseAvgMeasurement::new));
    }

    @Test
    void testBuildJdbcUrlFromSysProps() {
        System.setProperty("db.host", "mysql");
        System.setProperty("db.port", "3306");
        System.setProperty("db.name", "smarthome_viethoang");
        try {
            String url = AppConfig.buildJdbcUrl();
            assertTrue(url.startsWith("jdbc:mysql://mysql:3306/smarthome_viethoang?"));
            assertTrue(url.contains("serverTimezone=UTC"));
        } finally {
            System.clearProperty("db.host");
            System.clearProperty("db.port");
            System.clearProperty("db.name");
        }
    }
}
