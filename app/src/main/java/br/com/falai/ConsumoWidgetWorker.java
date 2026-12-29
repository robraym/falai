package br.com.falai;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

/** Atualiza o widget de consumo a cada 15 minutos. */
public final class ConsumoWidgetWorker extends Worker {
    public ConsumoWidgetWorker(@NonNull Context context, @NonNull WorkerParameters parameters) { super(context, parameters); }
    @NonNull @Override public Result doWork() { ConsumoWidget.refresh(getApplicationContext()); return Result.success(); }
}
