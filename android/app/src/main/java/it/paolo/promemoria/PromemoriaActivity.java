package it.paolo.promemoria;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Finestra a schermo intero usata soprattutto quando il telefono è silenzioso. */
public class PromemoriaActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }

        Intent intent = getIntent();
        String testo = intent == null ? "" : intent.getStringExtra("testo");
        long quando = intent == null ? 0L : intent.getLongExtra("quando", 0L);
        String id = intent == null ? "" : intent.getStringExtra("id");
        if (TextUtils.isEmpty(testo)) testo = "Promemoria";

        LinearLayout radice = new LinearLayout(this);
        radice.setOrientation(LinearLayout.VERTICAL);
        radice.setGravity(Gravity.CENTER);
        radice.setPadding(dp(28), dp(36), dp(28), dp(36));
        radice.setBackgroundColor(Color.parseColor("#101319"));

        TextView titolo = new TextView(this);
        titolo.setText("⏰ " + Impostazioni.nome(this));
        titolo.setTextColor(Color.WHITE);
        titolo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f);
        titolo.setTypeface(Typeface.DEFAULT_BOLD);
        titolo.setGravity(Gravity.CENTER);

        TextView messaggio = new TextView(this);
        messaggio.setText(testo);
        messaggio.setTextColor(Color.parseColor("#E8EAF6"));
        messaggio.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f);
        messaggio.setLineSpacing(0f, 1.25f);
        messaggio.setGravity(Gravity.CENTER);
        messaggio.setPadding(0, dp(20), 0, 0);

        LinearLayout blocco = new LinearLayout(this);
        blocco.setOrientation(LinearLayout.VERTICAL);
        blocco.setGravity(Gravity.CENTER);
        blocco.addView(titolo);
        blocco.addView(messaggio);

        if (quando > 0) {
            TextView dataOra = new TextView(this);
            dataOra.setText("🕒 " + dataOraLeggibile(quando));
            dataOra.setTextColor(Color.parseColor("#B9C0FF"));
            dataOra.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
            dataOra.setTypeface(Typeface.DEFAULT_BOLD);
            dataOra.setGravity(Gravity.CENTER);
            dataOra.setPadding(0, dp(18), 0, 0);
            blocco.addView(dataOra);
        }

        ScrollView scorrimento = new ScrollView(this);
        scorrimento.addView(blocco);

        Button fatto = new Button(this);
        fatto.setText("Ho visto");
        fatto.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        fatto.setAllCaps(false);
        fatto.setOnClickListener(v -> {
            if (!TextUtils.isEmpty(id)) NotificationHelper.annulla(this, id);
            finish();
        });

        radice.addView(scorrimento, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        radice.addView(fatto, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        setContentView(radice);
    }

    private String dataOraLeggibile(long quando) {
        SimpleDateFormat formato = new SimpleDateFormat("EEEE d MMMM yyyy 'alle' HH:mm", Locale.ITALIAN);
        return formato.format(new Date(quando));
    }

    private int dp(int valore) {
        float scala = getResources().getDisplayMetrics().density;
        return Math.round(valore * scala);
    }
}
