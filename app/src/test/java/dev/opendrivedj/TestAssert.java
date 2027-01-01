package dev.opendrivedj;

import java.util.Objects;

public final class TestAssert {
    private TestAssert() {
    }

    public static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Expected true: " + msg);
        }
    }

    public static void assertFalse(boolean cond, String msg) {
        if (cond) {
            throw new AssertionError("Expected false: " + msg);
        }
    }

    public static void assertNull(Object actual, String msg) {
        if (actual != null) {
            throw new AssertionError("Expected null (" + msg + ") but got: " + actual);
        }
    }

    public static void assertEquals(Object expected, Object actual, String msg) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("Assertion failed (" + msg + "): expected=<" + expected + "> actual=<" + actual + ">");
        }
    }
}
