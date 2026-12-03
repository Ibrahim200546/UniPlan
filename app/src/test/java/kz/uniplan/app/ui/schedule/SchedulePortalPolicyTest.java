package kz.uniplan.app.ui.schedule;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public final class SchedulePortalPolicyTest {
    @Test public void portalOnlyAllowsOfficialHttpsOriginAndPort() {
        assertTrue(SchedulePortalPolicy.isPortal(SchedulePortalPolicy.LOGIN));
        assertTrue(SchedulePortalPolicy.isPortal("https://STUDENT.ZHETYSU.EDU.KZ:8059/lesson?type=1"));
        assertFalse(SchedulePortalPolicy.isPortal("https://student.zhetysu.edu.kz/login"));
        assertFalse(SchedulePortalPolicy.isPortal("http://student.zhetysu.edu.kz:8059/login"));
        assertFalse(SchedulePortalPolicy.isPortal("https://student.zhetysu.edu.kz.evil.test:8059/"));
        assertFalse(SchedulePortalPolicy.isPortal("https://evil.test@student.zhetysu.edu.kz:8059/"));
        assertFalse(SchedulePortalPolicy.isPortal("https://student.zhetysu.edu.kz:8059@evil.test/"));
        assertFalse(SchedulePortalPolicy.isPortal("file:///login.html"));
        assertFalse(SchedulePortalPolicy.isPortal("javascript:alert(0)"));
        assertFalse(SchedulePortalPolicy.isPortal("https://student.zhetysu.edu.kz:8059\\@evil.test/"));
    }

    @Test public void copyFallbackCanOpenOtherHttpsButNotInsecureOrNativeIntents() {
        assertTrue(SchedulePortalPolicy.canOpenExternally("https://university.test/login"));
        assertFalse(SchedulePortalPolicy.canOpenExternally("https://user:secret@university.test/login"));
        assertFalse(SchedulePortalPolicy.canOpenExternally("http://university.test/login"));
        assertFalse(SchedulePortalPolicy.canOpenExternally("content://com.android.contacts/"));
        assertFalse(SchedulePortalPolicy.canOpenExternally("intent://launch#Intent;end"));
        assertFalse(SchedulePortalPolicy.canOpenExternally(null));
        assertFalse(SchedulePortalPolicy.canOpenExternally(""));
    }
}
