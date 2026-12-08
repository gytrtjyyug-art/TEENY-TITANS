package com.ttmod;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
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
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Mod menu: botao redondo arrastavel ("M") que abre um painel com:
 *  - Limitar a 60 Hz (desligado por padrao)
 *  - Desempenho sustentado
 *  - Pular dialogos (toques automaticos no centro da tela)
 *  - Salvar / Carregar save
 *  - Diagnostico: mostra por que o jogo fechou da ultima vez (Android 11 ou mais novo)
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
    private static Switch skipSw;
    private static final long SKIP_AUTO_OFF_MS = 30000L;

    // "Pular dialogos" desliga sozinho depois de 30 s, para nao ficar ligado fora das conversas.
    private static final Runnable AUTO_OFF = new Runnable() {
        public void run() {
            if (skipSw != null && skipSw.isChecked()) skipSw.setChecked(false);
        }
    };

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
        installCrashLogger(a);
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

        p.addView(prefSwitch(a, sp, "Limitar a 60 Hz", "hz60", false));
        p.addView(prefSwitch(a, sp, "Desempenho sustentado", "perf", false));
        p.addView(skipSwitch(a));
        p.addView(debugSwitch(a, sp));

        TextView hint = new TextView(a);
        hint.setText("Pular dialogos: avanca a espera do toque nas conversas (modo nativo). Sem o patch, toca no centro da tela; desligue fora dos dialogos.");
        hint.setTextColor(0xFFAAAAAA);
        hint.setTextSize(11f);
        hint.setPadding(0, dp(a, 4), 0, dp(a, 8));
        p.addView(hint);

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(actionButton(a, "Salvar", true));
        row.addView(actionButton(a, "Carregar", false));
        p.addView(row);

        Button diag = new Button(a);
        diag.setText("Diagnostico");
        diag.setTextSize(13f);
        diag.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showDiag(a);
            }
        });
        p.addView(diag);

        Button insp = new Button(a);
        insp.setText("Inspecionar save");
        insp.setTextSize(13f);
        insp.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showText(a, "Inspecionar save", inspectSave(a));
            }
        });
        p.addView(insp);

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

        apply60(a, sp.getBoolean("hz60", false));
        applyPerf(a, sp.getBoolean("perf", false));
        exitToast(a);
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
        Switch s = baseSwitch(a, "Pular dialogos (desliga em 30 s)");
        skipSw = s;
        s.setChecked(false);
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) {
                skip = on;
                H.removeCallbacks(TAP_LOOP);
                H.removeCallbacks(AUTO_OFF);
                if (on) H.postDelayed(AUTO_OFF, SKIP_AUTO_OFF_MS);
                if (nativeSkipAvailable()) {
                    try {
                        setNativeSkip(on);
                    } catch (Throwable e) {
                        toast(a, "Erro no pulo nativo: " + e);
                    }
                } else if (on) {
                    H.post(TAP_LOOP);
                }
                updateFab(a);
            }
        });
        return s;
    }

    // Modo debug da cidade: mostra os botoes de debug do proprio jogo na proxima vez que a cidade carregar.
    private static Switch debugSwitch(final Activity a, final SharedPreferences sp) {
        Switch s = baseSwitch(a, "Modo debug (reabra o jogo)");
        boolean on = sp.getBoolean("dbg", false);
        s.setChecked(on);
        if (on) applyDebugFlag(a, true, 30);
        s.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean isOn) {
                sp.edit().putBoolean("dbg", isOn).apply();
                if (!nativeDebugAvailable()) {
                    toast(a, "Modo debug indisponivel nesta build (veja M > Diagnostico).");
                    return;
                }
                applyDebugFlag(a, isOn, 0);
                toast(a, isOn ? "Debug ligado: feche e abra o jogo para os botoes aparecerem." : "Debug desligado: vale na proxima vez que abrir o jogo.");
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

    // ------------------------------------------------ pular dialogos (nativo)
    // O patch no libil2cpp.so (feito na build) desvia a espera do toque em DialogueTree.ProcessDialogue
    // para um trecho que le um byte de flag. Aqui o menu liga e desliga esse byte.

    private static final long HOOK_VA = 0x5F080CL;
    private static final int HOOK_OPCODE = 0x1440850D;
    private static final long FLAG_VA = 0x18C1540L;
    private static final long DBG_HOOK_VA = 0x675C04L;
    private static final int DBG_HOOK_OPCODE = 0x143E7017;
    private static final long DBG_FLAG_VA = 0x18C1541L;
    private static final long DBG2_HOOK_VA = 0x5D5130L;
    private static final int DBG2_HOOK_OPCODE = 0x1440F2D4;
    private static Object unsafe;
    private static java.lang.reflect.Method uPutByte;
    private static java.lang.reflect.Method uGetInt;
    private static long il2Base;

    private static long findBase() {
        try {
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/proc/self/maps"));
            try {
                String line;
                while ((line = r.readLine()) != null) {
                    if (!line.contains("libil2cpp.so")) continue;
                    String[] p = line.trim().split("\\s+");
                    if (p.length >= 3 && p[2].equals("00000000")) {
                        return Long.parseLong(p[0].substring(0, p[0].indexOf('-')), 16);
                    }
                }
            } finally {
                r.close();
            }
        } catch (Throwable e) {
        }
        return 0L;
    }

    private static boolean writable(long addr) {
        try {
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/proc/self/maps"));
            try {
                String line;
                while ((line = r.readLine()) != null) {
                    String[] p = line.trim().split("\\s+");
                    if (p.length < 2) continue;
                    String[] se = p[0].split("-");
                    long s = Long.parseLong(se[0], 16);
                    long e = Long.parseLong(se[1], 16);
                    if (addr >= s && addr < e) return p[1].length() > 1 && p[1].charAt(1) == 'w';
                }
            } finally {
                r.close();
            }
        } catch (Throwable e) {
        }
        return false;
    }

    // libil2cpp.so so aparece em /proc/self/maps depois que o Unity inicia: por isso nada de negativo e cacheado.
    private static synchronized boolean nativeInit() {
        if (il2Base != 0L && unsafe != null) return true;
        try {
            long base = findBase();
            if (base == 0L) return false;
            Class<?> uc = Class.forName("sun.misc.Unsafe");
            java.lang.reflect.Field f = uc.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            unsafe = f.get(null);
            uPutByte = uc.getMethod("putByte", long.class, byte.class);
            uGetInt = uc.getMethod("getInt", long.class);
            il2Base = base;
            return true;
        } catch (Throwable e) {
            unsafe = null;
            il2Base = 0L;
            return false;
        }
    }

    private static boolean hookPresent(long hookVa, int opcode, long flagVa) {
        try {
            if (!nativeInit()) return false;
            int op = (Integer) uGetInt.invoke(unsafe, il2Base + hookVa);
            return op == opcode && writable(il2Base + flagVa);
        } catch (Throwable e) {
            return false;
        }
    }

    private static boolean nativeSkipAvailable() {
        return hookPresent(HOOK_VA, HOOK_OPCODE, FLAG_VA);
    }

    // O modo debug usa dois patches: ShowDebugButtons (mostra os botoes) e DebugEditorOnly.Awake (nao destroi os objetos).
    private static boolean nativeDebugAvailable() {
        return hookPresent(DBG_HOOK_VA, DBG_HOOK_OPCODE, DBG_FLAG_VA)
                && hookPresent(DBG2_HOOK_VA, DBG2_HOOK_OPCODE, DBG_FLAG_VA);
    }

    private static void setFlag(long flagVa, boolean on) throws Exception {
        uPutByte.invoke(unsafe, il2Base + flagVa, Byte.valueOf((byte) (on ? 1 : 0)));
    }

    private static void setNativeSkip(boolean on) throws Exception {
        setFlag(FLAG_VA, on);
    }

    // Modo debug da cidade: liga o byte de flag; os botoes de debug aparecem quando a cidade carregar de novo.
    private static void applyDebugFlag(final Activity a, final boolean on, final int triesLeft) {
        if (nativeDebugAvailable()) {
            try {
                setFlag(DBG_FLAG_VA, on);
            } catch (Throwable e) {
                toast(a, "Erro no modo debug: " + e);
            }
            return;
        }
        if (triesLeft > 0) {
            H.postDelayed(new Runnable() {
                public void run() {
                    applyDebugFlag(a, on, triesLeft - 1);
                }
            }, 2000);
        }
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

    // ------------------------------------------------------------- diagnostico

    private static File diagBase(Activity a) {
        File base = a.getExternalFilesDir(null);
        return base != null ? base : a.getFilesDir();
    }

    private static void writeText(File f, String text) {
        try {
            OutputStream out = new FileOutputStream(f);
            try {
                out.write(text.getBytes("UTF-8"));
            } finally {
                out.close();
            }
        } catch (Throwable ignore) {
        }
    }

    private static String readText(File f) {
        try {
            if (!f.exists()) return "";
            InputStream in = new FileInputStream(f);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            try {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            } finally {
                in.close();
            }
            return bo.toString("UTF-8");
        } catch (Throwable e) {
            return "";
        }
    }

    // Guarda o erro Java que derrubou o jogo (falhas nativas nao passam por aqui).
    private static void installCrashLogger(final Activity a) {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter sw = new StringWriter();
                    e.printStackTrace(new PrintWriter(sw));
                    String when = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(new Date());
                    writeText(new File(diagBase(a), "crash_java.txt"),
                            when + " thread=" + t.getName() + "\n" + sw.toString());
                } catch (Throwable ignore) {
                }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }

    private static String reasonName(int r) {
        switch (r) {
            case 1: return "EXIT_SELF (o proprio jogo se fechou)";
            case 2: return "SIGNALED (processo morto por sinal)";
            case 3: return "LOW_MEMORY (Android fechou por falta de memoria)";
            case 4: return "CRASH (erro Java)";
            case 5: return "CRASH_NATIVE (falha no codigo nativo do jogo)";
            case 6: return "ANR (jogo travou e o Android fechou)";
            case 7: return "INITIALIZATION_FAILURE";
            case 8: return "PERMISSION_CHANGE";
            case 9: return "EXCESSIVE_RESOURCE_USAGE";
            case 10: return "USER_REQUESTED";
            case 11: return "USER_STOPPED";
            case 12: return "DEPENDENCY_DIED";
            case 13: return "OTHER";
            case 14: return "FREEZER";
            case 15: return "PACKAGE_STATE_CHANGE";
            case 16: return "PACKAGE_UPDATED";
            default: return "UNKNOWN (" + r + ")";
        }
    }

    // Lista dos ultimos fechamentos (Android 11+), pela API ApplicationExitInfo.
    private static List<?> exitList(Activity a) throws Exception {
        Object am = a.getSystemService(Context.ACTIVITY_SERVICE);
        Method get = am.getClass().getMethod("getHistoricalProcessExitReasons",
                String.class, int.class, int.class);
        return (List<?>) get.invoke(am, a.getPackageName(), 0, 4);
    }

    private static boolean diagShown;

    // Avisa ao abrir quando o jogo anterior terminou por falha, memoria ou travamento.
    // Se foi uma falha nativa (sinal 11), abre o Diagnostico sozinho: o jogo pode fechar em segundos.
    private static void exitToast(final Activity a) {
        // Grava o relatorio a cada abertura (em segundo plano), mesmo que o jogo feche logo depois.
        new Thread(new Runnable() {
            public void run() {
                writeText(new File(diagBase(a), "diagnostico.txt"), report(a));
            }
        }).start();
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            List<?> list = exitList(a);
            if (list == null || list.isEmpty()) return;
            Object o = list.get(0);
            int reason = (Integer) o.getClass().getMethod("getReason").invoke(o);
            int status = (Integer) o.getClass().getMethod("getStatus").invoke(o);
            if (reason == 2 || reason == 3 || reason == 4 || reason == 5 || reason == 6 || reason == 7) {
                toast(a, "Ultimo fechamento: " + reasonName(reason) + ". Veja em M > Diagnostico.");
            }
            if ((reason == 2 && status == 11) || reason == 4 || reason == 5) {
                if (!diagShown) {
                    diagShown = true;
                    H.postDelayed(new Runnable() {
                        public void run() {
                            showDiag(a);
                        }
                    }, 1200);
                }
            }
        } catch (Throwable ignore) {
        }
    }

    private static String traceHint(Object info) {
        try {
            InputStream in = (InputStream) info.getClass().getMethod("getTraceInputStream").invoke(info);
            if (in == null) return "";
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0 && total < 400000) {
                bo.write(buf, 0, n);
                total += n;
            }
            in.close();
            byte[] data = bo.toByteArray();
            StringBuilder out = new StringBuilder();
            StringBuilder run = new StringBuilder();
            int lines = 0;
            for (int i = 0; i <= data.length && lines < 30; i++) {
                int ch = i < data.length ? (data[i] & 0xff) : 0;
                if (ch >= 32 && ch < 127) {
                    run.append((char) ch);
                } else {
                    if (run.length() >= 8) {
                        String s = run.toString();
                        if (s.contains(".so") || s.contains("SIG") || s.contains("signal")
                                || s.contains("abort") || s.contains("Abort") || s.contains("Fatal")) {
                            out.append("  ").append(s.length() > 150 ? s.substring(0, 150) : s).append("\n");
                            lines++;
                        }
                    }
                    run.setLength(0);
                }
            }
            return out.length() == 0 ? "" : "Rastro:\n" + out;
        } catch (Throwable e) {
            return "";
        }
    }

    // Resumo do log (somente deste app) da execucao anterior: quem estava ativo e as ultimas linhas.
    private static String logTail() {
        try {
            Process pr = Runtime.getRuntime().exec(new String[] { "logcat", "-d", "-v", "threadtime", "-t", "6000" });
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(pr.getInputStream()));
            String me = String.valueOf(android.os.Process.myPid());
            java.util.ArrayList<String[]> rows = new java.util.ArrayList<String[]>();
            String lastPid = null;
            String line;
            while ((line = r.readLine()) != null) {
                String[] parts = line.trim().split("\\s+", 6);
                if (parts.length < 6) continue;
                if (parts[2].equals(me)) continue;
                rows.add(new String[] { parts[2], line, parts[5] });
                lastPid = parts[2];
            }
            r.close();
            pr.destroy();
            if (lastPid == null) return "(sem registros de execucoes anteriores)\n";
            java.util.ArrayList<String[]> mine = new java.util.ArrayList<String[]>();
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i)[0].equals(lastPid)) mine.add(rows.get(i));
            }
            StringBuilder sb = new StringBuilder("PID " + lastPid + " (" + mine.size() + " linhas)\n");

            // 1) componentes mais ativos nas ultimas 150 linhas
            java.util.HashMap<String, Integer> counts = new java.util.HashMap<String, Integer>();
            for (int i = Math.max(0, mine.size() - 150); i < mine.size(); i++) {
                String rest = mine.get(i)[2];
                int c = rest.indexOf(':');
                String tag = (c > 0 ? rest.substring(0, c) : rest).trim();
                Integer n = counts.get(tag);
                counts.put(tag, n == null ? 1 : n + 1);
            }
            java.util.ArrayList<java.util.Map.Entry<String, Integer>> es =
                    new java.util.ArrayList<java.util.Map.Entry<String, Integer>>(counts.entrySet());
            java.util.Collections.sort(es, new java.util.Comparator<java.util.Map.Entry<String, Integer>>() {
                public int compare(java.util.Map.Entry<String, Integer> x, java.util.Map.Entry<String, Integer> y) {
                    return y.getValue() - x.getValue();
                }
            });
            sb.append("Mais ativos no fim: ");
            for (int i = 0; i < es.size() && i < 8; i++) {
                sb.append(es.get(i).getKey()).append(" x").append(es.get(i).getValue()).append("  ");
            }
            sb.append("\n");

            // 2) linhas-chave de falha (ultimas 600 linhas)
            sb.append("Linhas-chave:\n");
            int found = 0;
            for (int i = Math.max(0, mine.size() - 600); i < mine.size() && found < 14; i++) {
                String s = mine.get(i)[1];
                if (s.contains("Fatal signal") || s.contains("SIGSEGV") || s.contains("signal 11")
                        || s.contains("backtrace") || s.contains("AndroidRuntime") || s.contains("FATAL")
                        || s.contains("libunity") || s.contains("libil2cpp") || s.contains("abort")
                        || s.contains("Abort") || s.contains("tombstone") || s.contains("Crash")) {
                    sb.append(s.length() > 170 ? s.substring(0, 170) : s).append("\n");
                    found++;
                }
            }
            if (found == 0) sb.append("  (nenhuma)\n");

            // 3) ultimas linhas
            sb.append("Ultimas linhas:\n");
            for (int i = Math.max(0, mine.size() - 12); i < mine.size(); i++) {
                String s = mine.get(i)[1];
                sb.append(s.length() > 170 ? s.substring(0, 170) : s).append("\n");
            }
            return sb.toString();
        } catch (Throwable e) {
            return "(nao consegui ler o log: " + e + ")\n";
        }
    }

    private static String report(Activity a) {
        StringBuilder sb = new StringBuilder();
        sb.append("Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT)
                .append(")\n").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n\n");
        if (Build.VERSION.SDK_INT < 30) {
            sb.append("Este Android nao guarda o historico de fechamentos.\n");
        } else {
            try {
                List<?> list = exitList(a);
                if (list == null || list.isEmpty()) {
                    sb.append("Nenhum fechamento registrado ainda.\n");
                } else {
                    SimpleDateFormat f = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.US);
                    for (int i = 0; i < list.size(); i++) {
                        Object o = list.get(i);
                        Class<?> c = o.getClass();
                        int reason = (Integer) c.getMethod("getReason").invoke(o);
                        long ts = (Long) c.getMethod("getTimestamp").invoke(o);
                        long rss = (Long) c.getMethod("getRss").invoke(o);
                        int status = (Integer) c.getMethod("getStatus").invoke(o);
                        Object desc = c.getMethod("getDescription").invoke(o);
                        sb.append(f.format(new Date(ts))).append("  ").append(reasonName(reason)).append("\n");
                        sb.append("  status=").append(status).append("  memoria=").append(rss / 1024).append(" MB\n");
                        if (desc != null) sb.append("  ").append(desc).append("\n");
                        if (i == 0 && (reason == 5 || reason == 6)) sb.append(traceHint(o));
                        sb.append("\n");
                    }
                }
            } catch (Throwable e) {
                sb.append("Erro ao ler o historico: ").append(e).append("\n");
            }
        }
        sb.append("\nPulo de dialogos nativo: ").append(nativeSkipAvailable() ? "disponivel" : "indisponivel");
        sb.append("\nModo debug da cidade: ").append(nativeDebugAvailable() ? "disponivel" : "indisponivel").append("\n");
        sb.append("\nLog da execucao anterior:\n").append(logTail());
        String java = readText(new File(diagBase(a), "crash_java.txt"));
        if (java.length() > 0) {
            sb.append("\nUltimo erro Java:\n").append(java.length() > 1500 ? java.substring(0, 1500) : java);
        }
        return sb.toString();
    }

    private static void showDiag(final Activity a) {
        String text = report(a);
        writeText(new File(diagBase(a), "diagnostico.txt"), text);
        showText(a, "Diagnostico", text);
    }

    // Janela rolavel com o texto e os botoes Copiar / Fechar.
    private static void showText(final Activity a, String title, final String text) {
        TextView tv = new TextView(a);
        tv.setText(text);
        tv.setTextSize(11f);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(a, 16), dp(a, 8), dp(a, 16), dp(a, 8));
        ScrollView sv = new ScrollView(a);
        sv.addView(tv);
        new AlertDialog.Builder(a).setTitle(title).setView(sv)
                .setNeutralButton("Copiar", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        try {
                            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(ClipData.newPlainText("texto", text));
                            toast(a, "Copiado");
                        } catch (Throwable e) {
                            toast(a, "Nao consegui copiar: " + e);
                        }
                    }
                })
                .setPositiveButton("Fechar", null).show();
    }

    // Lista os arquivos de save (nome, tamanho, data) e mostra o comeco de cada um.
    // Serve para descobrir o formato do save (texto, binario ou criptografado). Nao altera nada.
    private static String inspectSave(Activity a) {
        StringBuilder sb = new StringBuilder();
        File data = new File(a.getApplicationInfo().dataDir);
        File[] roots = new File[] { new File(data, "shared_prefs"), new File(data, "files"), a.getExternalFilesDir(null) };
        String[] names = new String[] { "shared_prefs", "files", "externa" };
        int[] count = new int[] { 0 };
        for (int i = 0; i < roots.length; i++) {
            sb.append("== ").append(names[i]).append("\n");
            if (roots[i] == null || !roots[i].exists()) {
                sb.append("  (nao existe)\n");
                continue;
            }
            walk(roots[i], "", 0, sb, count);
        }
        if (count[0] >= 60) sb.append("\n(lista cortada em 60 arquivos)\n");
        return sb.toString();
    }

    private static void walk(File f, String rel, int depth, StringBuilder sb, int[] count) {
        File[] kids = f.listFiles();
        if (kids == null) return;
        java.util.Arrays.sort(kids);
        SimpleDateFormat df = new SimpleDateFormat("dd/MM HH:mm", Locale.US);
        for (int i = 0; i < kids.length && count[0] < 60; i++) {
            File k = kids[i];
            String name = k.getName();
            if (name.equals(BACKUP)) continue;
            if (k.isDirectory()) {
                if (depth < 3) {
                    sb.append("  ").append(rel).append(name).append("/\n");
                    walk(k, rel + name + "/", depth + 1, sb, count);
                }
                continue;
            }
            count[0]++;
            sb.append("  ").append(rel).append(name).append("  ").append(k.length()).append(" B  ")
                    .append(df.format(new Date(k.lastModified()))).append("\n");
            sb.append("    ").append(preview(k)).append("\n");
        }
    }

    // Primeiros 48 bytes: em hexadecimal e em texto (. para o que nao e imprimivel).
    private static String preview(File f) {
        try {
            InputStream in = new FileInputStream(f);
            byte[] b = new byte[48];
            int n;
            try {
                n = in.read(b);
            } finally {
                in.close();
            }
            if (n <= 0) return "(vazio)";
            StringBuilder hex = new StringBuilder();
            StringBuilder txt = new StringBuilder();
            for (int i = 0; i < n; i++) {
                int c = b[i] & 0xff;
                hex.append(String.format("%02x", c));
                txt.append(c >= 32 && c < 127 ? (char) c : '.');
            }
            return hex + "  |" + txt + "|";
        } catch (Throwable e) {
            return "(nao consegui ler: " + e + ")";
        }
    }

    // ------------------------------------------------------------- save / load

    private static boolean ignored(String name) {
        return name.equals(BACKUP) || name.equals(BACKUP + SaveBackupTransaction.STAGE_SUFFIX)
                || name.equals(BACKUP + SaveBackupTransaction.PREVIOUS_SUFFIX)
                || name.equals(PREFS_FILE) || name.equals("crash_java.txt")
                || name.equals("diagnostico.txt");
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
        SaveBackupTransaction.write(backupRoot(a), live(a), NAMES, SaveButton::ignored);
    }

    private static void restore(final Activity a) throws Exception {
        File root = SaveBackupTransaction.readable(backupRoot(a), NAMES);
        if (root == null) {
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

final class SaveBackupTransaction {
    interface Skip { boolean name(String value); }
    static final String STAGE_SUFFIX = ".writing";
    static final String PREVIOUS_SUFFIX = ".previous";

    static java.io.File previous(java.io.File root) {
        return new java.io.File(root.getParentFile(), root.getName() + PREVIOUS_SUFFIX);
    }

    // A restart between renames can leave only the previous complete copy.
    static java.io.File readable(java.io.File root, String[] names) {
        if (hasFolders(root, names)) return root;
        java.io.File old = previous(root);
        return hasFolders(old, names) ? old : null;
    }

    private static boolean hasFolders(java.io.File root, String[] names) {
        if (!root.isDirectory()) return false;
        for (String name : names)
            if (!new java.io.File(root, name).isDirectory()) return false;
        return true;
    }

    static void write(java.io.File root, java.io.File[] sources, String[] names, Skip skip)
            throws java.io.IOException {
        if (sources.length != names.length) throw new IllegalArgumentException();
        java.io.File stage = new java.io.File(root.getParentFile(), root.getName() + STAGE_SUFFIX);
        java.io.File old = previous(root);
        // Never adopt a staged directory left over from an interrupted write.
        remove(stage);
        mkdir(stage);
        try {
            int files = 0;
            for (int i = 0; i < sources.length; i++) {
                java.io.File out = new java.io.File(stage, names[i]);
                mkdir(out);
                if (sources[i] != null && sources[i].exists()) {
                    if (!sources[i].isDirectory()) throw new java.io.IOException("Pasta de save inválida");
                    files += copyTree(sources[i], out, skip);
                }
            }
            if (files == 0) throw new java.io.IOException("Nenhum arquivo de save encontrado");
            if (hasFolders(root, names)) {
                remove(old);
                if (!root.renameTo(old)) throw new java.io.IOException("Não consegui preservar o backup");
            } else if (root.exists()) {
                // Don't remove an unrecognized existing backup.
                throw new java.io.IOException("Backup antigo incompleto; mantido sem alterações");
            }
            if (!stage.renameTo(root)) {
                if (!root.exists() && old.isDirectory()) old.renameTo(root);
                throw new java.io.IOException("Não consegui concluir o backup novo");
            }
        } finally {
            if (stage.exists()) {
                try { remove(stage); } catch (java.io.IOException ignored) { /* Retry on next save. */ }
            }
        }
    }

    private static int copyTree(java.io.File src, java.io.File dest, Skip skip)
            throws java.io.IOException {
        int files = 0;
        for (java.io.File child : entries(src)) {
            if (skip.name(child.getName())) continue;
            java.io.File expected = new java.io.File(src.getCanonicalFile(), child.getName());
            if (!expected.equals(child.getCanonicalFile()))
                throw new java.io.IOException("Link inesperado na pasta de save");
            java.io.File out = new java.io.File(dest, child.getName());
            if (child.isDirectory()) {
                mkdir(out);
                files += copyTree(child, out, skip);
            } else if (child.isFile()) {
                copyFile(child, out);
                files++;
            } else {
                throw new java.io.IOException("Arquivo de save indisponível");
            }
        }
        return files;
    }

    private static void copyFile(java.io.File src, java.io.File dst) throws java.io.IOException {
        java.security.MessageDigest digest = sha256();
        try (java.io.FileInputStream in = new java.io.FileInputStream(src);
                java.io.FileOutputStream out = new java.io.FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) != -1;) {
                digest.update(buf, 0, n);
                out.write(buf, 0, n);
            }
            out.getFD().sync();
        }
        byte[] expected = digest.digest();
        if (!java.util.Arrays.equals(expected, hash(dst)) || !java.util.Arrays.equals(expected, hash(src)))
            throw new java.io.IOException("Um arquivo de save mudou durante a cópia");
    }

    private static java.security.MessageDigest sha256() {
        try { return java.security.MessageDigest.getInstance("SHA-256"); }
        catch (java.security.NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }

    private static byte[] hash(java.io.File f) throws java.io.IOException {
        java.security.MessageDigest digest = sha256();
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) != -1;) digest.update(buf, 0, n);
        }
        return digest.digest();
    }

    private static java.io.File[] entries(java.io.File f) throws java.io.IOException {
        java.io.File[] children = f.listFiles();
        if (children == null) throw new java.io.IOException("Não consegui ler a pasta de save");
        return children;
    }

    private static void mkdir(java.io.File f) throws java.io.IOException {
        if (!f.mkdir()) throw new java.io.IOException("Não consegui preparar a cópia de save");
    }

    private static void remove(java.io.File f) throws java.io.IOException {
        if (!f.exists()) return;
        if (!f.getCanonicalFile().equals(new java.io.File(f.getParentFile().getCanonicalFile(), f.getName())))
            throw new java.io.IOException("Pasta de backup inesperada; mantida sem alterações");
        if (f.isDirectory()) for (java.io.File c : entries(f)) remove(c);
        if (!f.delete()) throw new java.io.IOException("Não consegui limpar uma cópia temporária");
    }
}
