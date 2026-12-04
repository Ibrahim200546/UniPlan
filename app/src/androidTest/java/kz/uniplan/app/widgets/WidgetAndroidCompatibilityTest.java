package kz.uniplan.app.widgets;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;

/** Runs on a device/emulator so Android's regex engine, not the host JDK, initializes the renderer. */
@RunWith(AndroidJUnit4.class)
public class WidgetAndroidCompatibilityTest {
    @Test public void widgetClassInitializesWithAndroidRegexAndKeepsRoomLabels() {
        assertEquals("323", ScheduleWidgetViews.shortRoom("323 (Электроника)"));
        assertEquals("315Б", ScheduleWidgetViews.shortRoom("ауд. 315Б (корпус 2)"));
        assertEquals("301а", ScheduleWidgetViews.shortRoom("301\u00a0а"));
        assertEquals("№ 2 оқу ғимараты", ScheduleWidgetViews.shortRoom("№ 2 оқу ғимараты"));
    }
}
