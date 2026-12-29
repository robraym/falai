package br.com.falai;

import android.app.Activity;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.BitmapShader;
import android.graphics.Matrix;
import android.graphics.Shader;
import android.os.Build;
import android.util.SizeF;
import android.widget.RemoteViews;
import java.text.NumberFormat;
import java.util.HashMap;
import java.util.Locale;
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

    /** Foto estática do perfil do usuário logado; sem animação. */
    private static void fetchFoto(Context context) {
        try {
            if (!Backend.ready() || Backend.uid().isEmpty()) return;
            String uid = Backend.uid();
            Bitmap cached = AvatarView.cachedPhoto(uid);
            com.google.firebase.firestore.DocumentSnapshot doc = com.google.android.gms.tasks.Tasks.await(
                Backend.db().collection("profilePhotos").document(uid).get(), 10, java.util.concurrent.TimeUnit.SECONDS);
            String encoded = doc == null ? null : doc.getString("photo");
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("foto_uid", uid)
                .putString("foto", encoded == null ? "" : encoded).apply();
            if (encoded != null) AvatarView.cachePhoto(uid, ProfilePhotos.decode(encoded));
            else if (cached == null) AvatarView.cachePhoto(uid, null);
        } catch (Exception ignored) { /* mantém foto anterior/fallback */ }
    }

    private static Bitmap fotoCircular(Context context) {
        String encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("foto", "");
        Bitmap source = ProfilePhotos.decode(encoded);
        if (source == null) return null;
        int size = 192;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        BitmapShader shader = new BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix matrix = new Matrix();
        matrix.setScale((float) size / source.getWidth(), (float) size / source.getHeight());
        shader.setLocalMatrix(matrix); paint.setShader(shader);
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);
        return out;
    }

    private static void fetch(Context context) {
        fetchFoto(context);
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
            JSONObject leituras = json.getJSONObject("leituras");
            JSONObject gravacoes = json.getJSONObject("gravacoes");
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt("leituras", leituras.optInt("percentual", -1))
                .putLong("leituras_usado", leituras.optLong("usado", -1))
                .putLong("leituras_limite", leituras.optLong("limite", -1))
                .putInt("gravacoes", gravacoes.optInt("percentual", -1))
                .putLong("gravacoes_usado", gravacoes.optLong("usado", -1))
                .putLong("gravacoes_limite", gravacoes.optLong("limite", -1))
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
        long leiturasUsado = prefs.getLong("leituras_usado", -1), leiturasLimite = prefs.getLong("leituras_limite", -1);
        long gravacoesUsado = prefs.getLong("gravacoes_usado", -1), gravacoesLimite = prefs.getLong("gravacoes_limite", -1);
        long atualizado = prefs.getLong("atualizado", 0);
        RemoteViews views;
        if (Build.VERSION.SDK_INT >= 31) {
            Map<SizeF, RemoteViews> tamanhos = new HashMap<>();
            tamanhos.put(new SizeF(110f, 110f), preencher(context, R.layout.widget_consumo_pequeno, leituras, leiturasUsado, leiturasLimite, gravacoes, gravacoesUsado, gravacoesLimite, atualizado));
            tamanhos.put(new SizeF(250f, 110f), preencher(context, R.layout.widget_consumo, leituras, leiturasUsado, leiturasLimite, gravacoes, gravacoesUsado, gravacoesLimite, atualizado));
            views = new RemoteViews(tamanhos);
        } else {
            views = preencher(context, R.layout.widget_consumo, leituras, leiturasUsado, leiturasLimite, gravacoes, gravacoesUsado, gravacoesLimite, atualizado);
        }
        manager.updateAppWidget(id, views);
    }

    private static String usadoLimite(long usado, long limite) {
        if (usado < 0 || limite <= 0) return "--";
        NumberFormat formato = NumberFormat.getIntegerInstance(new Locale("pt", "BR"));
        return formato.format(usado) + "/" + formato.format(limite);
    }

    private static RemoteViews preencher(Context context, int layout, int leituras, long leiturasUsado, long leiturasLimite,
                                         int gravacoes, long gravacoesUsado, long gravacoesLimite, long atualizado) {
        RemoteViews views = new RemoteViews(context.getPackageName(), layout);
        Bitmap foto = fotoCircular(context);
        if (foto != null) views.setImageViewBitmap(R.id.widget_foto, foto);
        else views.setImageViewResource(R.id.widget_foto, R.mipmap.ic_launcher);
        views.setTextViewText(R.id.widget_renova, renovaTexto());
        views.setTextViewText(R.id.widget_leituras_valor, usadoLimite(leiturasUsado, leiturasLimite));
        views.setTextViewText(R.id.widget_gravacoes_valor, usadoLimite(gravacoesUsado, gravacoesLimite));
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
