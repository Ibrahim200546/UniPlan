package kz.uniplan.app.ui.chat;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import kz.uniplan.app.R;
import kz.uniplan.app.data.chat.ChatShareData;
import kz.uniplan.app.domain.exams.ExamSchedule;
import kz.uniplan.app.domain.schedule.ScheduleImport;

final class ChatAttachmentMenu {
    private ChatAttachmentMenu() {}

    static boolean known(String kind) {
        return ChatShareData.SCHEDULE.equals(kind) || ChatShareData.EXAMS.equals(kind);
    }

    static int label(String kind) {
        return ChatShareData.SCHEDULE.equals(kind) ? R.string.chat_attach_schedule : R.string.chat_attach_exams;
    }

    static String fileName(ContentResolver resolver, Uri uri) {
        try (Cursor rows = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (rows != null && rows.moveToFirst()) return ChatShareData.filename(rows.getString(0));
        } catch (RuntimeException inaccessible) { /* Nonstandard providers may not supply display names. */ }
        return ChatShareData.filename(null);
    }

    static void preview(Context context, String kind, List<ScheduleImport.Entry> schedule,
                        List<ExamSchedule.Exam> exams, boolean sending, Runnable positive) {
        String intro = context.getString(sending ? ChatShareData.SCHEDULE.equals(kind)
                ? R.string.chat_attach_schedule_out : R.string.chat_attach_exam_out : R.string.chat_attach_add_info);
        if (ChatShareData.EXAMS.equals(kind)) intro += "\n" + context.getString(R.string.chat_attach_exam_zone);
        ScrollView scroll = new ScrollView(context);
        LinearLayout block = new LinearLayout(context);
        int pad = ChatBubble.dp(context, 22);
        block.setPadding(pad, ChatBubble.dp(context, 12), pad, ChatBubble.dp(context, 8));
        block.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(block);
        append(block, intro, 14);
        String[] days = context.getResources().getStringArray(R.array.core_days);
        for (ScheduleImport.Entry item : schedule) {
            String line = days[item.day - 1] + " · " + time(item.start) + "–" + time(item.end) + "\n" + item.subject;
            line = extra(extra(extra(line, item.type), item.teacher), item.room);
            append(block, line, 15);
        }
        DateTimeFormatter clock = DateTimeFormatter.ofPattern("dd.MM.uuuu  HH:mm", Locale.ROOT)
                .withZone(ExamSchedule.CAMPUS_OFFSET);
        for (ExamSchedule.Exam item : exams) {
            append(block, extra(clock.format(item.start()) + "\n" + item.title(), item.room()), 15);
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(context.getString(R.string.chat_attach_preview) + " · " + context.getString(label(kind)))
                .setView(scroll)
                .setNegativeButton(R.string.chat_attach_cancel, null)
                .setPositiveButton(sending ? R.string.chat_attach_send : R.string.chat_attach_add, (d,w) -> positive.run())
                .show();
    }

    private static void append(LinearLayout into, String text, int size) {
        TextView row = ChatBubble.text(into.getContext(), text, size,
                ChatBubble.token(into.getContext(), com.google.android.material.R.attr.colorOnSurface));
        row.setGravity(Gravity.START);
        row.setPadding(0, ChatBubble.dp(into.getContext(), 7), 0, ChatBubble.dp(into.getContext(), 7));
        into.addView(row);
    }

    private static String time(int minutes) { return String.format(Locale.ROOT, "%02d:%02d", minutes/60, minutes%60); }
    private static String extra(String value, String other) { return other.isEmpty() ? value : value + "\n" + other; }
}
