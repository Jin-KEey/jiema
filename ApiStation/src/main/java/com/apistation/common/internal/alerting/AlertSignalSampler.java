package com.apistation.common.internal.alerting;

import com.apistation.common.api.alerting.AlertCode;

import java.util.Map;

@FunctionalInterface
interface AlertSignalSampler {

    Map<AlertCode, AlertSignalReading> sample();
}
