package kz.uniplan.app.update;

/** Estimates are based on monotonic elapsed time, never wall-clock changes. */
final class DownloadProgress {
    final int percent;
    final long bytesPerSecond;
    final long secondsRemaining;

    private DownloadProgress(int percent, long bytesPerSecond, long secondsRemaining) {
        this.percent = percent;
        this.bytesPerSecond = bytesPerSecond;
        this.secondsRemaining = secondsRemaining;
    }

    static DownloadProgress from(long bytes, long total, long elapsedMillis) {
        if (total <= 0) throw new IllegalArgumentException("total");
        long done = Math.max(0, Math.min(bytes, total));
        int percent = done == total ? 100 : (int) Math.min(99, 100.0 * done / total);
        long speed = elapsedMillis >= 500 ? Math.round(1000.0 * done / elapsedMillis) : 0;
        long remaining = done == total ? 0 : speed > 0 ? (long) Math.ceil((total - done) / (double) speed) : -1;
        return new DownloadProgress(percent, speed, remaining);
    }
}
