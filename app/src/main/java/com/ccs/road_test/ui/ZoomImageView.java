package com.ccs.road_test.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import androidx.appcompat.widget.AppCompatImageView;

/** Fits the illustration initially and supports pinch zoom plus drag. */
public final class ZoomImageView extends AppCompatImageView {
    private final Matrix transform = new Matrix();
    private final Bitmap bitmap;
    private final ScaleGestureDetector scaleDetector;
    private float scale = 1f, baseScale = 1f, lastX, lastY;
    public ZoomImageView(Context context, Bitmap bitmap) {
        super(context);
        this.bitmap = bitmap;
        setImageBitmap(bitmap);
        setScaleType(ScaleType.MATRIX);
        setBackgroundColor(android.graphics.Color.WHITE);
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                float next = Math.max(baseScale, Math.min(baseScale * 6, scale * detector.getScaleFactor()));
                transform.postScale(next / scale, next / scale, detector.getFocusX(), detector.getFocusY());
                scale = next;
                setImageMatrix(transform);
                return true;
            }
        });
    }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        baseScale = Math.min((float) w / bitmap.getWidth(), (float) h / bitmap.getHeight());
        scale = baseScale;
        transform.setScale(scale, scale);
        transform.postTranslate((w - bitmap.getWidth() * scale) / 2, (h - bitmap.getHeight() * scale) / 2);
        setImageMatrix(transform);
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            lastX = event.getX(); lastY = event.getY();
        } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE && !scaleDetector.isInProgress() && event.getPointerCount() == 1) {
            transform.postTranslate(event.getX() - lastX, event.getY() - lastY);
            setImageMatrix(transform);
        } else if (event.getActionMasked() == MotionEvent.ACTION_UP) performClick();
        lastX = event.getX(); lastY = event.getY();
        return true;
    }
    @Override public boolean performClick() { return super.performClick(); }
}
