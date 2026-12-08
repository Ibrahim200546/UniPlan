package kz.uniplan.app.ui.exams;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.view.ContextThemeWrapper;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import kz.uniplan.app.util.Dialogs;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import kz.uniplan.app.R;
import kz.uniplan.app.data.exams.ExamStore;
import kz.uniplan.app.data.auth.AuthRepository.Session;
import kz.uniplan.app.databinding.FragmentExamsBinding;
import kz.uniplan.app.domain.exams.ExamSchedule;
import kz.uniplan.app.domain.exams.ExamSchedule.Exam;
import kz.uniplan.app.domain.exams.ExamSchedule.Preview;
import kz.uniplan.app.domain.exams.ExamSchedule.Remaining;
import kz.uniplan.app.ui.common.BaseFragment;
import kz.uniplan.app.ui.common.Ui;
import kz.uniplan.app.util.Appearance;

public final class ExamsFragment extends BaseFragment {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final CountdownRing[] rings = new CountdownRing[4];
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (binding == null) return;
            showCountdown();
            handler.postDelayed(this, 1_000L - System.currentTimeMillis() % 1_000L);
        }
    };
    private FragmentExamsBinding binding;
    private Session session;
    private ExamStore store;
    private List<Exam> exams = List.of();
    private Preview preview;
    private Exam displayed;
    private boolean ready;
    private boolean loaded;
    private boolean analyzed;
    private String richDraft;

    @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle state) {
        binding = FragmentExamsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }
    @Override public void onViewCreated(@NonNull View view, Bundle state) {
        session = app().auth().current();
        loaded = false;
        ready = false;
        if (session != null) {
            store = new ExamStore(requireContext(), session.uid);
            try {
                exams = store.read();
                loaded = true;
            } catch (IllegalStateException ignored) {
                toast(R.string.exam_error_storage);
            }
        }
        initRings();
        super.onViewCreated(view, state);
        renderList();
        binding.examEasyAdd.setEnabled(loaded);
        binding.examEasyAdd.setOnClickListener(v -> {
            boolean show = binding.examImportPanel.getVisibility() != View.VISIBLE;
            binding.examImportPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        });
        binding.examInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ExamSchedule.MAX_TEXT)});
        if (state != null && loaded) {
            binding.examInput.setText(state.getString("examDraft", ""));
            richDraft = state.getString("examRichDraft");
            if (state.getBoolean("examPanel")) binding.examImportPanel.setVisibility(View.VISIBLE);
            if (state.getBoolean("examAnalyzed")) analyze();
        }
        Ui.watch(binding.examInput, text -> {
            richDraft = null;
            clearPreview();
        });
        binding.examPaste.setOnClickListener(v -> paste());
        binding.examPreview.setOnClickListener(v -> analyze());
        binding.examSave.setOnClickListener(v -> {
            if (preview == null || !preview.canSave() || !ownsStore()) return;
            try {
                exams = store.mutate(current -> ExamSchedule.merge(current, preview.exams()));
            } catch (IllegalArgumentException limit) {
                toast(R.string.exam_error_capacity);
                return;
            }
            binding.examInput.setText("");
            clearPreview();
            binding.examImportPanel.setVisibility(View.GONE);
            renderList();
            showCountdown();
            binding.examScroll.smoothScrollTo(0, 0);
            toast(R.string.exam_saved);
        });
        showCountdown();
    }
    private void initRings() {
        int[] labels = { R.string.exam_days, R.string.exam_hours, R.string.exam_minutes, R.string.exam_seconds };
        for (int i = 0; i < rings.length; i++) {
            LinearLayout group = new LinearLayout(requireContext());
            group.setOrientation(LinearLayout.VERTICAL);
            group.setGravity(Gravity.CENTER);
            rings[i] = new CountdownRing(requireContext(), labels[i]);
            group.addView(rings[i], new LinearLayout.LayoutParams(-1, dp(76)));
            TextView label = new TextView(requireContext());
            label.setGravity(Gravity.CENTER);
            label.setText(labels[i]);
            label.setTextSize(12);
            label.setTag("muted");
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            group.addView(label);
            binding.examRings.addView(group, new LinearLayout.LayoutParams(0, -2, 1f));
        }
    }
    private void showCountdown() {
        if (binding == null) return;
        Instant now = Instant.now();
        Exam upcoming = ExamSchedule.next(exams, now);
        if (!ready || !java.util.Objects.equals(displayed, upcoming)) {
            ready = true;
            displayed = upcoming;
            binding.examNextTitle.setText(upcoming == null ? getString(R.string.exam_no_upcoming) : upcoming.title());
            binding.examNextDetails.setText(upcoming == null ? "" : details(upcoming));
        }
        if (upcoming == null) {
            for (CountdownRing ring : rings) ring.update(-1, 1);
            return;
        }
        Remaining remaining = Remaining.until(now, upcoming.start());
        rings[0].update(remaining.days(), 30);
        rings[1].update(remaining.hours(), 24);
        rings[2].update(remaining.minutes(), 60);
        rings[3].update(remaining.seconds(), 60);
    }
    private void paste() {
        ClipboardManager clipboard = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) { toast(R.string.import_clipboard_empty); return; }
        ClipData.Item item = clip.getItemAt(0);
        String plain = item.getText() == null ? "" : item.getText().toString();
        String html = item.getHtmlText();
        if (plain.length() > ExamSchedule.MAX_TEXT || (plain.isEmpty() && html != null && html.length() > ExamSchedule.MAX_TEXT)) {
            toast(R.string.exam_error_limit);
            return;
        }
        boolean usefulHtml = html != null && html.length() <= ExamSchedule.MAX_TEXT &&
                html.toLowerCase(Locale.ROOT).contains("<table");
        binding.examInput.setText(plain);
        richDraft = usefulHtml ? html : null;
        analyze();
    }
    private void clearPreview() {
        analyzed = false;
        preview = null;
        binding.examPreviewRows.removeAllViews();
        binding.examFeedback.setText("");
        binding.examSave.setVisibility(View.GONE);
    }
    private void analyze() {
        analyzed = true;
        preview = richDraft == null ? null : ExamSchedule.parse(richDraft);
        if (preview == null || !preview.canSave()) {
            Preview fromText = ExamSchedule.parse(binding.examInput.getText().toString());
            if (preview == null || fromText.errorRow() != -1) preview = fromText;
        }
        binding.examPreviewRows.removeAllViews();
        if (!preview.canSave()) {
            binding.examFeedback.setText(preview.errorRow() < 0 ? getString(R.string.exam_error_format)
                    : getString(R.string.exam_error_row, preview.errorRow()));
            binding.examSave.setVisibility(View.GONE);
            return;
        }
        for (Exam exam : preview.exams()) binding.examPreviewRows.addView(card(exam, false));
        binding.examFeedback.setText(getString(R.string.exam_count, preview.exams().size()));
        binding.examSave.setVisibility(View.VISIBLE);
    }
    private void renderList() {
        binding.examRows.removeAllViews();
        if (exams.isEmpty()) {
            TextView empty = text(getString(loaded ? R.string.exam_empty : R.string.exam_error_storage), 14);
            empty.setPadding(0, dp(8), 0, 0);
            binding.examRows.addView(empty);
            Appearance.applyRow(empty);
        } else {
            for (Exam exam : exams) binding.examRows.addView(card(exam, true));
        }
    }
    private View card(Exam exam, boolean editable) {
        MaterialCardView card = new MaterialCardView(requireContext());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(8);
        card.setLayoutParams(params);
        LinearLayout content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(12), dp(14), dp(12));
        content.addView(text(exam.title(), 16));
        TextView subtitle = text(details(exam), 13);
        subtitle.setTag("muted");
        subtitle.setPadding(0, dp(4), 0, 0);
        content.addView(subtitle);
        if (editable) {
            MaterialButton remove = new MaterialButton(new ContextThemeWrapper(requireContext(), com.google.android.material.R.style.Widget_Material3_Button_TextButton));
            remove.setText(R.string.exam_remove);
            remove.setMinHeight(dp(48));
            remove.setOnClickListener(v -> confirmRemove(exam));
            content.addView(remove, new LinearLayout.LayoutParams(-2, -2));
        }
        card.addView(content);
        Appearance.applyCard(card);
        return card;
    }
    private void confirmRemove(Exam exam) {
        Dialogs.builder(requireContext())
                .setMessage(getString(R.string.exam_remove_confirm, exam.title()))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.exam_remove, (dialog, which) -> {
                    if (binding == null || !ownsStore()) return;
                    exams = store.mutate(current -> {
                        List<Exam> updated = new ArrayList<>(current);
                        updated.remove(exam);
                        return updated;
                    });
                    renderList();
                    showCountdown();
                }).show();
    }
    private boolean ownsStore() { return loaded && session != null && app().auth().current() == session; }
    private String details(Exam exam) {
        String fixedTime = DateTimeFormatter.ofPattern("dd.MM.uuuu · HH:mm", Locale.ROOT)
                .withZone(ExamSchedule.CAMPUS_OFFSET).format(exam.start());
        return fixedTime + " (" + getString(R.string.exam_time_zone) + ")"
                + (exam.room().isEmpty() ? "" : "\n" + exam.room());
    }
    private TextView text(String value, float size) {
        TextView text = new TextView(requireContext());
        text.setText(value);
        text.setTextSize(size);
        return text;
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private void toast(int text) { Toast.makeText(requireContext(), text, Toast.LENGTH_LONG).show(); }
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener onExamChange = (prefs, key) -> {
        if (binding != null && ownsStore() && session.uid.equals(key)) refreshExams();
    };
    private android.content.SharedPreferences examPrefs() {
        return requireContext().getSharedPreferences(ExamStore.PREFERENCES, Context.MODE_PRIVATE);
    }
    private void refreshExams() {
        List<Exam> refreshed = store.read();
        if (!refreshed.equals(exams)) {
            exams = refreshed;
            renderList();
            showCountdown();
        }
    }
    @Override public void onStart() {
        super.onStart();
        examPrefs().registerOnSharedPreferenceChangeListener(onExamChange);
        if (ownsStore()) refreshExams();
        handler.post(tick);
    }
    @Override public void onStop() {
        examPrefs().unregisterOnSharedPreferenceChangeListener(onExamChange);
        handler.removeCallbacks(tick);
        super.onStop();
    }
    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        if (binding != null) {
            out.putString("examDraft", binding.examInput.getText().toString());
            out.putString("examRichDraft", richDraft);
            out.putBoolean("examPanel", binding.examImportPanel.getVisibility() == View.VISIBLE);
            out.putBoolean("examAnalyzed", analyzed);
        }
    }
    @Override public void onDestroyView() {
        handler.removeCallbacks(tick);
        java.util.Arrays.fill(rings, null);
        binding = null;
        richDraft = null;
        preview = null;
        analyzed = false;
        super.onDestroyView();
    }
}
