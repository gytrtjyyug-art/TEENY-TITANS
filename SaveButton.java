package com.ttmod;

import android.app.Activity;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Botões "Salvar" e "Carregar" no canto superior direito do jogo.
 * Salvar: copia shared_prefs, files e a pasta externa do app para <externa>/save_backup.
 * Carregar: apaga o estado atual, copia o backup de volta e fecha o jogo (abra de novo).
 */
public class SaveButton {
    private static final String BACKUP = "save_backup";
    private static final String[] NAMES = { "shared_prefs", "files", "external" };

    public static void install(final Activity a) {
        a.runOnUiThread(new Runnable() {
            public void run() {
                LinearLayout row = new LinearLayout(a);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.addView(makeButton(a, "Salvar", true));
                row.addView(makeButton(a, "Carregar", false));
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.END);
                a.addContentView(row, lp);
            }
        });
    }

    private static Button makeButton(final Activity a, String label, final boolean save) {
        Button b = new Button(a);
        b.setText(label);
        b.setTextSize(12f);
        b.setAlpha(0.6f);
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

    private static File[] live(Activity a) {
        File data = new File(a.getApplicationInfo().dataDir);
        return new File[] {
            new File(data, "shared_prefs"),
            new File(data, "files"),
            a.getExternalFilesDir(null)
        };
    }

    private static File backupRoot(Activity a) {
        return new File(a.getExternalFilesDir(null), BACKUP);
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
        new Handler().postDelayed(new Runnable() {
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
                if (k.getName().equals(BACKUP)) continue;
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

    // Apaga o conteúdo de uma pasta, preservando a pasta de backup.
    private static void clear(File dir) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (k.getName().equals(BACKUP)) continue;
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
