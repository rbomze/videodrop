package com.rbomze.videodropper;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/**
 * Opens when a videodrop://setup link is scanned (the QR code in the VideoDrop app on the TV).
 * Any app or web page can open such a link, so nothing is saved until the user confirms.
 */
public class ProvisionActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String[] error = new String[1];
        Provision pv = Provision.parse(getIntent().getDataString(), error);
        if (pv == null) {
            Toast.makeText(this, error[0], Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        SharedPreferences p = Store.prefs(this);
        String current = p.getString("ip", "");
        String replaces = current.isEmpty() ? "" : "\n\nThis replaces the current setup (" + current + ":" + p.getInt("port", 8765) + ").";
        new AlertDialog.Builder(this)
            .setTitle("Set up this TV?")
            .setMessage(pv.host + ":" + pv.port + "\n\nCertificate fingerprint:\n" + pv.fingerprint.substring(0, 23) + "…"
                + "\n\nThe password and the certificate from the link will be saved." + replaces
                + "\n\nOnly continue if you scanned this code on your own TV.")
            .setPositiveButton("Set up", (d, w) -> save(pv))
            .setNegativeButton("Cancel", (d, w) -> finish())
            .setOnCancelListener(d -> finish())
            .show();
    }

    private void save(Provision pv) {
        // the code came from the TV's own screen, so its fingerprint is what the TV's certificate must match
        Store.prefs(this).edit()
            .putString("ip", pv.host).putInt("port", pv.port).putString("token", pv.token).putBoolean("https", true)
            .putString("pinKey", pv.host + ":" + pv.port).putString("pinFp", pv.fingerprint).apply();
        Toast.makeText(this, "Connecting to the TV…", Toast.LENGTH_SHORT).show();
        final DropClient.Config cfg = Store.load(this);
        final Handler ui = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            DropClient.Result r = DropClient.send(cfg, DropClient.TEST_URL);
            ui.post(() -> {
                Toast.makeText(getApplicationContext(), (r.ok() ? "✓ " : "⚠ ") + r.msg, Toast.LENGTH_LONG).show();
                // show the new settings in a fresh settings screen
                startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                finish();
            });
        }).start();
    }
}
