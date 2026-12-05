package kz.uniplan.app.data.chat;

import kz.uniplan.app.data.auth.AuthRepository;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ChatMemoryTest {
    private static final String PAGE = "[{\"sequence\":1,\"text\":\"Сәлем\"}]";

    private static AuthRepository.Session session(String uid) {
        return new AuthRepository.Session(uid, "Student", "");
    }

    @Test public void reentryReturnsPageAndDraftWithoutWaitingForRefresh() {
        ChatMemory memory = new ChatMemory();
        AuthRepository.Session current = session("student");
        memory.bind(current);
        memory.saveLatest(current, "room", PAGE, 100);
        memory.saveLobby(current, "{}", 100);
        memory.saveDraft(current, "room", "A draft");
        assertEquals(PAGE, memory.latest(current, "room").payload);
        assertEquals("A draft", memory.draft(current, "room"));
        assertTrue(memory.latest(current, "room").isFresh(5099, 5000));
        assertFalse(memory.latest(current, "room").isFresh(5100, 5000));
        assertFalse(memory.latest(current, "room").isFresh(99, 5000));
        assertNull(memory.latest(current, "another room"));
    }

    @Test public void logoutAndNewLoginWithSameUidPurgeMessagesLobbyAndDrafts() {
        ChatMemory memory = new ChatMemory();
        AuthRepository.Session before = session("student"), after = session("student");
        memory.bind(before);
        memory.saveLatest(before, "room", PAGE, 100);
        memory.saveLobby(before, "{}", 100);
        memory.saveDraft(before, "room", "private");
        memory.bind(null);
        memory.bind(after);
        memory.saveLatest(before, "room", PAGE, 200); // stale callback
        memory.saveDraft(before, "room", "private");
        memory.saveLobby(before, "{}", 200);
        assertNull(memory.latest(after, "room"));
        assertNull(memory.latest(before, "room"));
        assertNull(memory.lobby(after));
        assertEquals("", memory.draft(after, "room"));
    }

    @Test public void mutationKeepsPageVisibleButMarksItDueAndPreservesNewerDraft() {
        ChatMemory memory = new ChatMemory();
        AuthRepository.Session current = session("student");
        memory.bind(current);
        memory.saveLatest(current, "room", PAGE, 100);
        memory.saveLobby(current, "{}", 100);
        memory.saveDraft(current, "room", "new draft");
        memory.clearDraftIfSame(current, "room", "sent draft");
        assertEquals("new draft", memory.draft(current, "room"));
        memory.clearDraftIfSame(current, "room", "new draft");
        assertEquals("", memory.draft(current, "room"));
        memory.invalidateLatest(current, "room");
        memory.invalidateLobby(current);
        assertEquals(PAGE, memory.latest(current, "room").payload);
        assertEquals("{}", memory.lobby(current).payload);
        assertFalse(memory.latest(current, "room").isFresh(101, 5000));
        assertFalse(memory.lobby(current).isFresh(101, 5000));
    }

    @Test public void revocationEvictsConversationAndCacheIsBounded() {
        ChatMemory memory = new ChatMemory();
        AuthRepository.Session current = session("student");
        memory.bind(current);
        memory.saveLatest(current, "revoked", PAGE, 100);
        memory.saveDraft(current, "revoked", "private");
        memory.saveLobby(current, "{}", 100);
        memory.evict(current, "revoked");
        assertNull(memory.latest(current, "revoked"));
        assertEquals("", memory.draft(current, "revoked"));
        assertNull(memory.lobby(current));
        for (int i=0;i<30;i++) memory.saveLatest(current, "room" + i, PAGE, 100);
        assertNull(memory.latest(current, "room0"));
        assertEquals(PAGE, memory.latest(current, "room29").payload);
    }
}
