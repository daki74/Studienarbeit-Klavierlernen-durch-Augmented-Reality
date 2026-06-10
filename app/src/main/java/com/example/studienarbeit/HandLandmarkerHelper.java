package com.example.studienarbeit;

import android.graphics.Bitmap;
import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.core.Delegate;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult;

public class HandLandmarkerHelper implements AutoCloseable {

    private static final String MODEL_ASSET_PATH = "hand_landmarker.task";

    private final HandLandmarker handLandmarker;

    public HandLandmarkerHelper(@NonNull Context context) {
        handLandmarker = createHandLandmarker(context);
    }

    private static HandLandmarker createHandLandmarker(@NonNull Context context) {
        try {
            return buildHandLandmarker(context, Delegate.GPU);
        } catch (Exception e) {
            return buildHandLandmarker(context, Delegate.CPU);
        }
    }

    private static HandLandmarker buildHandLandmarker(@NonNull Context context, Delegate delegate) {
        BaseOptions baseOptions = BaseOptions.builder()
                .setModelAssetPath(MODEL_ASSET_PATH)
                .setDelegate(delegate)
                .build();

        HandLandmarker.HandLandmarkerOptions options =
                HandLandmarker.HandLandmarkerOptions.builder()
                        .setBaseOptions(baseOptions)
                        .setRunningMode(RunningMode.VIDEO)
                        .setNumHands(2)
                        .setMinHandDetectionConfidence(0.5f)
                        .setMinHandPresenceConfidence(0.5f)
                        .setMinTrackingConfidence(0.5f)
                        .build();

        return HandLandmarker.createFromOptions(context, options);
    }

    @Nullable
    public HandLandmarkerResult detectForVideo(
            @NonNull Bitmap bitmap,
            long timestampMs
    ) {
        MPImage mpImage = new BitmapImageBuilder(bitmap).build();

        try {
            return handLandmarker.detectForVideo(mpImage, timestampMs);
        } finally {
            mpImage.close();
        }
    }

    @Override
    public void close() {
        handLandmarker.close();
    }
}
