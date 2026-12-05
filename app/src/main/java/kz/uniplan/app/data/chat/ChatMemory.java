package kz.uniplan.app.data.chat;

import java.util.LinkedHashMap;
import java.util.Map;
import kz.uniplan.app.data.auth.AuthRepository;

/** Bounded, process-only chat state. Exact auth epoch; used on the main thread. */
public final class ChatMemory {
    private static final int MAX_ROOMS = 12;
    private static final int MAX_PAGE_CHARS = 128 * 1024;
    private static final int MAX_DRAFT_CHARS = 2000;
    private final Map<String, Room> rooms = new LinkedHashMap<>(MAX_ROOMS, .75f, true);
    private AuthRepository.Session owner;
    private Page lobby;

    private static final class Room {
        Page latest;
        String draft = "";
    }

    public static final class Page {
        public final String payload;
        private final long loadedAt;

        Page(String payload, long loadedAt) {
            this.payload = payload;
            this.loadedAt = loadedAt;
        }

        public boolean isFresh(long now, long maxAgeMs) {
            return loadedAt >= 0 && now >= loadedAt && now - loadedAt < maxAgeMs;
        }
    }

    /** Called on every auth epoch transition, including sign-out. */
    public void bind(AuthRepository.Session next) {
        if (owner == next) return;
        rooms.clear();
        lobby = null;
        owner = next;
    }

    private boolean owns(AuthRepository.Session expected) {
        return expected != null && owner == expected;
    }

    private Room entry(String id) {
        Room existing = rooms.get(id);
        if (existing != null) return existing;
        if (rooms.size() >= MAX_ROOMS) {
            String oldest = rooms.keySet().iterator().next();
            rooms.remove(oldest);
        }
        Room created = new Room();
        rooms.put(id, created);
        return created;
    }

    public Page latest(AuthRepository.Session expected, String id) {
        if (!owns(expected)) return null;
        Room room = rooms.get(id);
        return room == null ? null : room.latest;
    }

    public void saveLatest(AuthRepository.Session expected, String id, String payload, long now) {
        if (owns(expected)) entry(id).latest = bounded(payload, now);
    }

    public void invalidateLatest(AuthRepository.Session expected, String id) {
        if (!owns(expected)) return;
        Room room = rooms.get(id);
        if (room != null && room.latest != null) room.latest = new Page(room.latest.payload, -1);
    }

    public Page lobby(AuthRepository.Session expected) { return owns(expected) ? lobby : null; }

    public void saveLobby(AuthRepository.Session expected, String payload, long now) {
        if (owns(expected)) lobby = bounded(payload, now);
    }

    public void invalidateLobby(AuthRepository.Session expected) {
        if (owns(expected) && lobby != null) lobby = new Page(lobby.payload, -1);
    }

    public String draft(AuthRepository.Session expected, String id) {
        if (!owns(expected)) return "";
        Room room = rooms.get(id);
        return room == null ? "" : room.draft;
    }

    public void saveDraft(AuthRepository.Session expected, String id, String text) {
        if (owns(expected)) entry(id).draft = text.substring(0, Math.min(text.length(), MAX_DRAFT_CHARS));
    }

    public void clearDraftIfSame(AuthRepository.Session expected, String id, String sentDraft) {
        if (!owns(expected)) return;
        Room room = rooms.get(id);
        if (room != null && room.draft.equals(sentDraft)) room.draft = "";
    }

    public void evict(AuthRepository.Session expected, String id) {
        if (owns(expected)) {
            rooms.remove(id);
            lobby = null;
        }
    }

    private static Page bounded(String payload, long now) {
        return payload.length() <= MAX_PAGE_CHARS ? new Page(payload, now) : null;
    }
}
