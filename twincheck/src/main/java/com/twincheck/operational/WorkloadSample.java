package com.twincheck.operational;

final class WorkloadSample {
    final long durationNanos;
    final boolean success;
    final boolean transportError;
    final int status;

    WorkloadSample(long durationNanos, boolean success, boolean transportError, int status) {
        this.durationNanos = durationNanos;
        this.success = success;
        this.transportError = transportError;
        this.status = status;
    }
}
