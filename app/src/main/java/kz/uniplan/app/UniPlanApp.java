package kz.uniplan.app;
import android.app.Application;
import android.content.Context;
import kz.uniplan.app.data.auth.AuthProvider;
import kz.uniplan.app.data.auth.AuthRepository;
import kz.uniplan.app.data.local.AppDatabase;
import kz.uniplan.app.data.repository.StudyRepository;
import kz.uniplan.app.data.files.NoteFiles;
import kz.uniplan.app.util.SettingsStore;
public final class UniPlanApp extends Application {
    private AuthRepository auth;
    private StudyRepository data;
    private NoteFiles files;
    private SettingsStore preferences;
    private kz.uniplan.app.notifications.LessonReminders reminders;
    @Override public void onCreate() {
        super.onCreate();
        preferences=new SettingsStore(this); preferences.apply();
        auth=AuthProvider.create(this);
        data=new StudyRepository(AppDatabase.get(this),auth);
        if(auth.supportsCloud()) {
            kz.uniplan.app.data.auth.SupabaseHttp http=new kz.uniplan.app.data.auth.SupabaseHttp(BuildConfig.SUPABASE_URL,BuildConfig.SUPABASE_PUBLISHABLE_KEY);
            data.configureCloud(http::request);
        }
        files=new NoteFiles(this,auth);
        reminders=new kz.uniplan.app.notifications.LessonReminders(this);
        kz.uniplan.app.widgets.ScheduleWidgets.initialize(this);
        kz.uniplan.app.notifications.FirstLessonAlarm.watchSignOut(this);
    }
    public static UniPlanApp get(Context context) { return (UniPlanApp)context.getApplicationContext(); }
    public AuthRepository auth() { return auth; }
    public StudyRepository data() { return data; }
    public NoteFiles files() { return files; }
    public SettingsStore prefs() { return preferences; }
    public kz.uniplan.app.notifications.LessonReminders reminders() { return reminders; }
}
