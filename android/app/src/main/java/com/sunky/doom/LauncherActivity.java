package com.sunky.doom;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Pick your WAD file once, then play. */
public class LauncherActivity extends Activity {
    private static final int PICK = 1;

    private TextView status, message;
    private Button play;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setPadding(pad, pad, pad, pad);

        status = new TextView(this);
        status.setTextSize(18);
        status.setGravity(Gravity.CENTER);
        column.addView(status);

        play = new Button(this);
        play.setText("Jugar");
        play.setOnClickListener(v -> startGame());
        column.addView(play);

        Button pick = new Button(this);
        pick.setText("Elegir archivo WAD");
        pick.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, PICK);
        });
        column.addView(pick);

        message = new TextView(this);
        message.setGravity(Gravity.CENTER);
        column.addView(message);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(column);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private File wadDir() {
        return new File(getFilesDir(), "iwad");
    }

    private File installed() {
        for (String name : Wad.NAMES) {
            File file = new File(wadDir(), name);
            if (file.isFile()) return file;
        }
        return null;
    }

    /** Savegames and settings are kept per game. */
    private File homeDir(File wad) {
        File dir = new File(getFilesDir(), "saves/" + wad.getName().replace(".wad", ""));
        dir.mkdirs();
        return dir;
    }

    private void refresh() {
        File wad = installed();
        play.setVisibility(wad == null ? View.GONE : View.VISIBLE);
        status.setText(wad == null
                ? "Elige el archivo .wad de tu juego (por ejemplo DOOM1.WAD o DOOM2.WAD)."
                : "Juego instalado: " + wad.getName());
        if (wad != null) {
            File error = new File(homeDir(wad), "doom_error.txt");
            if (error.isFile()) {
                message.setText("El juego se cerro con este error:\n" + read(error));
            }
        }
    }

    private static String read(File file) {
        byte[] buffer = new byte[1024];
        try (InputStream in = new FileInputStream(file)) {
            int n = in.read(buffer);
            return n > 0 ? new String(buffer, 0, n, StandardCharsets.UTF_8) : "";
        } catch (IOException e) {
            return e.getMessage();
        }
    }

    private void startGame() {
        File wad = installed();
        if (wad == null) return;
        message.setText("");
        Intent intent = new Intent(this, GameActivity.class);
        intent.putExtra(GameActivity.WAD_DIR, wadDir().getAbsolutePath());
        intent.putExtra(GameActivity.HOME_DIR, homeDir(wad).getAbsolutePath());
        startActivity(intent);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK || result != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        message.setText("Copiando...");
        play.setEnabled(false);
        new Thread(() -> {
            String error = install(uri);
            runOnUiThread(() -> {
                message.setText(error == null ? "Listo." : error);
                play.setEnabled(true);
                refresh();
            });
        }).start();
    }

    /** Copies the picked file into the app. Returns an error text or null. */
    private String install(Uri uri) {
        File temp = new File(getCacheDir(), "import.wad");
        try {
            try (InputStream in = getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(temp)) {
                if (in == null) throw new IOException("No se pudo abrir el archivo.");
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    out.write(buffer, 0, n);
                }
            }
            String name = Wad.engineName(temp, displayName(uri));
            wadDir().mkdirs();
            for (String old : Wad.NAMES) {
                new File(wadDir(), old).delete();
            }
            if (!temp.renameTo(new File(wadDir(), name))) {
                throw new IOException("No se pudo guardar el archivo.");
            }
            return null;
        } catch (IOException | SecurityException e) {
            return e.getMessage();
        } finally {
            temp.delete();
        }
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(
                uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && cursor.getString(0) != null) {
                return cursor.getString(0);
            }
        }
        return "";
    }
}
