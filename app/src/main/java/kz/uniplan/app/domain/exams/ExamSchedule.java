package kz.uniplan.app.domain.exams;

import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

/** Parses local clipboard data; never fetches resources in pasted HTML. */
public final class ExamSchedule {
    public static final int MAX_TEXT = 96_000;
    public static final int MAX_EXAMS = 200;
    public static final ZoneOffset CAMPUS_OFFSET = ZoneOffset.ofHours(5);
    public static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d.M.uuuu", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);
    public static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("H:mm", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);

    private ExamSchedule() {}

    public record Exam(Instant start, String title, String room) {
        public Exam {
            title = cell(title);
            room = cell(room);
            if (start == null || title.isEmpty() || title.length() > 240 || room.length() > 240)
                throw new IllegalArgumentException();
        }
    }

    public record Preview(List<Exam> exams, int errorRow) {
        public boolean canSave() { return errorRow == 0 && !exams.isEmpty(); }
    }

    public record Remaining(long days, int hours, int minutes, int seconds) {
        public static Remaining until(Instant now, Instant end) {
            Duration duration = Duration.between(now, end);
            long seconds = Math.max(0, duration.getSeconds() + (duration.getNano() == 0 ? 0 : 1));
            return new Remaining(seconds / 86_400, (int) (seconds / 3_600 % 24),
                    (int) (seconds / 60 % 60), (int) (seconds % 60));
        }
    }

    public static Exam next(List<Exam> exams, Instant now) {
        return exams.stream().filter(exam -> exam.start().isAfter(now))
                .min(Comparator.comparing(Exam::start)).orElse(null);
    }

    public static List<Exam> merge(List<Exam> saved, List<Exam> incoming) {
        Map<List<Object>, Exam> unique = new LinkedHashMap<>();
        for (Exam exam : saved) unique.put(key(exam), exam);
        for (Exam exam : incoming) unique.put(key(exam), exam);
        if (unique.size() > MAX_EXAMS) throw new IllegalArgumentException();
        List<Exam> merged = new ArrayList<>(unique.values());
        merged.sort(Comparator.comparing(Exam::start).thenComparing(Exam::title));
        return List.copyOf(merged);
    }

    /** Keeps independent device edits; only local entries previously seen in base can be deleted. */
    public static List<Exam> reconcile(List<Exam> base, List<Exam> local, List<Exam> remote) {
        Map<List<Object>, Exam> before = new LinkedHashMap<>();
        Map<List<Object>, Exam> after = new LinkedHashMap<>();
        Map<List<Object>, Exam> result = new LinkedHashMap<>();
        for (Exam exam : base) before.put(key(exam), exam);
        for (Exam exam : local) after.put(key(exam), exam);
        for (Exam exam : remote) result.put(key(exam), exam);
        for (var entry : before.entrySet()) {
            if (!after.containsKey(entry.getKey()) && entry.getValue().equals(result.get(entry.getKey())))
                result.remove(entry.getKey());
        }
        for (var entry : after.entrySet()) {
            if (!entry.getValue().equals(before.get(entry.getKey()))) result.put(entry.getKey(), entry.getValue());
        }
        return merge(List.of(), new ArrayList<>(result.values()));
    }
    private static List<Object> key(Exam exam) {
        return List.of(exam.start(), Normalizer.normalize(exam.title(), Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT));
    }

    public static Preview parse(String source) {
        if (source == null || source.trim().isEmpty() || source.length() > MAX_TEXT) return invalid(-1);
        if (source.trim().startsWith("<")) {
            for (Element table : Jsoup.parse(source).select("table")) {
                List<String[]> rows = new ArrayList<>();
                for (Element row : table.select("tr")) {
                    if (row.closest("table") != table) continue;
                    rows.add(row.children().select("th,td").eachText().toArray(new String[0]));
                }
                Preview preview = table(rows);
                if (preview.errorRow() != -1 || preview.canSave()) return preview;
            }
            return invalid(-1);
        }
        List<String[]> rows = new ArrayList<>();
        for (String line : source.split("\\R")) {
            if (line.trim().isEmpty()) continue;
            if (line.indexOf('\t') >= 0) rows.add(line.split("\\t", -1));
            else {
                String trimmed = line.trim();
                if (trimmed.startsWith("|")) trimmed = trimmed.substring(1);
                if (trimmed.endsWith("|")) trimmed = trimmed.substring(0, trimmed.length() - 1);
                if (trimmed.contains("|")) rows.add(trimmed.split("\\|", -1));
            }
        }
        return table(rows);
    }

    private static Preview table(List<String[]> rows) {
        Map<String, Integer> columns = new HashMap<>();
        List<Exam> exams = new ArrayList<>();
        int rowNumber = 0;
        for (String[] row : rows) {
            rowNumber++;
            if (columns.isEmpty()) {
                Map<String, Integer> candidate = new HashMap<>();
                for (int i = 0; i < row.length; i++) {
                    String type = header(row[i]);
                    if (!type.isEmpty()) candidate.putIfAbsent(type, i);
                }
                if (candidate.keySet().containsAll(List.of("date", "time", "title"))) columns = candidate;
                continue;
            }
            boolean decorative = true;
            for (String column : row) if (!cell(column).matches("[:\\-]*")) decorative = false;
            if (decorative) continue;
            try {
                LocalDate date = LocalDate.parse(cell(row[columns.get("date")]), DATE);
                LocalTime time = LocalTime.parse(cell(row[columns.get("time")]), TIME);
                String title = row[columns.get("title")];
                String room = columns.containsKey("room") ? row[columns.get("room")] : "";
                exams.add(new Exam(OffsetDateTime.of(date, time, CAMPUS_OFFSET).toInstant(), title, room));
                if (exams.size() > MAX_EXAMS) return invalid(rowNumber);
            } catch (RuntimeException exception) {
                return invalid(rowNumber);
            }
        }
        return exams.isEmpty() ? invalid(-1) : new Preview(merge(List.of(), exams), 0);
    }

    private static Preview invalid(int row) { return new Preview(List.of(), row); }

    private static String cell(String text) {
        return text.replace('\u00a0', ' ').replace('\u202f', ' ').replaceAll("[\\p{Cc}\\p{Z}]+", " ").trim();
    }

    private static String header(String text) {
        return switch (cell(text).replace("**", "").toLowerCase(Locale.ROOT)) {
            case "күні", "дата", "date", "дата экзамена", "емтихан күні" -> "date";
            case "уақыт", "уақыты", "время", "time", "басталу уақыты" -> "time";
            case "пән", "пән атауы", "дисциплина", "предмет", "экзамен",
                    "наименование дисциплины", "subject", "exam" -> "title";
            case "аудитория", "кабинет", "room" -> "room";
            default -> "";
        };
    }
}
