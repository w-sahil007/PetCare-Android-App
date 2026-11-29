package com.petcare.app.ui.expenses;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Small self-contained donut/ring chart - no charting library dependency.
 * Draws one arc per segment proportional to its share of the total, with a
 * hollow center left empty for the caller to overlay a total-spend label.
 * Used on the Expenses screen instead of a flat list of numbers, matching
 * the reference design's "$650 Total Spent" ring.
 */
public class DonutChartView extends View {

    /** One slice of the donut: a spend category and its color. */
    public static class Segment {
        public final float value;
        public final int color;
        public Segment(float value, int color) {
            this.value = value;
            this.color = color;
        }
    }

    private final List<Segment> segments = new ArrayList<>();
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private float strokeWidthDp = 14f;

    public DonutChartView(Context context) { super(context); init(); }
    public DonutChartView(Context context, AttributeSet attrs) { super(context, attrs); init(); }
    public DonutChartView(Context context, AttributeSet attrs, int defStyle) { super(context, attrs, defStyle); init(); }

    private void init() {
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setColor(0x22FFFFFF);
    }

    /** Replaces the chart's data. Segments with a zero/near-zero value are
     *  skipped so an all-empty category doesn't render as a stray dot. */
    public void setSegments(List<Segment> newSegments) {
        segments.clear();
        for (Segment s : newSegments) {
            if (s.value > 0.0001f) segments.add(s);
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float strokeWidthPx = strokeWidthDp * getResources().getDisplayMetrics().density;
        arcPaint.setStrokeWidth(strokeWidthPx);
        trackPaint.setStrokeWidth(strokeWidthPx);

        float size = Math.min(getWidth(), getHeight());
        float inset = strokeWidthPx / 2f + 4f;
        bounds.set(inset, inset, size - inset, size - inset);
        // Center the ring if the view isn't perfectly square
        float dx = (getWidth() - size) / 2f;
        float dy = (getHeight() - size) / 2f;
        bounds.offset(dx, dy);

        // Background track so gaps between segments (and an empty chart)
        // still read as a ring rather than blank space.
        canvas.drawArc(bounds, 0, 360, false, trackPaint);

        float total = 0f;
        for (Segment s : segments) total += s.value;
        if (total <= 0f) return;

        float startAngle = -90f; // 12 o'clock, matching the reference
        for (Segment s : segments) {
            float sweep = (s.value / total) * 360f;
            arcPaint.setColor(s.color);
            canvas.drawArc(bounds, startAngle, sweep, false, arcPaint);
            startAngle += sweep;
        }
    }
}
