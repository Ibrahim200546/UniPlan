package kz.uniplan.app;
import android.app.Application;
import android.content.Context;
import kz.uniplan.app.data.auth.AuthProvider;
import kz.uniplan.app.data.auth.AuthRepository;
import kz.uniplan.app.data.local.AppDatabase;
import kz.uniplan.app.data.repository.StudyRepository;
import kz.uniplan.app.data.files.NoteFiles;
import kz.uniplan.app.util.SettingsStore;
import kz.uniplan.app.util.AppPhotoBackdrop;
public final class UniPlanApp extends Application {
    private AuthRepository auth;
    private kz.uniplan.app.push.ChatPush push;
    private StudyRepository data;
    private NoteFiles files;
    private SettingsStore preferences;
    private AppPhotoBackdrop appBackdrop;
    private kz.uniplan.app.notifications.LessonReminders reminders;
    @Override public void onCreate() {
        super.onCreate();
        preferences=new SettingsStore(this); preferences.apply();
        auth=AuthProvider.create(this);
        appBackdrop=new AppPhotoBackdrop(this);
        push=new kz.uniplan.app.push.ChatPush(this,auth);
        data=new StudyRepository(AppDatabase.get(this),auth);
        if(auth.supportsCloud()) {
            kz.uniplan.app.data.auth.SupabaseHttp http=new kz.uniplan.app.data.auth.SupabaseHttp(BuildConfig.SUPABASE_URL,BuildConfig.SUPABASE_PUBLISHABLE_KEY);
            data.configureCloud(this,http::request);
        }
        files=new NoteFiles(this,auth);
        reminders=new kz.uniplan.app.notifications.LessonReminders(this);
        kz.uniplan.app.widgets.ScheduleWidgets.initialize(this);
        kz.uniplan.app.widgets.ExamWidgetUpdates.initialize(this);
        kz.uniplan.app.notifications.FirstLessonAlarm.watchSignOut(this);
    }
    public static UniPlanApp get(Context context) { return (UniPlanApp)context.getApplicationContext(); }
    public AuthRepository auth() { return auth; }
    public kz.uniplan.app.push.ChatPush chatPush() { return push; }
    public StudyRepository data() { return data; }
    public NoteFiles files() { return files; }
    public AppPhotoBackdrop backdrop() { return appBackdrop; }
    public SettingsStore prefs() { return preferences; }
    public kz.uniplan.app.notifications.LessonReminders reminders() { return reminders; }
}
