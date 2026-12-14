package com.centrals10.assistente;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/** Chama o assistente de voz da Central S10 e fecha (não tem tela própria). */
public class Abrir extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            startActivity(new Intent().setClassName("com.centrals10.app", "com.centrals10.app.AssistenteActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        } catch (Exception e) {
            Toast.makeText(this, "Atualize a Central S10", Toast.LENGTH_LONG).show();
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
