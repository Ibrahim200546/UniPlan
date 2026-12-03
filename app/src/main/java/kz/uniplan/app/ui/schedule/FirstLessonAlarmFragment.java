package kz.uniplan.app.ui.schedule;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.Settings;
import android.text.InputType;
import android.text.method.DigitsKeyListener;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.location.LocationManagerCompat;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.text.DateFormat;
import java.time.ZoneId;
import java.util.Date;
import kz.uniplan.app.R;
import kz.uniplan.app.data.auth.AuthRepository;
import kz.uniplan.app.domain.schedule.FirstLessonAlarmPlan;
import kz.uniplan.app.notifications.FirstLessonAlarm;
import kz.uniplan.app.ui.common.BaseFragment;
import kz.uniplan.app.ui.tasks.StudyViewModel;

public final class FirstLessonAlarmFragment extends BaseFragment {
    private StudyViewModel vm;
    private FirstLessonAlarm alarm;
    private AuthRepository.Session owner;
    private CancellationSignal locating;
    private boolean markCampus;
    private TextView campus, status, scheduled;
    private EditText latitude, longitude, distance;
    private MaterialButton plan, cancelAlarm;

    private final ActivityResultLauncher<String[]> locationPermission = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), result -> locate());
    private final ActivityResultLauncher<String> notificationPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (getView() != null) say(R.string.first_alarm_notifications);
            });

    @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup parent, Bundle state) {
        ScrollView scroll = new ScrollView(requireContext());
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(requireContext()); body.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        body.setPadding(padding, padding, padding, padding); scroll.addView(body);
        addText(body, R.string.first_alarm_rules);
        campus = addText(body, R.string.first_alarm_campus_unset);
        latitude = addField(body, R.string.first_alarm_latitude, true);
        longitude = addField(body, R.string.first_alarm_longitude, true);
        addButton(body, R.string.first_alarm_set_campus, v -> saveEnteredCampus());
        addButton(body, R.string.first_alarm_here_campus, v -> requestLocation(true));
        addText(body, R.string.first_alarm_distance_help);
        distance = addField(body, R.string.first_alarm_distance, false);
        addButton(body, R.string.first_alarm_here_distance, v -> requestLocation(false));
        status = addText(body, R.string.first_alarm_idle);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        plan = addButton(body, R.string.first_alarm_preview, v -> preview());
        scheduled = addText(body, R.string.first_alarm_none);
        cancelAlarm = addButton(body, R.string.first_alarm_cancel, v -> {
            if (owns()) alarm.cancel(owner.uid);
            refresh();
        });
        return scroll;
    }

    private TextView addText(LinearLayout body, int text) {
        TextView label = new TextView(body.getContext());
        label.setText(text);
        label.setTextSize(16);
        int padding = Math.round(6 * getResources().getDisplayMetrics().density);
        label.setPadding(0, padding, 0, padding);
        body.addView(label);
        return label;
    }

    private EditText addField(LinearLayout body, int label, boolean signed) {
        EditText field = new EditText(body.getContext());
        field.setId(View.generateViewId());
        TextView caption = addText(body, label);
        caption.setLabelFor(field.getId());
        field.setKeyListener(DigitsKeyListener.getInstance(signed ? "0123456789.,-" : "0123456789.,"));
        field.setRawInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | (signed ? InputType.TYPE_NUMBER_FLAG_SIGNED : 0));
        field.setSingleLine(true);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(20)});
        field.setSaveEnabled(false);
        body.addView(field, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return field;
    }

    private MaterialButton addButton(LinearLayout body, int text, View.OnClickListener action) {
        MaterialButton button = new MaterialButton(body.getContext());
        button.setText(text); button.setOnClickListener(action);
        body.addView(button, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return button;
    }

    @Override public void onViewCreated(@NonNull View view, Bundle state) {
        super.onViewCreated(view, state);
        owner = app().auth().current();
        alarm = new FirstLessonAlarm(app());
        vm = new ViewModelProvider(this).get(StudyViewModel.class);
        if (owns()) showCampus();
        vm.lessons.observe(getViewLifecycleOwner(), lessons -> refresh());
        refresh();
    }

    @Override public void onResume() {
        super.onResume();
        if (alarm != null) refresh();
    }

    private boolean owns() { return owner != null && isAdded() && owner == app().auth().current(); }
    private SharedPreferences campusPrefs() {
        return requireContext().getSharedPreferences("alarm_campus_" + owner.uid, Context.MODE_PRIVATE);
    }

    private static double parse(String raw) {
        try { return Double.parseDouble(raw.trim().replace(',', '.')); }
        catch (NumberFormatException invalid) { return Double.NaN; }
    }

    private static String decimal(double value) {
        return java.math.BigDecimal.valueOf(value).setScale(12, java.math.RoundingMode.DOWN)
                .stripTrailingZeros().toPlainString();
    }

    private void showCampus() {
        SharedPreferences prefs = campusPrefs();
        boolean saved = prefs.contains("latitude") && prefs.contains("longitude");
        campus.setText(saved ? R.string.first_alarm_campus_saved : R.string.first_alarm_campus_unset);
        latitude.setText(prefs.getString("latitude", ""));
        longitude.setText(prefs.getString("longitude", ""));
    }

    private void saveEnteredCampus() {
        if (!owns()) return;
        double lat = parse(latitude.getText().toString()), lon = parse(longitude.getText().toString());
        if (!FirstLessonAlarmPlan.validCoordinate(lat, lon)) { say(R.string.first_alarm_invalid_campus); return; }
        saveCampus(lat, lon);
    }

    private void saveCampus(double lat, double lon) {
        campusPrefs().edit().putString("latitude", decimal(lat)).putString("longitude", decimal(lon)).apply();
        showCampus();
        distance.setText("");
        say(R.string.first_alarm_campus_saved);
    }

    private void requestLocation(boolean forCampus) {
        if (!owns()) return;
        if (!forCampus && !campusPrefs().contains("latitude")) { say(R.string.first_alarm_campus_unset); return; }
        if (!forCampus) distance.setText("");
        markCampus = forCampus;
        if (!granted(Manifest.permission.ACCESS_COARSE_LOCATION) && !granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            locationPermission.launch(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION});
        } else locate();
    }

    private boolean granted(String permission) {
        return ContextCompat.checkSelfPermission(requireContext(), permission) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressLint("MissingPermission") // Checked immediately before the request; a mid-request revocation is handled.
    private void locate() {
        if (getView() == null || !owns()) return;
        boolean fine = granted(Manifest.permission.ACCESS_FINE_LOCATION);
        if (!fine && !granted(Manifest.permission.ACCESS_COARSE_LOCATION)) { say(R.string.first_alarm_location_denied); return; }
        if (markCampus && !fine) { say(R.string.first_alarm_campus_needs_precise); return; }
        if (locating != null) locating.cancel();
        LocationManager manager = requireContext().getSystemService(LocationManager.class);
        if (manager == null || !LocationManagerCompat.isLocationEnabled(manager)) { say(R.string.first_alarm_location_failed); return; }
        String provider = fine && manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                ? LocationManager.GPS_PROVIDER : LocationManager.NETWORK_PROVIDER;
        final CancellationSignal request = new CancellationSignal();
        locating = request;
        boolean forCampus = markCampus;
        say(R.string.first_alarm_locating);
        refresh();
        try {
            LocationManagerCompat.getCurrentLocation(manager, provider, request, ContextCompat.getMainExecutor(requireContext()), location -> {
                if (request != locating || getView() == null || !owns()) return;
                locating = null;
                refresh();
                if (location == null || !location.hasAccuracy()
                        || (forCampus && location.getAccuracy() > 100)) {
                    say(R.string.first_alarm_location_failed); return;
                }
                if (forCampus) saveCampus(location.getLatitude(), location.getLongitude());
                else {
                    SharedPreferences prefs = campusPrefs();
                    double lat = parse(prefs.getString("latitude", ""));
                    double lon = parse(prefs.getString("longitude", ""));
                    if (!FirstLessonAlarmPlan.validCoordinate(lat, lon)) { say(R.string.first_alarm_campus_unset); return; }
                    double km = FirstLessonAlarmPlan.distanceKm(lat, lon, location.getLatitude(), location.getLongitude());
                    // Do not silently choose a lead if the reported accuracy crosses a rule boundary.
                    double uncertaintyKm = location.getAccuracy() / 1000.0;
                    double lower = Math.max(0, km - uncertaintyKm);
                    double upper = Math.min(20100, km + uncertaintyKm);
                    if (FirstLessonAlarmPlan.leadMinutes(lower) != FirstLessonAlarmPlan.leadMinutes(upper)) {
                        say(R.string.first_alarm_location_uncertain); return;
                    }
                    // Keep rule classification independent of the rounded value shown at confirmation.
                    distance.setText(decimal(km));
                    say(R.string.first_alarm_location_ready);
                }
            });
        } catch (SecurityException | IllegalArgumentException unavailable) {
            locating = null;
            refresh();
            say(R.string.first_alarm_location_failed);
        }
    }

    private void preview() {
        if (!owns() || vm.lessons.getValue() == null) return;
        double km = parse(distance.getText().toString());
        final int lead;
        try { lead = FirstLessonAlarmPlan.leadMinutes(km); }
        catch (IllegalArgumentException invalid) { say(R.string.first_alarm_invalid_distance); return; }
        long now = System.currentTimeMillis();
        long start = nextStart(now);
        if (start < 0) { say(R.string.first_alarm_no_lessons); return; }
        long at = start - lead * 60000L;
        if (at <= now) { say(R.string.first_alarm_too_late); return; }
        new MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.first_alarm_title)
                .setMessage(getString(R.string.first_alarm_confirm, format(start), format(at), km, lead))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.first_alarm_set, (dialog, which) -> saveAlarm(start, at)).show();
    }

    private long nextStart(long now) {
        if (!owns() || vm.lessons.getValue() == null) return -1;
        return FirstLessonAlarmPlan.firstStart(FirstLessonAlarm.earliest(vm.lessons.getValue(), owner.uid), now, ZoneId.systemDefault());
    }

    private void saveAlarm(long start, long at) {
        if (!owns()) return;
        if (at <= System.currentTimeMillis() || start != nextStart(System.currentTimeMillis())) {
            say(R.string.first_alarm_changed); return;
        }
        if (Build.VERSION.SDK_INT >= 31 && !alarm.hasExactPermission()) {
            say(R.string.first_alarm_exact);
            Intent settings = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.fromParts("package", requireContext().getPackageName(), null));
            openSettings(settings);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            say(R.string.first_alarm_notifications);
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS); return;
        }
        if (!alarm.hasAudibleChannel()) {
            say(R.string.first_alarm_notifications);
            openSettings(alarm.notificationSettings()); return;
        }
        say(alarm.set(owner.uid, start, at) ? R.string.first_alarm_success : R.string.first_alarm_failed);
        refresh();
    }

    private void openSettings(Intent settings) {
        try { startActivity(settings); } catch (ActivityNotFoundException ignored) { /* Keep instructions visible. */ }
    }

    private String format(long time) {
        var locale = getResources().getConfiguration().getLocales().get(0);
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(new Date(time));
    }

    private void say(int id) { if (getView() != null) status.setText(id); }

    private void refresh() {
        if (getView() == null) return;
        long at = owns() ? alarm.plannedAt(owner.uid) : -1;
        plan.setEnabled(owns() && vm.lessons.getValue() != null && locating == null);
        cancelAlarm.setVisibility(at > 0 ? View.VISIBLE : View.GONE);
        if (at > 0) scheduled.setText(getString(R.string.first_alarm_scheduled, format(at)));
        else scheduled.setText(R.string.first_alarm_none);
    }

    @Override public void onStop() {
        if (locating != null) { locating.cancel(); locating = null; say(R.string.first_alarm_idle); }
        super.onStop();
    }
}
