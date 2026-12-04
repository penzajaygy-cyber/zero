package com.joellnpc.floatingzero;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.NotificationCompat;

public class MainActivity extends AppCompatActivity {

    private static final int OVERLAY_REQ = 123;
    private static final int NOTIF_REQ = 124;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 80, 40, 40);

        Button btnStart = new Button(this);
        btnStart.setText("Mulai Floating Zero");
        root.addView(btnStart);

        Button btnReset = new Button(this);
        btnReset.setText("Reset Bubble (warna & kecerahan)");
        root.addView(btnReset);

        Button btnStop = new Button(this);
        btnStop.setText("Hentikan Floating Zero");
        root.addView(btnStop);

        setContentView(root);

        btnStart.setOnClickListener(v -> checkPermsAndStart());

        btnReset.setOnClickListener(v -> {
            Intent i = new Intent(this, FloatingBrowserService.class);
            i.setAction("RESET_BUBBLE");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i);
            else startService(i);
            Toast.makeText(this, "Bubble di-reset ke default", Toast.LENGTH_SHORT).show();
        });

        btnStop.setOnClickListener(v -> {
            stopService(new Intent(this, FloatingBrowserService.class));
            Toast.makeText(this, "Floating Zero dihentikan", Toast.LENGTH_SHORT).show();
        });
    }

    private void checkPermsAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())), OVERLAY_REQ);
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, NOTIF_REQ);
            return;
        }
        startTheService();
    }

    private void startTheService() {
        Intent svc = new Intent(this, FloatingBrowserService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc);
        else startService(svc);
        Toast.makeText(this, "Floating Zero aktif", Toast.LENGTH_SHORT).show();
        finish();
    }

    @Override
    public void onRequestPermissionsResult(int rc, String[] p, int[] g) {
        super.onRequestPermissionsResult(rc, p, g);
        if (rc == NOTIF_REQ) startTheService();
    }

    @Override
    protected void onActivityResult(int rc, int res, Intent d) {
        super.onActivityResult(rc, res, d);
        if (rc == OVERLAY_REQ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(this))
                checkPermsAndStart();
            else Toast.makeText(this, "Izin overlay ditolak", Toast.LENGTH_SHORT).show();
        }
    }

    // ================= SERVICE =================
    public static class FloatingBrowserService extends Service {
        private WindowManager wm;
        private View bubbleView, browserView, settingsPanel;
        private TextView bubbleText;
        private WebView[] webViews;
        private FrameLayout webContainer;
        private EditText urlBar;
        private Button[] tabButtons;
        private int currentTab = 0;
        private boolean browserOpen = false;
        private WindowManager.LayoutParams bubbleParams;

        private float bubbleAlpha = 1f;
        private int bubbleColor = 0xFFFFFFFF; // default putih

        private static final String CH_ID = "floating_zero_ch";
        private static final int CH_NOTIF_ID = 1001;

        @Override
        public IBinder onBind(Intent intent) { return null; }

        @Override
        public void onCreate() {
            super.onCreate();
            startForeground(CH_NOTIF_ID, buildNotification());
            wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            loadPrefs();
            createBubble();
        }

        @Override
        public int onStartCommand(Intent intent, int flags, int startId) {
            if (intent != null && "RESET_BUBBLE".equals(intent.getAction())) {
                bubbleAlpha = 1f;
                bubbleColor = 0xFFFFFFFF;
                savePrefs();
                applyBubbleStyle();
            }
            return START_STICKY;
        }

        private Notification buildNotification() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        CH_ID, "Floating Zero", NotificationManager.IMPORTANCE_LOW);
                getSystemService(NotificationManager.class).createNotificationChannel(ch);
            }
            PendingIntent pi = PendingIntent.getActivity(this, 0,
                    new Intent(this, MainActivity.class),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

            return new NotificationCompat.Builder(this, CH_ID)
                    .setContentTitle("Floating Zero aktif")
                    .setContentText("Bubble tetap di layar. Tap untuk buka app.")
                    .setSmallIcon(android.R.drawable.ic_menu_compass)
                    .setOngoing(true)
                    .setContentIntent(pi)
                    .build();
        }

        private int overlayFlag() {
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
        }

        // ============ PREFS ============
        private void savePrefs() {
            getSharedPreferences("fz_prefs", MODE_PRIVATE).edit()
                    .putFloat("alpha", bubbleAlpha)
                    .putInt("color", bubbleColor)
                    .apply();
        }

        private void loadPrefs() {
            SharedPreferences p = getSharedPreferences("fz_prefs", MODE_PRIVATE);
            bubbleAlpha = p.getFloat("alpha", 1f);
            bubbleColor = p.getInt("color", 0xFFFFFFFF);
        }

        // ============ BUBBLE ============
        private void createBubble() {
            FrameLayout fl = new FrameLayout(this);
            bubbleText = new TextView(this);
            bubbleText.setText("FZ");
            bubbleText.setTextSize(14);
            bubbleText.setGravity(Gravity.CENTER);
            int size = (int)(56 * getResources().getDisplayMetrics().density);
            fl.addView(bubbleText, new FrameLayout.LayoutParams(size, size));
            bubbleView = fl;

            bubbleParams = new WindowManager.LayoutParams(
                    size, size, overlayFlag(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT);
            bubbleParams.gravity = Gravity.TOP | Gravity.START;
            bubbleParams.x = 50;
            bubbleParams.y = 300;

            wm.addView(bubbleView, bubbleParams);
            applyBubbleStyle();
            attachBubbleTouch();

            bubbleView.setOnClickListener(v -> toggleBrowser());
            bubbleView.setOnLongClickListener(v -> {
                showSettings();
                return true;
            });
        }

        private void applyBubbleStyle() {
            if (bubbleText == null) return;
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(bubbleColor);
            bubbleText.setBackground(bg);
            int r = (bubbleColor >> 16) & 0xFF;
            int g = (bubbleColor >> 8) & 0xFF;
            int b = bubbleColor & 0xFF;
            double lum = 0.299 * r + 0.587 * g + 0.114 * b;
            bubbleText.setTextColor(lum > 140 ? 0xFF000000 : 0xFFFFFFFF);
            if (bubbleView != null) bubbleView.setAlpha(bubbleAlpha);
        }

        private void attachBubbleTouch() {
            bubbleView.setOnTouchListener(new View.OnTouchListener() {
                float lastX, lastY;
                int startX, startY;
                boolean moved;
                @Override
                public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            lastX = e.getRawX(); lastY = e.getRawY();
                            startX = bubbleParams.x; startY = bubbleParams.y;
                            moved = false;
                            return false;
                        case MotionEvent.ACTION_MOVE:
                            int dx = (int)(e.getRawX() - lastX);
                            int dy = (int)(e.getRawY() - lastY);
                            if (!moved && (Math.abs(dx) > 15 || Math.abs(dy) > 15)) moved = true;
                            if (moved) {
                                bubbleParams.x = startX + dx;
                                bubbleParams.y = startY + dy;
                                wm.updateViewLayout(bubbleView, bubbleParams);
                            }
                            return moved;
                    }
                    return false;
                }
            });
        }

        // ============ SETTINGS PANEL ============
        private void showSettings() {
            if (settingsPanel != null) { hideSettings(); return; }

            LinearLayout panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setBackgroundColor(0xF2222222);
            panel.setPadding(40, 40, 40, 40);

            TextView lblOp = new TextView(this);
            lblOp.setText("Kecerahan Bubble: " + (int)(bubbleAlpha * 100) + "%");
            lblOp.setTextColor(Color.WHITE);
            panel.addView(lblOp);

            SeekBar sb = new SeekBar(this);
            sb.setMax(100);
            sb.setProgress((int)(bubbleAlpha * 100));
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                    if (p < 15) p = 15; // minimal 15% agar tidak hilang total
                    bubbleAlpha = p / 100f;
                    lblOp.setText("Kecerahan Bubble: " + p + "%");
                    applyBubbleStyle();
                }
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) { savePrefs(); }
            });
            panel.addView(sb);

            TextView lblC = new TextView(this);
            lblC.setText("Warna Bubble:");
            lblC.setTextColor(Color.WHITE);
            panel.addView(lblC);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            int[] colors = {0xFFFFFFFF, 0xFF1E88E5, 0xFF43A047, 0xFFE53935,
                    0xFFFDD835, 0xFF8E24AA, 0xFF212121, 0xFFFF7043};
            for (int c : colors) {
                View sw = new View(this);
                GradientDrawable bg = new GradientDrawable();
                bg.setShape(GradientDrawable.OVAL);
                bg.setColor(c);
                bg.setStroke(3, 0xFFFFFFFF);
                sw.setBackground(bg);
                int sz = (int)(38 * getResources().getDisplayMetrics().density);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
                lp.rightMargin = 12;
                sw.setLayoutParams(lp);
                sw.setOnClickListener(v -> {
                    bubbleColor = c;
                    applyBubbleStyle();
                    savePrefs();
                });
                row.addView(sw);
            }
            panel.addView(row);

            Button btnDefault = new Button(this);
            btnDefault.setText("Reset Default (Putih)");
            btnDefault.setOnClickListener(v -> {
                bubbleColor = 0xFFFFFFFF;
                bubbleAlpha = 1f;
                applyBubbleStyle();
                savePrefs();
                hideSettings();
            });
            panel.addView(btnDefault);

            Button btnClose = new Button(this);
            btnClose.setText("Tutup");
            btnClose.setOnClickListener(v -> hideSettings());
            panel.addView(btnClose);

            settingsPanel = panel;
            WindowManager.LayoutParams pp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayFlag(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT);
            pp.gravity = Gravity.CENTER;
            wm.addView(settingsPanel, pp);
        }

        private void hideSettings() {
            if (settingsPanel != null) {
                try { wm.removeView(settingsPanel); } catch (Exception ignored) {}
                settingsPanel = null;
            }
        }

        // ============ BROWSER WITH 5 TABS ============
        private void toggleBrowser() {
            if (browserOpen) { closeBrowser(); return; }

            LinearLayout container = new LinearLayout(this);
            container.setOrientation(LinearLayout.VERTICAL);
            container.setBackgroundColor(0xF2000000);
            container.setPadding(8, 8, 8, 8);

            // URL bar
            LinearLayout topBar = new LinearLayout(this);
            topBar.setOrientation(LinearLayout.HORIZONTAL);

            urlBar = new EditText(this);
            urlBar.setHint("https://google.com");
            urlBar.setTextColor(0xFFFFFFFF);
            urlBar.setHintTextColor(0xFFAAAAAA);
            urlBar.setTextSize(13);
            topBar.addView(urlBar, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            Button btnGo = new Button(this);
            btnGo.setText("Go");
            topBar.addView(btnGo);

            Button btnClose = new Button(this);
            btnClose.setText("X");
            topBar.addView(btnClose);
            container.addView(topBar);

            // Tab bar
            LinearLayout tabBar = new LinearLayout(this);
            tabBar.setOrientation(LinearLayout.HORIZONTAL);
            tabButtons = new Button[5];
            for (int i = 0; i < 5; i++) {
                final int idx = i;
                Button tb = new Button(this);
                tb.setText("T" + (i + 1));
                tb.setTextSize(11);
                tb.setPadding(0, 0, 0, 0);
                tb.setOnClickListener(v -> switchTab(idx));
                tabBar.addView(tb, new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                tabButtons[i] = tb;
            }
            container.addView(tabBar);

            // WebViews stack
            webContainer = new FrameLayout(this);
            webViews = new WebView[5];
            for (int i = 0; i < 5; i++) {
                WebView w = new WebView(this);
                w.getSettings().setJavaScriptEnabled(true);
                w.getSettings().setDomStorageEnabled(true);
                w.setWebViewClient(new WebViewClient() {
                    @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap f) {
                        if (urlBar != null && webViews != null
                                && webViews[currentTab] == view) urlBar.setText(url);
                    }
                });
                w.loadUrl("https://www.google.com");
                w.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
                webContainer.addView(w, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
                webViews[i] = w;
            }
            container.addView(webContainer, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

            btnGo.setOnClickListener(v -> {
                String u = urlBar.getText().toString().trim();
                if (u.isEmpty()) return;
                if (!u.startsWith("http://") && !u.startsWith("https://")) {
                    if (u.contains(".") && !u.contains(" ")) u = "https://" + u;
                    else u = "https://www.google.com/search?q=" + Uri.encode(u);
                }
                webViews[currentTab].loadUrl(u);
            });
            btnClose.setOnClickListener(v -> closeBrowser());

            browserView = container;
            int h = (int)(getResources().getDisplayMetrics().heightPixels * 0.7f);
            WindowManager.LayoutParams bp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, h, overlayFlag(),
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT);
            bp.gravity = Gravity.BOTTOM;
            bp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
            wm.addView(browserView, bp);
            browserOpen = true;
            currentTab = 0;
            switchTab(0);
        }

        private void switchTab(int idx) {
            if (webViews == null) return;
            currentTab = idx;
            for (int i = 0; i < 5; i++) {
                webViews[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
                tabButtons[i].setAlpha(i == idx ? 1f : 0.5f);
            }
            String u = webViews[idx].getUrl();
            if (urlBar != null) urlBar.setText(u == null ? "" : u);
        }

        private void closeBrowser() {
            if (browserView != null) {
                try { wm.removeView(browserView); } catch (Exception ignored) {}
                browserView = null;
            }
            if (webViews != null) {
                for (WebView w : webViews) {
                    if (w != null) { w.stopLoading(); w.destroy(); }
                }
                webViews = null;
            }
            browserOpen = false;
        }
    }
  }
