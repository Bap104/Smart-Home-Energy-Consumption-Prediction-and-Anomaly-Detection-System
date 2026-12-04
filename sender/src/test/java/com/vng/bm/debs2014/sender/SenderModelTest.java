package com.vng.bm.debs2014.sender;

import com.vng.bm.debs2014.common.thrift.TMeasurement;
import com.vng.bm.debs2014.sender.model.SenderModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SenderModelTest {

    @Test
    void testParseProperty1AndProperty0() {
        TMeasurement m1 = SenderModel.parseCsvLine("2,1377986401,19.927,1,11,0,0");
        assertNotNull(m1);
        assertEquals(2L, m1.id);
        assertEquals(1377986401L, m1.timestamp);
        assertEquals(19.927, m1.value, 1e-9);
        assertTrue(m1.property);
        assertEquals(11, m1.plugId);
        assertEquals(0, m1.householdId);
        assertEquals(0, m1.houseId);

        TMeasurement m0 = SenderModel.parseCsvLine("1,1377986401,68.451,0,11,0,0");
        assertNotNull(m0);
        assertFalse(m0.property);
    }

    @Test
    void testComputeSleepMsWithSpeedup() {
        long delta = 1_000_000_000L - 1377986401L * 1000L;
        // 10 seconds later in dataset -> 10000 ms at 1x, 1000 ms at 10x, 0 ms at 0x
        assertEquals(10_000L, SenderModel.computeSleepMs(1377986411L, delta, 1_000_000_000L, 1.0));
        assertEquals(1_000L, SenderModel.computeSleepMs(1377986411L, delta, 1_000_000_000L, 10.0));
        assertEquals(0L, SenderModel.computeSleepMs(1377986411L, delta, 1_000_000_000L, 0.0));
    }
}
