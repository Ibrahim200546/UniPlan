package kz.uniplan.app.ui.schedule;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Message;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import com.google.android.material.button.MaterialButton;
import kz.uniplan.app.R;
import kz.uniplan.app.domain.schedule.ScheduleImport;
import org.json.JSONTokener;

/** Manual sign-in at one verified HTTPS origin. Only the explicit capture button reads page data. */
public final class SchedulePortalDialog extends DialogFragment {
    static final String RESULT = "schedule_portal_result";
    static final String TABLE = "schedule_portal_table";
    private static final String TAG = "schedule_portal";
    private static final String START = "address";
    private WebView web;
    private TextView status;
    private MaterialButton capture;
    private boolean loaded, failed, finishing;
    private int navigation;
    private String start;

    static void show(Fragment caller, String address) {
        FragmentManager manager = caller.getChildFragmentManager();
        if (!SchedulePortalPolicy.isPortal(address) || manager.findFragmentByTag(TAG) != null
                || manager.isStateSaved()) return;
        SchedulePortalDialog fragment = new SchedulePortalDialog();
        Bundle args = new Bundle();
        args.putString(START, address);
        fragment.setArguments(args);
        fragment.showNow(manager, TAG);
    }

    static void openExternal(Context context, String address) {
        if (!SchedulePortalPolicy.canOpenExternally(address)) {
            Toast.makeText(context, R.string.import_url_error, Toast.LENGTH_LONG).show();
            return;
        }
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(address))
                    .addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.portal_no_browser, Toast.LENGTH_LONG).show();
        }
    }

    @NonNull
    @Override public Dialog onCreateDialog(Bundle state) {
        Context c = requireContext();
        start = requireArguments().getString(START);
        if (!SchedulePortalPolicy.isPortal(start)) start = SchedulePortalPolicy.LOGIN;
        finishing = false;
        Dialog dialog = new Dialog(c);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window window = dialog.getWindow();
        if (window != null) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout layout = new LinearLayout(c);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(12 * getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding, padding, padding);
        status = new TextView(c);
        status.setText(R.string.portal_loading);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        layout.addView(status);
        LinearLayout actions = new LinearLayout(c);
        layout.addView(actions);
        button(actions, R.string.portal_back, this::back);
        button(actions, R.string.cancel, this::dismiss);
        button(layout, R.string.portal_external, () -> {
            openExternal(c, start);
            dismiss();
        });
        capture = button(layout, R.string.portal_capture, this::capture);
        capture.setEnabled(false);
        dialog.setContentView(layout);
        try {
            web = new WebView(c);
            web.setSaveEnabled(false);
            if (Build.VERSION.SDK_INT >= 26) {
                web.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                web.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
            }
            configure(web);
            layout.addView(web, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            // This is the only UniPlan WebView; start a clean session rather than
            // borrowing another UniPlan user's previous portal login.
            WebView instance = web;
            clearPortalStorage();
            CookieManager.getInstance().removeAllCookies(ignored -> {
                if (instance == web && !finishing) {
                    CookieManager.getInstance().flush();
                    instance.loadUrl(start);
                }
            });
        } catch (RuntimeException unavailable) {
            dispose();
            status.setText(R.string.portal_unavailable);
        }
        return dialog;
    }

    @Override public void onStart() {
        super.onStart();
        Dialog dialog = getDialog();
        Window window = dialog == null ? null : dialog.getWindow();
        if (window != null) window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        if (dialog != null) kz.uniplan.app.util.Dialogs.styleFullScreen(dialog);
    }

    private MaterialButton button(LinearLayout row, int title, Runnable run) {
        MaterialButton button = new MaterialButton(requireContext());
        button.setText(title);
        button.setOnClickListener(v -> run.run());
        boolean horizontal = row.getOrientation() == LinearLayout.HORIZONTAL;
        row.addView(button, new LinearLayout.LayoutParams(horizontal ? 0 : ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, horizontal ? 1 : 0));
        return button;
    }

    @SuppressWarnings("SetJavaScriptEnabled") // Required by the university portal. No native JS bridge.
    private void configure(WebView view) {
        WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setGeolocationEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) settings.setSafeBrowsingEnabled(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, false);
        view.setDownloadListener((url, userAgent, disposition, type, length) -> {
            status.setText(R.string.portal_use_external);
        });
        view.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onCreateWindow(WebView v, boolean dialog, boolean gesture, Message result) {
                return false;
            }
        });
        view.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest request) {
                if (SchedulePortalPolicy.isPortal(request.getUrl().toString())) return false;
                if (request.isForMainFrame()) pageFailed(R.string.portal_use_external);
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest request) {
                // Defense in depth for subresources, top-level POSTs and non-HTTPS schemes.
                String address = request.getUrl().toString();
                return SchedulePortalPolicy.isPortal(address) ? null :
                        new WebResourceResponse("text/plain", "utf-8",
                                new java.io.ByteArrayInputStream(new byte[0]));
            }
            @Override public void onPageStarted(WebView v, String url, Bitmap icon) {
                navigation++;
                loaded = false;
                failed = false;
                capture.setEnabled(false);
                if (!SchedulePortalPolicy.isPortal(url)) {
                    v.stopLoading();
                    pageFailed(R.string.portal_use_external);
                } else status.setText(R.string.portal_loading);
            }
            @Override public void onPageFinished(WebView v, String url) {
                if (!failed && SchedulePortalPolicy.isPortal(url) && url.equals(v.getUrl())) {
                    loaded = true;
                    status.setText(R.string.portal_loaded);
                    capture.setEnabled(true);
                }
            }
            @Override public void onReceivedSslError(WebView v, SslErrorHandler handler, SslError error) {
                handler.cancel();
                pageFailed(R.string.portal_tls_error);
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) pageFailed(R.string.portal_unavailable);
            }
            @Override public void onReceivedHttpError(WebView v, WebResourceRequest request, WebResourceResponse response) {
                if (request.isForMainFrame() && response.getStatusCode() >= 400)
                    pageFailed(R.string.portal_unavailable);
            }
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
                dispose();
                pageFailed(R.string.portal_unavailable);
                return true;
            }
        });
    }

    private void back() {
        if (web != null && web.canGoBack()) web.goBack();
        else dismiss();
    }

    private void pageFailed(int message) {
        navigation++;
        failed = true;
        loaded = false;
        capture.setEnabled(false);
        status.setText(message);
    }

    private void capture() {
        WebView instance = web;
        if (instance == null || !loaded || !SchedulePortalPolicy.isPortal(instance.getUrl())) return;
        final int requested = navigation;
        capture.setEnabled(false);
        instance.evaluateJavascript(SchedulePortalPolicy.CAPTURE, json -> {
            if (instance != web || finishing || navigation != requested || !loaded
                    || !SchedulePortalPolicy.isPortal(instance.getUrl())) return;
            capture.setEnabled(true);
            String table = "";
            try {
                Object value = json == null ? null : new JSONTokener(json).nextValue();
                if (value instanceof String) table = (String) value;
            } catch (Exception ignored) { /* No untrusted script response enters the draft. */ }
            if ("LIMIT".equals(table) || table.length() > ScheduleImport.MAX_INPUT) {
                status.setText(R.string.import_limit);
            } else if (!table.startsWith("<table>")) {
                status.setText("FORMAT".equals(table) ? R.string.import_format : R.string.portal_no_table);
            } else {
                Bundle result = new Bundle();
                result.putString(TABLE, table);
                getParentFragmentManager().setFragmentResult(RESULT, result);
                dismiss();
            }
        });
    }

    private void clearPortalStorage() {
        WebStorage.getInstance().deleteAllData();
    }

    private void dispose() {
        finishing = true;
        WebView old = web;
        web = null;
        if (old == null) return;
        if (old.getParent() instanceof ViewGroup) ((ViewGroup) old.getParent()).removeView(old);
        old.clearHistory();
        old.clearFormData();
        old.clearCache(true);
        old.destroy();
        clearPortalStorage();
        CookieManager.getInstance().removeAllCookies(ignored -> CookieManager.getInstance().flush());
    }

    @Override public void onDestroyView() {
        dispose();
        super.onDestroyView();
    }
}
