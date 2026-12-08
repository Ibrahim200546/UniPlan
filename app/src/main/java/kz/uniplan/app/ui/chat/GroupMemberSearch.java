package kz.uniplan.app.ui.chat;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

final class GroupMemberSearch {
    static final int MAX_QUERY = 80;
    private GroupMemberSearch() {}

    record Person(String id, String name, String studyGroup) {}

    static boolean valid(String query) {
        int length = query.codePointCount(0, query.length());
        return length >= 2 && length <= MAX_QUERY;
    }

    static List<Person> candidates(JSONArray rows, Set<String> members, String query) {
        if (rows == null || !valid(query)) return List.of();
        List<Person> people = new ArrayList<>();
        Set<String> seen = new HashSet<>(members);
        String term = fold(query);
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null || !"person".equals(row.optString("type"))) continue;
            String id = row.optString("id").trim();
            String name = row.optString("name").trim();
            if (id.isEmpty() || name.isEmpty() || !fold(name).contains(term) || !seen.add(id)) continue;
            people.add(new Person(id, name, row.optString("studyGroup").trim()));
        }
        return List.copyOf(people);
    }

    private static String fold(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }
}
