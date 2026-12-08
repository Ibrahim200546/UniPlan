package kz.uniplan.app.ui.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE, application = android.app.Application.class)
public class GroupMemberSearchTest {
    @Test public void matchesNameOnlyAndExcludesGroupsCurrentMembersAndDuplicates() throws Exception {
        JSONArray rows = new JSONArray()
                .put(row("person","1","Әсел Оразбаева","АЖҚ-321"))
                .put(row("person","2","Әсел Оразбаева","АЖҚ-221"))
                .put(row("group","3","Әсел Оразбаева",""))
                .put(row("person","4","Әсел Оразбаева",""))
                .put(row("person","2","Әсел Оразбаева","АЖҚ-221"))
                .put(row("person","5","Баян","Әсел"));
        var results = GroupMemberSearch.candidates(rows, Set.of("4"), "ӘСЕЛ");
        assertEquals(List.of("1","2"), results.stream().map(GroupMemberSearch.Person::id).toList());
        assertEquals(List.of("АЖҚ-321","АЖҚ-221"), results.stream().map(GroupMemberSearch.Person::studyGroup).toList());
    }
    @Test public void boundsInputAndMatchesCanonicalAccents() throws Exception {
        assertFalse(GroupMemberSearch.valid("А"));
        assertFalse(GroupMemberSearch.valid("А".repeat(81)));
        assertTrue(GroupMemberSearch.valid("А".repeat(80)));
        var rows = new JSONArray().put(row("person","1","Jose\u0301",""));
        assertEquals(1, GroupMemberSearch.candidates(rows, Set.of(), "OSÉ").size());
    }
    static JSONObject row(String type, String id, String name, String studyGroup) throws Exception {
        return new JSONObject().put("type", type).put("id", id).put("name", name).put("studyGroup", studyGroup);
    }
}
