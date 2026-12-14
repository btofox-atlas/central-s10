package com.centrals10.assistente;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/**
 * Botão NAVI do rádio: avisa a Central S10 para abrir o assistente de voz (janela por cima do que estiver na tela)
 * e fecha. Não abre nenhuma tela da Central. Se a Central não responder (parada), abre a tela dela como reserva.
 */
public class Abrir extends Activity {
    private boolean pronto = false;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = new Intent("com.centrals10.app.ASSISTENTE")
            .setClassName("com.centrals10.app", "com.centrals10.app.AssistenteReceiver")
            .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES | Intent.FLAG_RECEIVER_FOREGROUND);
        sendOrderedBroadcast(i, null, new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent r) { terminar(getResultCode() == RESULT_OK); }
        }, new Handler(Looper.getMainLooper()), RESULT_CANCELED, null, null);
        new Handler(Looper.getMainLooper()).postDelayed(() -> terminar(false), 2500);
    }

    private void terminar(boolean ok) {
        if (pronto) return;
        pronto = true;
        if (!ok) {
            try {
                startActivity(new Intent().setClassName("com.centrals10.app", "com.centrals10.app.AssistenteActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            } catch (Exception e) {
                Toast.makeText(this, "Atualize a Central S10", Toast.LENGTH_LONG).show();
            }
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
