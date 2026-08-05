package com.apistation.common.internal.alerting;

record AlertSignalReading(long unhealthy, long healthy) {

    AlertSignalReading {
        if (unhealthy < 0 || healthy < 0) {
            throw new IllegalArgumentException("alert signal values must not be negative");
        }
    }

    static AlertSignalReading unhealthy(long count) {
        return new AlertSignalReading(count, 0);
    }

    static AlertSignalReading healthySample() {
        return new AlertSignalReading(0, 1);
    }
}
