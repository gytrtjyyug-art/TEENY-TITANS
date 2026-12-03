package com.ttmod;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Mod menu: botao redondo arrastavel ("M") que abre um painel com:
 *  - Limitar a 60 Hz (ligado por padrao)
 *  - Desempenho sustentado
 *  - Pular dialogos (toques automaticos no centro da tela)
 *  - Salvar / Carregar save
 */
public class SaveButton {
    private static final String BACKUP = "save_backup";
    private static final String PREFS = "ttmod";
    private static final String PREFS_FILE = "ttmod.xml";
    private static final String[] NAMES = { "shared_prefs", "files", "external" };
    private static final Handler H = new Handler(Looper.getMainLooper());

    private static Activity act;
    private static View panel;
    private static TextView fab;
    private static boolean skip;

    // Repete um toque no centro da tela enquanto "Pular dialogos" estiver ligado.
    private static final Runnable TAP_LOOP = new Runnable() {
        public void run() {
            if (!skip) return;
            if (panel == null || panel.getVisibility() != View.VISIBLE) tap();
            H.postDelayed(this, 160);
        }
    };

    public static void install(final Activity a) {
        act = a;
        a.runOnUiThread(new Runnable() {
            public void run() {
                build(a);
            }
        });
    }

    // ---------------------------------------------------------------- interface

    private static void build(final Activity a) {
        final SharedPreferences sp = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        FrameLayout overlay = new FrameLayout(a);

        LinearLayout p = new LinearLayout(a);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setClickable(true);
        p.setMinimumWidth(dp(a, 240));
        p.setPadding(dp(a, 18), dp(a, 14), dp(a, 18), dp(a, 16));
        p.setBackground(round(a, 0xE61E1E1E, 22));

        TextView title = new TextView(a);
        title.setText("Mod Menu");
        title.setTextColor(Color.WHITE);
        title.setTextSize(18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(a, 8));
        p.addView(title);

        p.addView(prefSwitch(a, sp, "Limitar a 60 Hz", "hz60", true));
        p.addView(prefSwitch(a, sp, "Desempenho sustentado", "perf", false));
        p.addView(skipSwitch(a));

        TextView hint = new TextView(a);
        hint.setText("Pular dialogos toca no centro da tela sem parar. Desligue fora dos dialogos.");
        hint.setTextColor(0xFFAAAAAA);
        hint.setTextSize(11f);
        hint.setPadding(0, dp(a, 4), 0, dp(a, 8));
        p.addView(hint);

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(actionButton(a, "Salvar", true));
        row.addView(actionButton(a, "Carregar", false));
        p.addView(row);

        p.setVisibility(View.GONE);
        panel = p;
        overlay.addView(p, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        int size = dp(a, 46);
        fab = new TextView(a);
        fab.setText("M");
        fab.setTextColor(Color.WHITE);
        fab.setTextSize(18f);
        fab.setTypeface(Typeface.DEFAULT_BOLD);
        fab.setGravity(Gravity.CENTER);
        updateFab(a);
        overlay.addView(fab, new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.START));
        fab.setX(dp(a, 10));
        fab.setY(dp(a, 90));
        fab.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY, startX, startY;
            boolean moved;
            final int slop = ViewConfiguration.get(a).getScaledTouchSlop();

            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = v.getX();
                        startY = v.getY();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float mx = e.getRawX() - downX;
                        float my = e.getRawY() - downY;
                        if (!moved && (Math.abs(mx) > slop || Math.abs(my) > slop)) moved = true;
                        if (moved) {
                            View parent = (View) v.getParent();
                            v.setX(Math.max(0f, Math.min(startX + mx, parent.getWidth() - v.getWidth())));
                            v.setY(Math.max(0f, Math.min(startY + my, parent.getHeight() - v.getHeight())));
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        if (!moved) {
                            panel.setVisibility(panel.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        return true;
                }
                return false;
            }
        });

        a.addContentView(overlay, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        apply60(a, sp.getBoolean("hz60", true));
        applyPerf(a, sp.getBoolean("perf", false));
    }

    private static Switch prefSwitch(final Activity a, final SharedPreferences sp, String text,
                                     final String key, boolean def) {
        Switch s = baseSwitch(a, text);
        s.setChecked(sp.getBoolean(key, def));
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) {
                sp.edit().putBoolean(key, on).apply();
                if (key.equals("hz60")) apply60(a, on);
                else applyPerf(a, on);
            }
        });
        return s;
    }

    // "Pular dialogos" nao e lembrado entre aberturas: o jogo sempre comeca com ele desligado.
    private static Switch skipSwitch(final Activity a) {
        Switch s = baseSwitch(a, "Pular dialogos");
        s.setChecked(false);
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) {
                skip = on;
                H.removeCallbacks(TAP_LOOP);
                if (on) H.post(TAP_LOOP);
                updateFab(a);
            }
        });
        return s;
    }

    private static Switch baseSwitch(Activity a, String text) {
        Switch s = new Switch(a);
        s.setText(text);
        s.setTextColor(Color.WHITE);
        s.setTextSize(14f);
        s.setPadding(0, dp(a, 6), 0, dp(a, 6));
        return s;
    }

    private static Button actionButton(final Activity a, String label, final boolean save) {
        Button b = new Button(a);
        b.setText(label);
        b.setTextSize(13f);
        b.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    if (save) {
                        backup(a);
                        toast(a, "Save guardado");
                    } else {
                        restore(a);
                    }
                } catch (Exception e) {
                    toast(a, "Erro: " + e);
                }
            }
        });
        return b;
    }

    // O botao fica vermelho enquanto "Pular dialogos" esta ligado, para lembrar de desligar.
    private static void updateFab(Activity a) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(skip ? 0xDDC62828 : 0xCC202020);
        g.setStroke(dp(a, 2), Color.WHITE);
        fab.setBackground(g);
    }

    private static GradientDrawable round(Activity a, int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(a, radiusDp));
        return g;
    }

    private static int dp(Activity a, int v) {
        return (int) (v * a.getResources().getDisplayMetrics().density + 0.5f);
    }

    // ------------------------------------------------------------- otimizacoes

    private static void apply60(Activity a, boolean on) {
        WindowManager.LayoutParams lp = a.getWindow().getAttributes();
        if (on) {
            lp.preferredRefreshRate = 60f;
            if (Build.VERSION.SDK_INT >= 23) {
                Display d = a.getWindowManager().getDefaultDisplay();
                Display.Mode cur = d.getMode();
                for (Display.Mode m : d.getSupportedModes()) {
                    if (m.getPhysicalWidth() == cur.getPhysicalWidth()
                            && m.getPhysicalHeight() == cur.getPhysicalHeight()
                            && Math.abs(m.getRefreshRate() - 60f) < 1f) {
                        lp.preferredDisplayModeId = m.getModeId();
                        break;
                    }
                }
            }
        } else {
            lp.preferredRefreshRate = 0f;
            if (Build.VERSION.SDK_INT >= 23) lp.preferredDisplayModeId = 0;
        }
        a.getWindow().setAttributes(lp);
    }

    private static void applyPerf(Activity a, boolean on) {
        if (Build.VERSION.SDK_INT >= 24) a.getWindow().setSustainedPerformanceMode(on);
    }

    // ------------------------------------------------------ pular dialogos (toque)

    private static void tap() {
        final View content = act.findViewById(android.R.id.content);
        if (content == null) return;
        final float x = content.getWidth() / 2f;
        final float y = content.getHeight() / 2f;
        final long down = SystemClock.uptimeMillis();
        send(content, MotionEvent.ACTION_DOWN, down, down, x, y);
        H.postDelayed(new Runnable() {
            public void run() {
                send(content, MotionEvent.ACTION_UP, down, SystemClock.uptimeMillis(), x, y);
            }
        }, 50);
    }

    private static void send(View v, int action, long downTime, long now, float x, float y) {
        MotionEvent e = MotionEvent.obtain(downTime, now, action, x, y, 0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        v.dispatchTouchEvent(e);
        e.recycle();
    }

    // ------------------------------------------------------------- save / load

    private static boolean ignored(String name) {
        return name.equals(BACKUP) || name.equals(PREFS_FILE);
    }

    private static File[] live(Activity a) {
        File data = new File(a.getApplicationInfo().dataDir);
        return new File[] {
            new File(data, "shared_prefs"),
            new File(data, "files"),
            a.getExternalFilesDir(null)
        };
    }

    private static File backupRoot(Activity a) {
        File base = a.getExternalFilesDir(null);
        if (base == null) base = a.getFilesDir();
        return new File(base, BACKUP);
    }

    private static void backup(Activity a) throws Exception {
        File root = backupRoot(a);
        deleteAll(root);
        File[] src = live(a);
        for (int i = 0; i < src.length; i++) {
            File dst = new File(root, NAMES[i]);
            dst.mkdirs();
            copy(src[i], dst);
        }
    }

    private static void restore(final Activity a) throws Exception {
        File root = backupRoot(a);
        if (!root.exists()) {
            toast(a, "Nenhum save guardado");
            return;
        }
        File[] dst = live(a);
        for (int i = 0; i < dst.length; i++) {
            if (dst[i] == null) continue;
            clear(dst[i]);
            copy(new File(root, NAMES[i]), dst[i]);
        }
        toast(a, "Save carregado. O jogo vai fechar; abra de novo.");
        H.postDelayed(new Runnable() {
            public void run() {
                android.os.Process.killProcess(android.os.Process.myPid());
            }
        }, 1500);
    }

    private static void copy(File s, File d) throws Exception {
        if (s == null || !s.exists()) return;
        if (s.isDirectory()) {
            d.mkdirs();
            File[] kids = s.listFiles();
            if (kids == null) return;
            for (File k : kids) {
                if (ignored(k.getName())) continue;
                copy(k, new File(d, k.getName()));
            }
        } else {
            InputStream in = new FileInputStream(s);
            OutputStream out = new FileOutputStream(d);
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } finally {
                in.close();
                out.close();
            }
        }
    }

    // Apaga o conteudo de uma pasta, preservando o backup e as opcoes do mod menu.
    private static void clear(File dir) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (ignored(k.getName())) continue;
            deleteAll(k);
        }
    }

    private static void deleteAll(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteAll(k);
        }
        f.delete();
    }

    private static void toast(Activity a, String msg) {
        Toast.makeText(a, msg, Toast.LENGTH_LONG).show();
    }
}
