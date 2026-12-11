package com.konkril.navaraobd;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Arranca el servicio al encender la radio (si está activado en Ajustes). */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        Prefs p = new Prefs(c);
        if (p.autoStart() && !p.deviceAddr().isEmpty()) ObdService.start(c);
    }
}
