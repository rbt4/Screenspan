package com.rbt4.screenspan;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class CalibrationReviewView extends View {
    private static final int[] MARKER_COLORS = {0xffff00e6, 0xff00e5ff, 0xffffd900, 0xff25ff55};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix imageMatrix = new Matrix();
    private final Matrix inverseMatrix = new Matrix();
    private final Path outlinePath = new Path();
    private Bitmap bitmap;
    private PointF[] markers = new PointF[4];
    private final List<PointF> corners = new ArrayList<>();
    private int dragging = -1;
    private Runnable changeListener;

    public CalibrationReviewView(Context context) {
        super(context);
        setBackgroundColor(Color.BLACK);
    }

    public void setData(Bitmap bitmap, PointF[] markerCenters, PointF[] screenCorners) {
        this.bitmap = bitmap;
        this.markers = markerCenters == null ? new PointF[4] : markerCenters;
        corners.clear();
        if (screenCorners != null) {
            for (PointF point : screenCorners) if (point != null) corners.add(new PointF(point.x, point.y));
        }
        if (corners.size() == 4) orderCorners();
        requestLayout();
        invalidate();
    }

    public void setChangeListener(Runnable listener) {
        this.changeListener = listener;
    }

    public PointF[] getCorners() {
        if (corners.size() != 4) return null;
        PointF[] result = new PointF[4];
        for (int i = 0; i < 4; i++) result[i] = new PointF(corners.get(i).x, corners.get(i).y);
        return result;
    }

    public boolean hasFourCorners() {
        return corners.size() == 4;
    }

    public void clearCorners() {
        corners.clear();
        dragging = -1;
        invalidate();
        changed();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmap == null) return;
        configureMatrix();
        canvas.drawBitmap(bitmap, imageMatrix, paint);
        canvas.save();
        canvas.concat(imageMatrix);

        float scale = matrixScale();
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < markers.length; i++) {
            PointF marker = markers[i];
            if (marker == null) continue;
            paint.setColor(MARKER_COLORS[i]);
            canvas.drawCircle(marker.x, marker.y, 14f / scale, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(4f / scale);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(marker.x, marker.y, 18f / scale, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        if (!corners.isEmpty()) {
            outlinePath.reset();
            outlinePath.moveTo(corners.get(0).x, corners.get(0).y);
            for (int i = 1; i < corners.size(); i++) outlinePath.lineTo(corners.get(i).x, corners.get(i).y);
            if (corners.size() == 4) outlinePath.close();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(7f / scale);
            paint.setColor(0xffff4038);
            canvas.drawPath(outlinePath, paint);
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < corners.size(); i++) {
                PointF p = corners.get(i);
                paint.setColor(0xffff4038);
                canvas.drawCircle(p.x, p.y, 18f / scale, paint);
                paint.setColor(Color.WHITE);
                paint.setTextSize(24f / scale);
                canvas.drawText(String.valueOf(i + 1), p.x + 22f / scale, p.y - 18f / scale, paint);
            }
        }
        canvas.restore();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (bitmap == null) return false;
        configureMatrix();
        float[] point = {event.getX(), event.getY()};
        inverseMatrix.mapPoints(point);
        PointF imagePoint = new PointF(point[0], point[1]);

        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            if (corners.size() < 4) {
                corners.add(imagePoint);
                if (corners.size() == 4) orderCorners();
                invalidate();
                changed();
                return true;
            }
            dragging = nearestCorner(imagePoint);
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE && dragging >= 0) {
            corners.get(dragging).set(imagePoint.x, imagePoint.y);
            invalidate();
            changed();
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            dragging = -1;
            performClick();
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            dragging = -1;
            return true;
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    private int nearestCorner(PointF point) {
        int best = 0;
        double bestDistance = Double.MAX_VALUE;
        for (int i = 0; i < corners.size(); i++) {
            PointF p = corners.get(i);
            double d = Math.hypot(p.x - point.x, p.y - point.y);
            if (d < bestDistance) { bestDistance = d; best = i; }
        }
        return best;
    }

    private void orderCorners() {
        if (corners.size() != 4) return;
        List<PointF> sorted = new ArrayList<>(corners);
        sorted.sort(Comparator.comparingDouble(p -> p.y));
        List<PointF> top = new ArrayList<>(sorted.subList(0, 2));
        List<PointF> bottom = new ArrayList<>(sorted.subList(2, 4));
        top.sort(Comparator.comparingDouble(p -> p.x));
        bottom.sort(Comparator.comparingDouble(p -> p.x));
        corners.clear();
        corners.add(top.get(0));
        corners.add(top.get(1));
        corners.add(bottom.get(1));
        corners.add(bottom.get(0));
    }

    private void configureMatrix() {
        if (bitmap == null || getWidth() == 0 || getHeight() == 0) return;
        float scale = Math.min(getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
        float dx = (getWidth() - bitmap.getWidth() * scale) * 0.5f;
        float dy = (getHeight() - bitmap.getHeight() * scale) * 0.5f;
        imageMatrix.reset();
        imageMatrix.postScale(scale, scale);
        imageMatrix.postTranslate(dx, dy);
        imageMatrix.invert(inverseMatrix);
    }

    private float matrixScale() {
        float[] values = new float[9];
        imageMatrix.getValues(values);
        return Math.max(0.001f, values[Matrix.MSCALE_X]);
    }

    private void changed() {
        if (changeListener != null) changeListener.run();
    }
}
