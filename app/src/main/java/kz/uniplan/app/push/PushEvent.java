package kz.uniplan.app.push;

import java.util.Map;
import java.util.regex.Pattern;

/** Pure validation for data-only messages; text, identifiers of users and rooms are never read. */
final class PushEvent {
    static final String TYPE = "uniplan_chat";
    private static final Pattern UUID = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    final String endpointId, eventId;

    private PushEvent(String endpointId, String eventId) {
        this.endpointId = endpointId;
        this.eventId = eventId;
    }

    static boolean uuid(String value) { return value != null && UUID.matcher(value).matches(); }

    static PushEvent read(Map<String, String> data) {
        if (data == null || !TYPE.equals(data.get("type"))) return null;
        String endpoint = data.get("endpointId"), id = data.get("eventId");
        return uuid(endpoint) && uuid(id) ? new PushEvent(endpoint, id) : null;
    }

    static boolean sameAccount(String owner, String current) { return owner != null && owner.equals(current); }
}
