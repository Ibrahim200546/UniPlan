package kz.uniplan.app.update;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class DownloadProgressTest {
    @Test public void tracksPercentSpeedAndRoundedEta() {
        DownloadProgress p = DownloadProgress.from(2000, 5000, 2000);
        assertEquals(40, p.percent);
        assertEquals(1000, p.bytesPerSecond);
        assertEquals(3, p.secondsRemaining);
        assertEquals(1, DownloadProgress.from(4900, 5000, 2000).secondsRemaining);
    }

    @Test public void doesNotInventInstantEstimateOrExceed100() {
        assertEquals(-1, DownloadProgress.from(500, 5000, 30).secondsRemaining);
        assertEquals(-1, DownloadProgress.from(0, 5000, 3000).secondsRemaining);
        DownloadProgress done = DownloadProgress.from(6000, 5000, 2000);
        assertEquals(100, done.percent);
        assertEquals(0, done.secondsRemaining);
        assertEquals(99, DownloadProgress.from(4999, 5000, 2000).percent);
    }
}
