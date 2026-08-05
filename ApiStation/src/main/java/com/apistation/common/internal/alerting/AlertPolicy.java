package com.apistation.common.internal.alerting;

import com.apistation.common.api.alerting.AlertCode;

import java.time.Duration;

record AlertPolicy(
        AlertCode code,
        long threshold,
        Duration window,
        Duration recoveryWindow,
        Duration cooldown,
        Mode mode,
        boolean healthySignalRequiredForRecovery) {

    enum Mode {
        CONSECUTIVE,
        WINDOWED
    }
}
