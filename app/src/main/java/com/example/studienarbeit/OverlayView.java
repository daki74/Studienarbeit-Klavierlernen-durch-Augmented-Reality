package com.example.studienarbeit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import com.google.mediapipe.tasks.components.containers.Connection;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker;

import java.util.ArrayList;
import java.util.List;

public class OverlayView extends View {

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint quadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handPointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint activeKeyFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint activeKeyStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blackKeyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint activeBlackFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint activeBlackStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint targetFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint targetStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private List<float[]> quadPoints;
    private List<float[]> gridLines;
    private List<List<float[]>> handLandmarks = new ArrayList<>();
    private List<List<float[]>> activeWhiteKeyPolygons = new ArrayList<>();
    private List<List<float[]>> activeBlackHighlights = new ArrayList<>();
    private List<float[]> fingertipPoints = new ArrayList<>();
    private List<List<float[]>> blackKeyPolygons = new ArrayList<>();
    private List<List<float[]>> targetKeyPolygons = new ArrayList<>();
    private float targetPulse = 0f;

    public OverlayView(Context context, @Nullable AttributeSet attributeSet) {
        super(context, attributeSet);

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(4f);
        gridPaint.setColor(0xFF888888);

        quadPaint.setStyle(Paint.Style.STROKE);
        quadPaint.setStrokeWidth(6f);
        quadPaint.setColor(0xFFFFC107);

        handLinePaint.setStyle(Paint.Style.STROKE);
        handLinePaint.setStrokeWidth(6f);
        handLinePaint.setColor(0xFF29B6F6);

        handPointPaint.setStyle(Paint.Style.FILL);
        handPointPaint.setColor(Color.WHITE);

        activeKeyFillPaint.setStyle(Paint.Style.FILL);
        activeKeyFillPaint.setColor(0x5539A0FF);

        activeKeyStrokePaint.setStyle(Paint.Style.STROKE);
        activeKeyStrokePaint.setStrokeWidth(6f);
        activeKeyStrokePaint.setColor(0xFF39A0FF);

        blackKeyPaint.setStyle(Paint.Style.FILL);
        blackKeyPaint.setColor(0xDD1A1A1A);

        activeBlackFillPaint.setStyle(Paint.Style.FILL);
        activeBlackFillPaint.setColor(0x9939A0FF);

        activeBlackStrokePaint.setStyle(Paint.Style.STROKE);
        activeBlackStrokePaint.setStrokeWidth(5f);
        activeBlackStrokePaint.setColor(0xFF39A0FF);

        targetFillPaint.setStyle(Paint.Style.FILL);
        targetFillPaint.setColor(0x5500E676);

        targetStrokePaint.setStyle(Paint.Style.STROKE);
        targetStrokePaint.setStrokeWidth(8f);
        targetStrokePaint.setColor(0xFF00E676);
    }

    public void setQuadPoints(@Nullable List<float[]> quadPoints) {
        this.quadPoints = quadPoints;
        postInvalidate();
    }

    public void setGridLines(@Nullable List<float[]> gridLines) {
        this.gridLines = gridLines;
        postInvalidate();
    }

    public void setHandLandmarks(@Nullable List<List<float[]>> handLandmarks) {
        this.handLandmarks = handLandmarks != null ? handLandmarks : new ArrayList<>();
        postInvalidate();
    }

    public void setBlackKeys(@Nullable List<List<float[]>> blackKeyPolygons) {
        this.blackKeyPolygons = blackKeyPolygons != null ? blackKeyPolygons : new ArrayList<>();
        postInvalidate();
    }

    public void setActiveKeys(
            @Nullable List<List<float[]>> activeWhiteKeyPolygons,
            @Nullable List<List<float[]>> activeBlackHighlights,
            @Nullable List<float[]> fingertipPoints
    ) {
        this.activeWhiteKeyPolygons = activeWhiteKeyPolygons != null ? activeWhiteKeyPolygons : new ArrayList<>();
        this.activeBlackHighlights = activeBlackHighlights != null ? activeBlackHighlights : new ArrayList<>();
        this.fingertipPoints = fingertipPoints != null ? fingertipPoints : new ArrayList<>();
        postInvalidate();
    }

    public void setTargetKeys(@Nullable List<List<float[]>> targetKeyPolygons) {
        this.targetKeyPolygons = targetKeyPolygons != null ? targetKeyPolygons : new ArrayList<>();
        postInvalidate();
    }

    /** Beat-synced anticipation pulse for the target key(s), 0 (calm) .. 1 (on the beat). */
    public void setTargetPulse(float pulse) {
        this.targetPulse = Math.max(0f, Math.min(1f, pulse));
        postInvalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        // 1. Active white-key highlights (blue, behind grid lines)
        for (List<float[]> polygon : activeWhiteKeyPolygons) {
            if (polygon != null && polygon.size() == 4) {
                Path keyPath = buildPolygonPath(polygon);
                canvas.drawPath(keyPath, activeKeyFillPaint);
                canvas.drawPath(keyPath, activeKeyStrokePaint);
            }
        }

        // 2. White key divider lines
        if (gridLines != null && gridLines.size() >= 2) {
            for (int i = 0; i + 1 < gridLines.size(); i += 2) {
                float[] start = gridLines.get(i);
                float[] end = gridLines.get(i + 1);
                canvas.drawLine(start[0], start[1], end[0], end[1], gridPaint);
            }
        }

        // 3. Black key shapes
        for (List<float[]> polygon : blackKeyPolygons) {
            if (polygon != null && polygon.size() == 4) {
                canvas.drawPath(buildPolygonPath(polygon), blackKeyPaint);
            }
        }

        // 4. Active black key highlights (blue, on top of black fills)
        for (List<float[]> polygon : activeBlackHighlights) {
            if (polygon != null && polygon.size() == 4) {
                Path keyPath = buildPolygonPath(polygon);
                canvas.drawPath(keyPath, activeBlackFillPaint);
                canvas.drawPath(keyPath, activeBlackStrokePaint);
            }
        }

        // 5. Target key(s) — green, drawn last so always visible (supports chords).
        // The fill brightens and the outline thickens toward each beat so the
        // learner sees when to press in the rhythm mode.
        targetFillPaint.setAlpha(Math.min(255, (int) (0x55 + targetPulse * 0x80)));
        targetStrokePaint.setStrokeWidth(8f + targetPulse * 14f);
        for (List<float[]> polygon : targetKeyPolygons) {
            if (polygon != null && polygon.size() == 4) {
                Path targetPath = buildPolygonPath(polygon);
                canvas.drawPath(targetPath, targetFillPaint);
                canvas.drawPath(targetPath, targetStrokePaint);
            }
        }

        // 6. Calibration quad border
        if (quadPoints != null && quadPoints.size() == 4) {
            canvas.drawPath(buildPolygonPath(quadPoints), quadPaint);
        }

        // 7. Hand skeleton
        for (List<float[]> hand : handLandmarks) {
            for (Connection connection : HandLandmarker.HAND_CONNECTIONS) {
                if (connection == null) {
                    continue;
                }
                if (connection.start() >= hand.size() || connection.end() >= hand.size()) {
                    continue;
                }

                float[] start = hand.get(connection.start());
                float[] end = hand.get(connection.end());
                canvas.drawLine(start[0], start[1], end[0], end[1], handLinePaint);
            }

            for (float[] point : hand) {
                canvas.drawCircle(point[0], point[1], 8f, handPointPaint);
            }
        }

        // 8. Fingertip press indicators
        for (float[] fingertip : fingertipPoints) {
            if (fingertip != null) {
                canvas.drawCircle(fingertip[0], fingertip[1], 18f, activeKeyStrokePaint);
            }
        }
    }

    private Path buildPolygonPath(List<float[]> polygon) {
        Path path = new Path();
        path.moveTo(polygon.get(0)[0], polygon.get(0)[1]);
        for (int i = 1; i < polygon.size(); i++) {
            path.lineTo(polygon.get(i)[0], polygon.get(i)[1]);
        }
        path.close();
        return path;
    }
}
