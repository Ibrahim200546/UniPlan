package kz.uniplan.app.push;

import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class PushEventTest {
    private static final String ENDPOINT = "c523d768-026e-4ee1-8548-b2cd444b2972";

    private static final String EVENT = "b128ed3b-17bf-41bc-aa1e-849cf88e06ca";

    @Test public void recognizesOnlyChatDataWithOpaqueEndpointAndEvent() {
        PushEvent event = PushEvent.read(Map.of("type", "uniplan_chat", "endpointId", ENDPOINT, "eventId", EVENT, "body", "ignored"));
        assertNotNull(event);
        assertEquals(ENDPOINT, event.endpointId);
        assertEquals(EVENT, event.eventId);
        assertNull(PushEvent.read(Map.of("type", "lesson", "endpointId", ENDPOINT, "eventId", EVENT)));
        assertNull(PushEvent.read(Map.of("type", "uniplan_chat", "endpointId", "account@example.test", "eventId", EVENT)));
        assertNull(PushEvent.read(Map.of("type", "uniplan_chat", "endpointId", ENDPOINT, "eventId", "42")));
        assertNull(PushEvent.read(Map.of("type", "uniplan_chat", "endpointId", ENDPOINT, "eventId", "-2")));
        assertNull(PushEvent.read(null));
    }

    @Test public void optedInAccountCannotBeInheritedByAnotherUser() {
        assertTrue(PushEvent.sameAccount("alice", "alice"));
        assertFalse(PushEvent.sameAccount("alice", "bob"));
        assertFalse(PushEvent.sameAccount("alice", null));
        assertFalse(PushEvent.sameAccount(null, null));
    }
}
