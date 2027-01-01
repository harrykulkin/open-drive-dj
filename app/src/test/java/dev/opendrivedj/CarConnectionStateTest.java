package dev.opendrivedj;

import dev.opendrivedj.auto.CarConnectionState;
import org.junit.Test;

import static dev.opendrivedj.TestAssert.assertFalse;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class CarConnectionStateTest {
    public static void runAll() {
        gearheadSetsConnected();
        nonGearheadClientsDoNotClearConnection();
        nonGearheadAloneStaysDisconnected();
        carModeExitAndDestroyClearConnection();
    }

    @Test
    public void testGearheadSetsConnected() {
        gearheadSetsConnected();
    }

    @Test
    public void testNonGearheadClientsDoNotClearConnection() {
        nonGearheadClientsDoNotClearConnection();
    }

    @Test
    public void testNonGearheadAloneStaysDisconnected() {
        nonGearheadAloneStaysDisconnected();
    }

    @Test
    public void testCarModeExitAndDestroyClearConnection() {
        carModeExitAndDestroyClearConnection();
    }

    public static void gearheadSetsConnected() {
        CarConnectionState st = new CarConnectionState();
        assertFalse(st.isConnected(), "initially disconnected");
        assertTrue(st.onClientConnected(CarConnectionState.GEARHEAD_PACKAGE), "gearhead connect returns true");
        assertTrue(st.isConnected(), "connected after gearhead");
    }

    public static void nonGearheadClientsDoNotClearConnection() {
        CarConnectionState st = new CarConnectionState();
        st.onClientConnected(CarConnectionState.GEARHEAD_PACKAGE);
        assertFalse(st.onClientConnected("com.android.systemui"), "systemui is not gearhead");
        assertTrue(st.isConnected(), "systemui must not clear carConnected");
        assertFalse(st.onClientConnected("com.android.bluetooth"), "bluetooth is not gearhead");
        assertTrue(st.isConnected(), "bluetooth must not clear carConnected");
        assertFalse(st.onClientConnected("com.google.android.gms"), "gms is not gearhead");
        assertTrue(st.isConnected(), "gms must not clear carConnected");
    }

    public static void nonGearheadAloneStaysDisconnected() {
        CarConnectionState st = new CarConnectionState();
        st.onClientConnected("com.android.systemui");
        st.onClientConnected("com.android.bluetooth");
        st.onClientConnected(null);
        assertFalse(st.isConnected(), "remains disconnected without gearhead");
    }

    public static void carModeExitAndDestroyClearConnection() {
        CarConnectionState st = new CarConnectionState();
        st.onClientConnected(CarConnectionState.GEARHEAD_PACKAGE);
        st.onCarModeExited();
        assertFalse(st.isConnected(), "cleared on CAR_MODE exit");

        st.onClientConnected(CarConnectionState.GEARHEAD_PACKAGE);
        st.onServiceDestroyed();
        assertFalse(st.isConnected(), "cleared on service destroy");
    }
}
