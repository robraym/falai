package br.com.falai;

import android.app.Activity;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.SizeF;
import android.widget.RemoteViews;
import java.util.HashMap;
import java.util.Map;
import androidx.appcompat.app.AlertDialog;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.json.JSONObject;

/** Widget fixo de consumo do dia do Falaí (sem configurações). */
public final class ConsumoWidget extends AppWidgetProvider {
    private static final String PREFS = "widget_consumo";

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) render(context, manager, id);
        refresh(context);
        schedulePeriodic(context);
    }
    /** Busca o uso agora e redesenha; chamado ao enviar/receber mensagem. */
    static void refresh(Context context) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            fetch(app);
            AppWidgetManager m = AppWidgetManager.getInstance(app);
            for (int id : m.getAppWidgetIds(new ComponentName(app, ConsumoWidget.class))) render(app, m, id);
        }).start();
    }
    /** Periódico curto (15 min, mínimo do WorkManager); o sistema também chama a cada 30 min. */
    private static void schedulePeriodic(Context context) {
        androidx.work.PeriodicWorkRequest request = new androidx.work.PeriodicWorkRequest.Builder(
                ConsumoWidgetWorker.class, 15, java.util.concurrent.TimeUnit.MINUTES)
            .setConstraints(new androidx.work.Constraints.Builder()
                .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build()).build();
        androidx.work.WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "consumo-widget", androidx.work.ExistingPeriodicWorkPolicy.KEEP, request);
    }

    private static void fetch(Context context) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(BuildConfig.WORKER_URL + "/v1/usage").openConnection();
            conn.setConnectTimeout(10000); conn.setReadTimeout(15000);
            conn.setRequestProperty("User-Agent", "Falai/" + BuildConfig.VERSION_NAME + " (Android)");
            if (conn.getResponseCode() != 200) return;
            StringBuilder body = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line; while ((line = reader.readLine()) != null) body.append(line);
            }
            JSONObject json = new JSONObject(body.toString());
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt("leituras", json.getJSONObject("leituras").optInt("percentual", -1))
                .putInt("gravacoes", json.getJSONObject("gravacoes").optInt("percentual", -1))
                .putInt("cloudflare", json.optJSONObject("cloudflare") == null ? -1 :
                    json.getJSONObject("cloudflare").optJSONObject("workerRequests") == null ? -1 :
                    json.getJSONObject("cloudflare").getJSONObject("workerRequests").optInt("percentual", -1))
                .putLong("atualizado", System.currentTimeMillis()).apply();
        } catch (Exception ignored) {
            // Sem dados ainda: o widget mostra "--" e o renova calculado localmente.
        } finally { if (conn != null) conn.disconnect(); }
    }

    static String renovaTexto() {
        ZoneId pacifico = ZoneId.of("America/Los_Angeles");
        ZonedDateTime agora = ZonedDateTime.now(pacifico);
        ZonedDateTime renova = agora.toLocalDate().plusDays(1).atStartOfDay(pacifico);
        Duration falta = Duration.between(Instant.now(), renova.toInstant());
        long horas = falta.toHours(), minutos = falta.toMinutes() % 60;
        if (horas > 0) return "renova em " + horas + "h" + (minutos > 0 ? " " + minutos + "min" : "");
        return "renova em " + Math.max(1, minutos) + "min";
    }

    private static void render(Context context, AppWidgetManager manager, int id) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int leituras = prefs.getInt("leituras", -1), gravacoes = prefs.getInt("gravacoes", -1);
        long atualizado = prefs.getLong("atualizado", 0);
        RemoteViews views;
        if (Build.VERSION.SDK_INT >= 31) {
            Map<SizeF, RemoteViews> tamanhos = new HashMap<>();
            tamanhos.put(new SizeF(110f, 110f), preencher(context, R.layout.widget_consumo_pequeno, leituras, gravacoes, atualizado));
            tamanhos.put(new SizeF(250f, 110f), preencher(context, R.layout.widget_consumo, leituras, gravacoes, atualizado));
            views = new RemoteViews(tamanhos);
        } else {
            views = preencher(context, R.layout.widget_consumo, leituras, gravacoes, atualizado);
        }
        manager.updateAppWidget(id, views);
    }

    private static RemoteViews preencher(Context context, int layout, int leituras, int gravacoes, long atualizado) {
        RemoteViews views = new RemoteViews(context.getPackageName(), layout);
        views.setTextViewText(R.id.widget_renova, renovaTexto());
        views.setTextViewText(R.id.widget_leituras_valor, leituras < 0 ? "--" : "~" + leituras + "%");
        views.setTextViewText(R.id.widget_gravacoes_valor, gravacoes < 0 ? "--" : "~" + gravacoes + "%");
        views.setProgressBar(R.id.widget_leituras_barra, 100, Math.max(0, Math.min(100, leituras)), false);
        views.setProgressBar(R.id.widget_gravacoes_barra, 100, Math.max(0, Math.min(100, gravacoes)), false);
        String rodape;
        if (leituras >= 100 || gravacoes >= 100) rodape = "⚠ cota do dia acabou · " + renovaTexto();
        else if (leituras >= 80 || gravacoes >= 80) rodape = "⚠ consumo alto hoje · " + renovaTexto();
        else rodape = atualizado == 0 ? "Cloudflare real - Firestore estimado" : "Cloudflare real - Firestore estimado - " + atualizadoTexto(atualizado);
        views.setTextViewText(R.id.widget_atualizado, rodape);
        views.setTextColor(R.id.widget_atualizado, (leituras >= 80 || gravacoes >= 80) ? 0xFFFFC46B : 0xFF8C8C91);
        Intent open = new Intent(context, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        views.setOnClickPendingIntent(R.id.widget_root,
            PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        return views;
    }

    private static String atualizadoTexto(long quando) {
        long minutos = (System.currentTimeMillis() - quando) / 60000;
        if (minutos < 1) return "atualizado agora";
        if (minutos < 60) return "atualizado há " + minutos + "min";
        return "atualizado há " + (minutos / 60) + "h";
    }

    /** Na primeira abertura, pede para adicionar o widget na tela inicial (uma vez, sem travar). */
    static void maybeRequestPin(Activity activity) {
        SharedPreferences prefs = activity.getPreferences(Context.MODE_PRIVATE);
        if (prefs.getBoolean("widget_consumo_prompted", false)) return;
        AppWidgetManager manager = AppWidgetManager.getInstance(activity);
        if (manager.getAppWidgetIds(new ComponentName(activity, ConsumoWidget.class)).length > 0) return;
        prefs.edit().putBoolean("widget_consumo_prompted", true).apply();
        new AlertDialog.Builder(activity)
            .setTitle("Widget de consumo")
            .setMessage("Quer colocar o widget do Falaí na tela inicial? Ele mostra o consumo do dia (Cloudflare contado de verdade) e quando renova, igual ao Uso Muse.")
            .setPositiveButton("Adicionar", (dialog, which) -> requestPin(activity, manager))
            .setNegativeButton("Agora não", null)
            .show();
    }

    private static void requestPin(Activity activity, AppWidgetManager manager) {
        boolean pediu = Build.VERSION.SDK_INT >= 26 && manager.isRequestPinAppWidgetSupported()
            && manager.requestPinAppWidget(new ComponentName(activity, ConsumoWidget.class), null, null);
        if (!pediu) {
            new AlertDialog.Builder(activity)
                .setTitle("Adicionar o widget")
                .setMessage("Segure o dedo num espaço livre da tela inicial, toque em Widgets, ache o Falaí e arraste o widget de consumo para a tela.")
                .setPositiveButton("Entendi", null).show();
        }
    }
}
