package br.com.falai;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import androidx.annotation.NonNull;

/** A brief pop and radiating dots, drawn outside the reaction badge without changing layout. */
final class ReactionBurst extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float centerX, centerY, density;
    private final boolean smoke;
    private final int smokeColor;
    private float progress;

    private ReactionBurst(float centerX, float centerY, float density, boolean smoke, int smokeColor) {
        this.centerX = centerX; this.centerY = centerY; this.density = density;
        this.smoke = smoke; this.smokeColor = smokeColor;
    }

    static void play(View badge) {
        if (!badge.isAttachedToWindow() || (android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled())) return;
        View host = badge.getRootView();
        int[] badgePos = new int[2], hostPos = new int[2];
        badge.getLocationOnScreen(badgePos); host.getLocationOnScreen(hostPos);
        float density = badge.getResources().getDisplayMetrics().density;
        ReactionBurst burst = new ReactionBurst(badgePos[0] - hostPos[0] + badge.getWidth() / 2f,
                badgePos[1] - hostPos[1] + badge.getHeight() / 2f, density, false, Color.WHITE);
        burst.setBounds(0, 0, host.getWidth(), host.getHeight());
        host.getOverlay().add(burst);
        badge.setPivotX(badge.getWidth() / 2f); badge.setPivotY(badge.getHeight() / 2f);
        android.animation.ObjectAnimator pop = android.animation.ObjectAnimator.ofPropertyValuesHolder(badge,
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, .35f, 1.5f, .88f, 1f),
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, .35f, 1.5f, .88f, 1f));
        pop.setDuration(460); pop.start();
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(650); animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(value -> { burst.progress = (float) value.getAnimatedValue(); burst.invalidateSelf(); });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) { host.getOverlay().remove(burst); }
        });
        animator.start();
    }

    static void remove(View badge, boolean lastReaction) {
        if (!badge.isAttachedToWindow() || (android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled())) return;
        View host = badge.getRootView();
        int[] badgePos = new int[2], hostPos = new int[2];
        badge.getLocationOnScreen(badgePos); host.getLocationOnScreen(hostPos);
        float density = badge.getResources().getDisplayMetrics().density;
        ReactionBurst smoke = new ReactionBurst(badgePos[0] - hostPos[0] + badge.getWidth() / 2f,
                badgePos[1] - hostPos[1] + badge.getHeight() / 2f, density, true,
                Appearance.dark(badge.getContext()) ? Color.rgb(220, 225, 225) : Color.rgb(130, 140, 140));
        smoke.setBounds(0, 0, host.getWidth(), host.getHeight()); host.getOverlay().add(smoke);
        if (lastReaction) {
            badge.animate().cancel();
            badge.animate().alpha(0f).scaleX(.55f).scaleY(.55f).setDuration(220).start();
        }
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(650); animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(value -> { smoke.progress = (float) value.getAnimatedValue(); smoke.invalidateSelf(); });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) { host.getOverlay().remove(smoke); }
        });
        animator.start();
    }

    @Override public void draw(@NonNull Canvas canvas) {
        if (smoke) {
            paint.setColor(smokeColor); paint.setAlpha(Math.round(120 * (1f - progress)));
            for (int i = 0; i < 5; i++) {
                float dx = (i - 2) * (2f + 3f * progress) * density;
                float dy = (Math.abs(i - 2) * 2f - 22f * progress) * density;
                canvas.drawCircle(centerX + dx, centerY + dy, (3f + 4f * progress) * density, paint);
            }
            return;
        }
        float distance = (10f + 22f * progress) * density;
        paint.setColor(Color.rgb(255, 184, 68)); paint.setAlpha(Math.round(230 * (1f - progress)));
        for (int i = 0; i < 10; i++) {
            double angle = Math.PI * 2 * i / 10 + .2;
            canvas.drawCircle(centerX + (float) Math.cos(angle) * distance,
                    centerY + (float) Math.sin(angle) * distance,
                    Math.max(.8f, 2.2f * (1f - .45f * progress)) * density, paint);
        }
    }
    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(android.graphics.ColorFilter filter) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
