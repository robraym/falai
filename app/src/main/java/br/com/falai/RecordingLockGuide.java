package br.com.falai;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.view.ViewGroup;

/** Overlay above the held microphone: slide upward into the lock to keep recording. */
final class RecordingLockGuide extends View {
    private final ViewGroup host;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final Path shackle = new Path();
    private final Runnable hide = this::dismiss;
    private ValueAnimator bounce;
    private ValueAnimator closing;
    private float progress, arrowOffset, closeProgress;
    private boolean locked, dismissed;

    static RecordingLockGuide show(View microphone) {
        ViewGroup row = (ViewGroup) microphone.getParent();
        ViewGroup host = row.getParent() instanceof ViewGroup ? (ViewGroup) row.getParent() : row;
        RecordingLockGuide guide = new RecordingLockGuide(host);
        int[] buttonPosition = new int[2], hostPosition = new int[2];
        microphone.getLocationOnScreen(buttonPosition); host.getLocationOnScreen(hostPosition);
        int width = microphone.getWidth(), height = Ui.dp(host.getContext(), 96);
        int x = Math.max(0, Math.min(host.getWidth() - width,
                buttonPosition[0] - hostPosition[0] + microphone.getWidth() / 2 - width / 2));
        int y = Math.max(host.getPaddingTop(), buttonPosition[1] - hostPosition[1] - height - Ui.dp(host.getContext(), 10));
        guide.layout(x, y, x + width, y + height);
        host.getOverlay().add(guide);
        guide.setAlpha(0); guide.setTranslationY(Ui.dp(host.getContext(), 8));
        guide.animate().alpha(1).translationY(0).setDuration(160).start();
        if (android.os.Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()) {
            guide.bounce = ValueAnimator.ofFloat(0, Ui.dp(host.getContext(), 5), 0);
            guide.bounce.setDuration(1000); guide.bounce.setRepeatCount(ValueAnimator.INFINITE);
            guide.bounce.addUpdateListener(animation -> {
                guide.arrowOffset = (float) animation.getAnimatedValue(); guide.invalidate();
            });
            guide.bounce.start();
        }
        return guide;
    }

    private RecordingLockGuide(ViewGroup host) {
        super(host.getContext()); this.host = host;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void progress(float value) {
        progress = Math.max(0, Math.min(1, value));
        setTranslationY(-Ui.dp(getContext(), 18) * progress); invalidate();
    }

    void lock() {
        if (dismissed) return;
        locked = true;
        if (bounce != null) bounce.cancel();
        animate().cancel();
        setAlpha(1);
        final float from = progress;
        closing = ValueAnimator.ofFloat(0, 1); closing.setDuration(420);
        closing.setInterpolator(new android.view.animation.DecelerateInterpolator());
        closing.addUpdateListener(animation -> {
            float phase = (float) animation.getAnimatedValue();
            progress = from + (1 - from) * Math.min(1, phase * 3);
            closeProgress = Math.min(1, phase * 2.5f);
            float lift = Math.max(0, (phase - .55f) / .45f);
            setTranslationY(-Ui.dp(getContext(), 18) - Ui.dp(getContext(), 34) * lift);
            setAlpha(1 - lift);
            float scale = 1 + .1f * (float) Math.sin(closeProgress * Math.PI);
            setPivotX(getWidth() / 2f); setPivotY(getWidth() / 2f);
            setScaleX(scale); setScaleY(scale); invalidate();
        });
        closing.start(); postDelayed(hide, 440);
    }

    void dismiss() {
        if (dismissed) return;
        dismissed = true; removeCallbacks(hide); animate().cancel();
        if (bounce != null) { bounce.cancel(); bounce = null; }
        if (closing != null) { closing.cancel(); closing = null; }
        host.getOverlay().remove(this);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float density = getResources().getDisplayMetrics().density;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(locked ? Appearance.soft(getContext()) : getContext().getColor(R.color.card));
        float height = getHeight() - progress * (getHeight() - getWidth());
        canvas.drawRoundRect(0, 0, getWidth(), height, getWidth() / 2f, getWidth() / 2f, paint);
        int glyphSave = canvas.save();
        float glyphSize = 28 * density;
        canvas.translate((getWidth() - glyphSize) / 2f, (getWidth() - glyphSize) / 2f);
        canvas.scale(glyphSize / 24f, glyphSize / 24f);
        paint.setColor(locked ? Appearance.primary(getContext()) : getContext().getColor(R.color.text_primary));
        canvas.drawRoundRect(5, 10, 19, 22, 2, 2, paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.4f); paint.setStrokeCap(Paint.Cap.ROUND);
        int shackleSave = canvas.save();
        // The open shackle swings shut, then the complete lock rises away.
        float open = locked ? 1 - closeProgress : progress * .7f;
        canvas.rotate(-24 * open, 17, 10); canvas.translate(0, -3 * open);
        shackle.reset(); shackle.moveTo(7, 10); shackle.lineTo(7, 7);
        shackle.cubicTo(7, 0, 17, 0, 17, 7); shackle.lineTo(17, 10);
        canvas.drawPath(shackle, paint); canvas.restoreToCount(shackleSave);
        canvas.restoreToCount(glyphSave);
        if (locked) return;
        float center = getWidth() / 2f;
        float y = height - 20 * density - arrowOffset;
        paint.setColor(Appearance.primary(getContext())); paint.setStrokeWidth(2 * density);
        paint.setAlpha(Math.round(255 * (1 - progress)));
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
        arrow.reset(); arrow.moveTo(center - 5 * density, y + 5 * density);
        arrow.lineTo(center, y); arrow.lineTo(center + 5 * density, y + 5 * density);
        canvas.drawPath(arrow, paint);
    }
}
