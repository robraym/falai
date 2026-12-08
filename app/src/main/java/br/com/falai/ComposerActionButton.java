package br.com.falai;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.widget.ImageButton;

/** Composer glyphs drawn independently of ImageView tint and drawable state. */
final class ComposerActionButton extends ImageButton {
    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path microphone = androidx.core.graphics.PathParser.createPathFromPathData(
            "M12,14a3,3 0,0 0,3 -3V5a3,3 0,0 0,-6 0v6a3,3 0,0 0,3 3zM17,11a5,5 0,0 1,-10 0H5a7,7 0,0 0,6 6.92V21h2v-3.08A7,7 0,0 0,19 11z");
    private final Path send = androidx.core.graphics.PathParser.createPathFromPathData(
            "M3,2l20,10l-20,10v-8l13,-2l-13,-2z");
    private final Path check = androidx.core.graphics.PathParser.createPathFromPathData(
            "M9,16.2L4.8,12L3.4,13.4L9,19L21,7L19.6,5.6z");
    private boolean recordingIcon, editingIcon;

    ComposerActionButton(Context context) {
        super(context);
        setPadding(Ui.dp(context, 12), Ui.dp(context, 12), Ui.dp(context, 12), Ui.dp(context, 12));
        setContentDescription(context.getString(R.string.send));
    }

    @Override public void setImageResource(int resource) {
        recordingIcon = resource == R.drawable.ic_microphone;
        editingIcon = resource == R.drawable.ic_confirm_edit;
        super.setImageDrawable(null);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (microphone == null || send == null) return;
        float size = Math.min(getWidth() - getPaddingLeft() - getPaddingRight(),
                getHeight() - getPaddingTop() - getPaddingBottom());
        if (size <= 0) return;
        glyphPaint.setColor(getContext().getColor(R.color.background));
        int save = canvas.save();
        canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
        canvas.scale(size / 24f, size / 24f);
        canvas.drawPath(editingIcon ? check : recordingIcon ? microphone : send, glyphPaint);
        canvas.restoreToCount(save);
    }
}
