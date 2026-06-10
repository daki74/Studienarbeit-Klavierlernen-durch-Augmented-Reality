package com.example.studienarbeit;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Size;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;

import org.opencv.android.OpenCVLoader;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final int REQ_CAMERA = 1001;
    private static final int ANALYSIS_WIDTH = 960;
    private static final int ANALYSIS_HEIGHT = 540;
    private static final int DEST_W = 1000;
    private static final int DEST_H = 600;
    private static final int WHITE_KEY_COUNT = 7;
    private static final int[] FINGER_TIP_LANDMARKS = {8, 12, 16, 20}; // index, middle, ring, pinky
    private static final int[] BLACK_KEY_AFTER_WHITE = {0, 1, 3, 4, 5}; // C#,D#,F#,G#,A#
    private static final double BLACK_KEY_WIDTH_RATIO = 0.60;
    private static final double BLACK_KEY_HEIGHT_RATIO = 0.62;
    // Rhythm practice: fixed tempo and the timing windows for a beat hit.
    private static final int DEFAULT_BPM = 60;
    private static final long PERFECT_WINDOW_MS = 110L;
    private static final long GOOD_WINDOW_MS = 250L;
    private static final long HAND_INFERENCE_INTERVAL_MS = 50L;
    private static final long QR_SCAN_INTERVAL_MS = 250L;
    private static final String[] REQUIRED_QR_LABELS = {"TL", "TR", "BR", "BL"};
    private static final String[] KEY_NAMES = {"C", "D", "E", "F", "G", "A", "B"};
    private static final String[] BLACK_KEY_NAMES = {"C#", "D#", "F#", "G#", "A#"};

    private final Object stateLock = new Object();
    private final Map<String, Point[]> qrCornersByLabel = new HashMap<>();

    private PreviewView previewView;
    private OverlayView overlay;
    private TextView statusTextView;
    private MaterialButton recalibrateButton;
    private MaterialButton practiceButton;
    private ExecutorService cameraExecutor;
    private BarcodeScanner scanner;
    private HandLandmarkerHelper handLandmarkerHelper;
    private NotePlayer notePlayer;
    private Metronome metronome;
    private ScoreStore scoreStore;

    private HandLandmarkerResult latestHandResult;
    private int lastImgW = 0;
    private int lastImgH = 0;
    private int viewW = 0;
    private int viewH = 0;
    private boolean calibrationLocked = false;
    private boolean qrScanInProgress = false;
    private long lastHandInferenceTimestampMs = 0L;
    private long lastQrScanTimestampMs = 0L;
    private String lastQrError;
    private String lastHandError;
    // Practice mode state (all accessed under stateLock)
    private Song currentSong;
    private int songNoteIndex = 0;
    private boolean targetWasPressed = false;
    private String lastCompletedSongTitle;
    // Rhythm scoring (accessed under stateLock)
    private int score = 0;
    private int combo = 0;
    private String lastJudgment; // "Perfect" / "Good" / "Miss", or null
    private int perfectCount = 0;
    private int goodCount = 0;
    private int missCount = 0;
    private int lastStars = 0; // stars earned on the most recently finished song
    private boolean metronomeEnabled = true; // chosen per song: rhythm (true) vs free play (false)

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        OpenCVLoader.initDebug();

        setContentView(R.layout.activity_main);
        previewView = findViewById(R.id.previewView);
        previewView.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        overlay = findViewById(R.id.overlay);
        statusTextView = findViewById(R.id.statusTextView);
        recalibrateButton = findViewById(R.id.recalibrateButton);

        cameraExecutor = Executors.newSingleThreadExecutor();

        BarcodeScannerOptions options = new BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build();
        scanner = BarcodeScanning.getClient(options);

        try {
            handLandmarkerHelper = new HandLandmarkerHelper(this);
        } catch (RuntimeException e) {
            synchronized (stateLock) {
                lastHandError = "Hand tracking unavailable: " + safeMessage(e);
            }
        }

        notePlayer = new NotePlayer(this);
        metronome = new Metronome(DEFAULT_BPM);
        scoreStore = new ScoreStore(this);

        recalibrateButton.setOnClickListener(v -> resetCalibration());
        practiceButton = findViewById(R.id.practiceButton);
        practiceButton.setOnClickListener(v -> {
            boolean inPractice;
            synchronized (stateLock) {
                inPractice = currentSong != null;
            }
            if (inPractice) {
                stopPractice();
            } else {
                showSongPicker();
            }
        });

        previewView.addOnLayoutChangeListener(
                (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                    viewW = right - left;
                    viewH = bottom - top;
                });

        updateOverlay();

        if (hasCameraPermission()) {
            startCamera();
        } else {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.CAMERA},
                    REQ_CAMERA
            );
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (scanner != null) {
            scanner.close();
        }
        if (handLandmarkerHelper != null) {
            handLandmarkerHelper.close();
        }
        if (cameraExecutor != null) {
            cameraExecutor.shutdown();
        }
        if (notePlayer != null) {
            notePlayer.close();
        }
        if (metronome != null) {
            metronome.close();
        }
    }

    private boolean hasCameraPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture =
                ProcessCameraProvider.getInstance(this);

        cameraProviderFuture.addListener(() -> {
            try {
                ProcessCameraProvider cameraProvider = cameraProviderFuture.get();

                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setTargetResolution(new Size(ANALYSIS_WIDTH, ANALYSIS_HEIGHT))
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build();

                analysis.setAnalyzer(cameraExecutor, this::analyzeFrame);

                cameraProvider.unbindAll();
                cameraProvider.bindToLifecycle(
                        this,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis
                );
            } catch (Exception e) {
                synchronized (stateLock) {
                    lastQrError = "Camera start failed: " + safeMessage(e);
                }
                updateOverlay();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void analyzeFrame(@NonNull ImageProxy imageProxy) {
        Bitmap uprightBitmap = null;
        boolean needsOverlayUpdate = false;

        try {
            long now = SystemClock.uptimeMillis();
            uprightBitmap = imageProxyToUprightBitmap(imageProxy);
            imageProxy.close();

            synchronized (stateLock) {
                lastImgW = uprightBitmap.getWidth();
                lastImgH = uprightBitmap.getHeight();
            }

            if (isCalibrationLocked() && shouldRunHandInference(now)) {
                runHandInference(uprightBitmap, now);
                needsOverlayUpdate = true;
            }

            if (!isCalibrationLocked() && shouldRunQrScan(now)) {
                Bitmap qrBitmapReference = uprightBitmap.copy(Bitmap.Config.ARGB_8888, false);
                InputImage qrImage = InputImage.fromBitmap(qrBitmapReference, 0);
                startQrScan(qrImage, qrBitmapReference);
            } else if (!isCalibrationLocked()) {
                synchronized (stateLock) {
                    latestHandResult = null;
                    lastHandError = null;
                }
            }
        } catch (Exception e) {
            synchronized (stateLock) {
                lastQrError = "Camera frame failed: " + safeMessage(e);
            }
            needsOverlayUpdate = true;
            try {
                imageProxy.close();
            } catch (Exception ignored) {
                // Ignore repeated close attempts during cleanup.
            }
        } finally {
            if (uprightBitmap != null && !uprightBitmap.isRecycled()) {
                uprightBitmap.recycle();
            }
        }

        if (needsOverlayUpdate) {
            updateOverlay();
        }
    }

    private void runHandInference(@NonNull Bitmap uprightBitmap, long now) {
        synchronized (stateLock) {
            lastHandInferenceTimestampMs = now;
        }

        if (handLandmarkerHelper == null) {
            return;
        }

        try {
            HandLandmarkerResult handResult = handLandmarkerHelper.detectForVideo(uprightBitmap, now);
            synchronized (stateLock) {
                latestHandResult = handResult;
                lastHandError = null;
            }
        } catch (RuntimeException e) {
            synchronized (stateLock) {
                latestHandResult = null;
                lastHandError = "Hand tracking slowed down: " + safeMessage(e);
            }
        }
    }

    private void startQrScan(
            @NonNull InputImage qrImage,
            @NonNull Bitmap qrBitmapReference
    ) {
        scanner.process(qrImage)
                .addOnSuccessListener(this::handleQrScanSuccess)
                .addOnFailureListener(this::handleQrScanFailure)
                .addOnCompleteListener(task -> {
                    synchronized (stateLock) {
                        qrScanInProgress = false;
                    }
                    if (!qrBitmapReference.isRecycled()) {
                        qrBitmapReference.recycle();
                    }
                });
    }

    private void handleQrScanSuccess(List<Barcode> barcodes) {
        synchronized (stateLock) {
            if (calibrationLocked) {
                return;
            }

            qrCornersByLabel.clear();
            for (Barcode barcode : barcodes) {
                String raw = barcode.getRawValue();
                if (raw == null) {
                    continue;
                }

                raw = raw.trim();
                if (!isRequiredQrLabel(raw)) {
                    continue;
                }

                android.graphics.Point[] cornerPoints = barcode.getCornerPoints();
                if (cornerPoints == null || cornerPoints.length < 4) {
                    continue;
                }

                Point[] detectedPoints = new Point[4];
                for (int i = 0; i < 4; i++) {
                    detectedPoints[i] = new Point(cornerPoints[i].x, cornerPoints[i].y);
                }
                qrCornersByLabel.put(raw, detectedPoints);
            }

            lastQrError = null;
            if (hasFullCalibration(qrCornersByLabel)) {
                calibrationLocked = true;
            }
        }

        updateOverlay();
    }

    private void handleQrScanFailure(@NonNull Exception e) {
        synchronized (stateLock) {
            if (!calibrationLocked) {
                qrCornersByLabel.clear();
            }
            lastQrError = "QR scan error: " + safeMessage(e);
        }

        updateOverlay();
    }

    private boolean shouldRunHandInference(long now) {
        synchronized (stateLock) {
            return now - lastHandInferenceTimestampMs >= HAND_INFERENCE_INTERVAL_MS;
        }
    }

    private boolean isCalibrationLocked() {
        synchronized (stateLock) {
            return calibrationLocked;
        }
    }

    private boolean shouldRunQrScan(long now) {
        synchronized (stateLock) {
            if (calibrationLocked || qrScanInProgress) {
                return false;
            }
            if (now - lastQrScanTimestampMs < QR_SCAN_INTERVAL_MS) {
                return false;
            }

            qrScanInProgress = true;
            lastQrScanTimestampMs = now;
            return true;
        }
    }

    private void resetCalibration() {
        if (metronome != null) {
            metronome.stop();
        }
        synchronized (stateLock) {
            calibrationLocked = false;
            qrScanInProgress = false;
            qrCornersByLabel.clear();
            latestHandResult = null;
            lastQrError = null;
            lastHandError = null;
            lastQrScanTimestampMs = 0L;
            lastHandInferenceTimestampMs = 0L;
            currentSong = null;
            songNoteIndex = 0;
            targetWasPressed = false;
            lastCompletedSongTitle = null;
            score = 0;
            combo = 0;
            lastJudgment = null;
            perfectCount = 0;
            goodCount = 0;
            missCount = 0;
            lastStars = 0;
        }

        updateOverlay();
    }

    private void showSongPicker() {
        List<Song> songs = MidiSongLoader.loadAll(this);

        String[] items = new String[songs.size()];
        for (int i = 0; i < songs.size(); i++) {
            String title = songs.get(i).title;
            int bestScore = scoreStore.bestScore(title);
            items[i] = starString(scoreStore.bestStars(title)) + "  " + title
                    + "  (" + songs.get(i).notes.length + " notes)"
                    + (bestScore > 0 ? "  best " + bestScore : "");
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle("Choose a song")
                .setItems(items, (dialog, which) -> promptPlayMode(songs.get(which)))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void promptPlayMode(Song song) {
        String[] modes = {"Mit Metronom (Rhythmus)", "Ohne Metronom (frei)"};
        new MaterialAlertDialogBuilder(this)
                .setTitle(song.title)
                .setItems(modes, (dialog, which) -> startPractice(song, which == 0))
                .setNegativeButton("Zurück", null)
                .show();
    }

    private void startPractice(Song song, boolean withMetronome) {
        synchronized (stateLock) {
            currentSong = song;
            songNoteIndex = 0;
            targetWasPressed = false;
            lastCompletedSongTitle = null;
            score = 0;
            combo = 0;
            lastJudgment = null;
            perfectCount = 0;
            goodCount = 0;
            missCount = 0;
            lastStars = 0;
            metronomeEnabled = withMetronome;
        }
        if (withMetronome && metronome != null) {
            metronome.start();
        }
        updateOverlay();
    }

    private void stopPractice() {
        if (metronome != null) {
            metronome.stop();
        }
        synchronized (stateLock) {
            currentSong = null;
            songNoteIndex = 0;
            targetWasPressed = false;
            lastCompletedSongTitle = null;
            score = 0;
            combo = 0;
            lastJudgment = null;
            perfectCount = 0;
            goodCount = 0;
            missCount = 0;
            lastStars = 0;
        }
        updateOverlay();
    }

    private void advanceSongLocked() {
        if (currentSong == null) return;
        songNoteIndex++;
        targetWasPressed = false;
        if (songNoteIndex >= currentSong.notes.length) {
            if (metronomeEnabled) {
                lastStars = computeStars(perfectCount, goodCount, missCount);
                if (scoreStore != null) {
                    scoreStore.record(currentSong.title, score, lastStars);
                }
            } else {
                lastStars = 0;
            }
            lastCompletedSongTitle = currentSong.title;
            currentSong = null;
            songNoteIndex = 0;
            if (metronome != null) {
                metronome.stop();
            }
        }
    }

    /** 1–3 stars from how many presses landed on the beat (Perfect counts full, Good half). */
    private int computeStars(int perfect, int good, int miss) {
        int total = perfect + good + miss;
        if (total <= 0) return 1;
        double ratio = (perfect + 0.5 * good) / total;
        if (ratio >= 0.8) return 3;
        if (ratio >= 0.5) return 2;
        return 1;
    }

    private static String starString(int stars) {
        int s = Math.max(0, Math.min(3, stars));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 3; i++) {
            sb.append(i < s ? "★" : "☆");
        }
        return sb.toString();
    }

    private Bitmap imageProxyToUprightBitmap(@NonNull ImageProxy imageProxy) {
        ImageProxy.PlaneProxy plane = imageProxy.getPlanes()[0];
        int width = imageProxy.getWidth();
        int height = imageProxy.getHeight();
        int pixelStride = plane.getPixelStride();
        int rowStride = plane.getRowStride();
        int paddedWidth = width + Math.max(0, (rowStride - pixelStride * width) / pixelStride);

        Bitmap paddedBitmap = Bitmap.createBitmap(
                paddedWidth,
                height,
                Bitmap.Config.ARGB_8888
        );
        plane.getBuffer().rewind();
        paddedBitmap.copyPixelsFromBuffer(plane.getBuffer());

        Bitmap croppedBitmap = Bitmap.createBitmap(paddedBitmap, 0, 0, width, height);
        if (croppedBitmap != paddedBitmap) {
            paddedBitmap.recycle();
        }

        int rotation = imageProxy.getImageInfo().getRotationDegrees();
        if (rotation == 0) {
            return croppedBitmap;
        }

        Matrix matrix = new Matrix();
        matrix.postRotate(rotation);
        Bitmap uprightBitmap = Bitmap.createBitmap(
                croppedBitmap,
                0,
                0,
                croppedBitmap.getWidth(),
                croppedBitmap.getHeight(),
                matrix,
                true
        );
        croppedBitmap.recycle();
        return uprightBitmap;
    }

    private boolean isRequiredQrLabel(String label) {
        for (String requiredLabel : REQUIRED_QR_LABELS) {
            if (requiredLabel.equals(label)) {
                return true;
            }
        }
        return false;
    }

    private void updateOverlay() {
        Map<String, Point[]> qrPointsSnapshot = new HashMap<>();
        HandLandmarkerResult handResultSnapshot;
        int imageWidthSnapshot;
        int imageHeightSnapshot;
        boolean calibrationLockedSnapshot;
        String qrErrorSnapshot;
        String handErrorSnapshot;
        Song currentSongSnapshot;
        int songNoteIndexSnapshot;
        boolean targetWasPressedSnapshot;
        String lastCompletedSongTitleSnapshot;
        int scoreSnapshot;
        int comboSnapshot;
        String lastJudgmentSnapshot;
        int lastStarsSnapshot;
        boolean metronomeEnabledSnapshot;

        synchronized (stateLock) {
            qrPointsSnapshot.putAll(qrCornersByLabel);
            handResultSnapshot = latestHandResult;
            imageWidthSnapshot = lastImgW;
            imageHeightSnapshot = lastImgH;
            calibrationLockedSnapshot = calibrationLocked;
            qrErrorSnapshot = lastQrError;
            handErrorSnapshot = lastHandError;
            currentSongSnapshot = currentSong;
            songNoteIndexSnapshot = songNoteIndex;
            targetWasPressedSnapshot = targetWasPressed;
            lastCompletedSongTitleSnapshot = lastCompletedSongTitle;
            scoreSnapshot = score;
            comboSnapshot = combo;
            lastJudgmentSnapshot = lastJudgment;
            lastStarsSnapshot = lastStars;
            metronomeEnabledSnapshot = metronomeEnabled;
        }

        OverlayPayload payload;
        try {
            payload = buildOverlayPayload(
                    qrPointsSnapshot,
                    handResultSnapshot,
                    imageWidthSnapshot,
                    imageHeightSnapshot,
                    calibrationLockedSnapshot,
                    qrErrorSnapshot,
                    handErrorSnapshot,
                    currentSongSnapshot,
                    songNoteIndexSnapshot,
                    targetWasPressedSnapshot,
                    lastCompletedSongTitleSnapshot,
                    scoreSnapshot,
                    comboSnapshot,
                    lastJudgmentSnapshot,
                    lastStarsSnapshot,
                    metronomeEnabledSnapshot
            );
        } catch (Exception e) {
            return;
        }

        if (payload.validatedNotes != null) {
            for (String n : payload.validatedNotes) notePlayer.play(n);
        }
        synchronized (stateLock) {
            if (payload.validatedNotes != null) {
                // Rhythm judgement: how close did this press land to a beat?
                if (metronomeEnabled) {
                    long pressNow = SystemClock.uptimeMillis();
                    long beatDelta = metronome != null
                            ? Math.abs(metronome.msToNearestBeat(pressNow)) : 0L;
                    if (beatDelta <= PERFECT_WINDOW_MS) {
                        lastJudgment = "Perfect";
                        score += 100;
                        combo++;
                        perfectCount++;
                    } else if (beatDelta <= GOOD_WINDOW_MS) {
                        lastJudgment = "Good";
                        score += 50;
                        combo++;
                        goodCount++;
                    } else {
                        lastJudgment = "Miss";
                        combo = 0;
                        missCount++;
                    }
                }

                advanceSongLocked();
                // If the new target chord is already fully pressed, require a lift first.
                if (currentSong != null && songNoteIndex < currentSong.notes.length) {
                    String[] newTarget = currentSong.notes[songNoteIndex];
                    boolean alreadyDown = true;
                    for (String tn : newTarget) {
                        if (!payload.pressedNoteNames.contains(tn)) {
                            alreadyDown = false;
                            break;
                        }
                    }
                    targetWasPressed = alreadyDown;
                }
            } else {
                targetWasPressed = payload.targetNowPressed;
            }
        }

        final boolean inPractice = currentSongSnapshot != null;
        final float targetPulse = (inPractice && metronome != null && metronome.isRunning())
                ? metronome.beatPhase(SystemClock.uptimeMillis())
                : 0f;
        runOnUiThread(() -> {
            statusTextView.setText(payload.statusLine);
            recalibrateButton.setVisibility(payload.calibrationLocked ? View.VISIBLE : View.GONE);
            practiceButton.setVisibility(payload.calibrationLocked ? View.VISIBLE : View.GONE);
            practiceButton.setText(inPractice
                    ? getString(R.string.stop_practice)
                    : getString(R.string.practice));
            overlay.setQuadPoints(payload.quadPoints);
            overlay.setGridLines(payload.gridLines);
            overlay.setBlackKeys(payload.blackKeyPolygons);
            overlay.setHandLandmarks(payload.handLandmarks);
            overlay.setActiveKeys(payload.activeWhiteKeyPolygons, payload.activeBlackHighlights, payload.fingertipPoints);
            overlay.setTargetKeys(payload.targetKeyPolygons);
            overlay.setTargetPulse(targetPulse);
        });
    }

    private OverlayPayload buildOverlayPayload(
            Map<String, Point[]> qrPoints,
            HandLandmarkerResult handResult,
            int imageWidth,
            int imageHeight,
            boolean calibrationLocked,
            String qrError,
            String handError,
            Song currentSong,
            int songNoteIndex,
            boolean targetWasPressed,
            String lastCompletedSongTitle,
            int score,
            int combo,
            String lastJudgment,
            int lastStars,
            boolean metronomeEnabled
    ) {
        OverlayPayload payload = new OverlayPayload();
        payload.calibrationLocked = calibrationLocked;
        payload.handLandmarks = buildHandLandmarksView(handResult, imageWidth, imageHeight);

        if (!hasFullCalibration(qrPoints)) {
            if (qrError != null) {
                payload.statusLine = "Calibration issue: " + qrError;
            } else if (qrPoints.isEmpty()) {
                payload.statusLine = "Show TL, TR, BR and BL QR markers";
            } else {
                payload.statusLine = "Markers visible: " + visibleQrLabels(qrPoints);
            }
            return payload;
        }

        Point boardCenter = boardCenterFromQrs(qrPoints);
        Point tl = exteriorCornerFurthestFrom(boardCenter, qrPoints.get("TL"));
        Point tr = exteriorCornerFurthestFrom(boardCenter, qrPoints.get("TR"));
        Point br = exteriorCornerFurthestFrom(boardCenter, qrPoints.get("BR"));
        Point bl = exteriorCornerFurthestFrom(boardCenter, qrPoints.get("BL"));

        MatOfPoint2f src = new MatOfPoint2f(tl, tr, br, bl);
        MatOfPoint2f dst = new MatOfPoint2f(
                new Point(0, 0),
                new Point(DEST_W, 0),
                new Point(DEST_W, DEST_H),
                new Point(0, DEST_H)
        );

        Mat imageToDest = Imgproc.getPerspectiveTransform(src, dst);
        Mat destToImage = new Mat();

        try {
            Core.invert(imageToDest, destToImage);

            payload.quadPoints = new ArrayList<>();
            payload.quadPoints.add(mapImageToView(tl));
            payload.quadPoints.add(mapImageToView(tr));
            payload.quadPoints.add(mapImageToView(br));
            payload.quadPoints.add(mapImageToView(bl));

            payload.gridLines = buildPianoGridView(destToImage);
            payload.blackKeyPolygons = buildBlackKeysView(destToImage);

            List<PianoProjection> pianoProjections = projectAllFingers(
                    handResult,
                    imageWidth,
                    imageHeight,
                    imageToDest,
                    destToImage
            );

            for (PianoProjection proj : pianoProjections) {
                if (proj.isBlackKey) {
                    payload.activeBlackHighlights.add(proj.keyPolygon);
                } else {
                    payload.activeWhiteKeyPolygons.add(proj.keyPolygon);
                }
                payload.fingertipPoints.addAll(proj.fingertipViewPoints);
                payload.pressedNoteNames.add(proj.keyName);
            }

            // Practice mode: target chord highlight + validation
            String[] targetNotes = null;
            if (currentSong != null && songNoteIndex < currentSong.notes.length) {
                targetNotes = currentSong.notes[songNoteIndex];
            }

            if (targetNotes != null) {
                for (String tn : targetNotes) {
                    List<float[]> poly = buildTargetKeyPolygonView(tn, destToImage);
                    if (poly != null) payload.targetKeyPolygons.add(poly);
                }

                // Chord is active only when ALL its notes are physically pressed.
                boolean allPressed = true;
                for (String tn : targetNotes) {
                    if (!payload.pressedNoteNames.contains(tn)) {
                        allPressed = false;
                        break;
                    }
                }
                payload.targetNowPressed = allPressed;
                if (allPressed && !targetWasPressed) {
                    payload.validatedNotes = targetNotes;
                }
            }

            // Status line
            int handCount = handResult == null ? 0 : handResult.landmarks().size();
            String handSummary = handCount == 1 ? "1 hand" : handCount + " hands";

            if (handError != null) {
                payload.statusLine = "Calibrated | " + handError;
            } else if (currentSong != null) {
                String targetStr = targetNotes != null ? String.join(" + ", targetNotes) : "";
                StringBuilder line = new StringBuilder();
                line.append(currentSong.title)
                        .append(" • ").append(songNoteIndex + 1).append("/").append(currentSong.notes.length)
                        .append(" → ").append(targetStr);
                if (metronomeEnabled) {
                    if (lastJudgment != null) {
                        line.append("   ").append(lastJudgment);
                        if (combo > 1) line.append(" ×").append(combo);
                    }
                    line.append("   Score ").append(score);
                }
                payload.statusLine = line.toString();
            } else if (lastCompletedSongTitle != null) {
                payload.statusLine = metronomeEnabled
                        ? "Well done: " + lastCompletedSongTitle + "!  " + starString(lastStars) + "  Score " + score
                        : "Well done: " + lastCompletedSongTitle + "!";
            } else if (!pianoProjections.isEmpty()) {
                StringBuilder keys = new StringBuilder();
                for (int i = 0; i < pianoProjections.size(); i++) {
                    if (i > 0) keys.append(" + ");
                    keys.append(pianoProjections.get(i).keyName);
                }
                payload.statusLine = handSummary + " | " + keys;
            } else if (handCount > 0) {
                payload.statusLine = handSummary + " | move over piano";
            } else {
                payload.statusLine = "Calibrated | show your hand";
            }
        } finally {
            src.release();
            dst.release();
            imageToDest.release();
            destToImage.release();
        }

        return payload;
    }

    private boolean hasFullCalibration(Map<String, Point[]> qrPoints) {
        for (String label : REQUIRED_QR_LABELS) {
            if (!qrPoints.containsKey(label)) {
                return false;
            }
        }
        return true;
    }

    private String visibleQrLabels(@NonNull Map<String, Point[]> qrPoints) {
        List<String> visibleLabels = new ArrayList<>();
        for (String label : REQUIRED_QR_LABELS) {
            if (qrPoints.containsKey(label)) {
                visibleLabels.add(label);
            }
        }
        return String.join(", ", visibleLabels);
    }

    private List<List<float[]>> buildHandLandmarksView(
            HandLandmarkerResult handResult,
            int imageWidth,
            int imageHeight
    ) {
        List<List<float[]>> handsView = new ArrayList<>();
        if (handResult == null || imageWidth <= 0 || imageHeight <= 0) {
            return handsView;
        }

        for (List<NormalizedLandmark> handLandmarks : handResult.landmarks()) {
            List<float[]> handPoints = new ArrayList<>();
            for (NormalizedLandmark landmark : handLandmarks) {
                Point imagePoint = normalizedToImagePoint(landmark, imageWidth, imageHeight);
                handPoints.add(mapImageToView(imagePoint));
            }
            handsView.add(handPoints);
        }

        return handsView;
    }

    private List<PianoProjection> projectAllFingers(
            HandLandmarkerResult handResult,
            int imageWidth,
            int imageHeight,
            Mat imageToDest,
            Mat destToImage
    ) {
        List<PianoProjection> projections = new ArrayList<>();
        if (handResult == null || imageWidth <= 0 || imageHeight <= 0) {
            return projections;
        }

        // Black key map keys are offset by 100 to avoid collisions with white key indices 0-6.
        Map<Integer, List<float[]>> keyToFingertips = new HashMap<>();
        Map<Integer, Boolean> keyIsBlack = new HashMap<>();

        for (List<NormalizedLandmark> handLandmarks : handResult.landmarks()) {
            for (int landmarkIndex : FINGER_TIP_LANDMARKS) {
                if (handLandmarks.size() <= landmarkIndex) {
                    continue;
                }

                NormalizedLandmark tip = handLandmarks.get(landmarkIndex);
                Point imagePoint = normalizedToImagePoint(tip, imageWidth, imageHeight);
                Point pianoPoint = transformPoint(imagePoint, imageToDest);

                if (!isInsidePianoBounds(pianoPoint)) {
                    continue;
                }

                int blackIdx = findBlackKeyIndex(pianoPoint);
                int mapKey;
                boolean isBlack;
                if (blackIdx >= 0) {
                    mapKey = 100 + blackIdx;
                    isBlack = true;
                } else {
                    mapKey = Math.max(
                            0,
                            Math.min(
                                    WHITE_KEY_COUNT - 1,
                                    (int) Math.floor(pianoPoint.x / (DEST_W / (double) WHITE_KEY_COUNT))
                            )
                    );
                    isBlack = false;
                }

                if (!keyToFingertips.containsKey(mapKey)) {
                    keyToFingertips.put(mapKey, new ArrayList<>());
                    keyIsBlack.put(mapKey, isBlack);
                }
                keyToFingertips.get(mapKey).add(mapImageToView(imagePoint));
            }
        }

        for (Map.Entry<Integer, List<float[]>> entry : keyToFingertips.entrySet()) {
            int mapKey = entry.getKey();
            boolean isBlack = Boolean.TRUE.equals(keyIsBlack.get(mapKey));
            int keyIndex = isBlack ? mapKey - 100 : mapKey;
            String keyName = isBlack ? BLACK_KEY_NAMES[keyIndex] : KEY_NAMES[keyIndex];
            List<float[]> polygon = isBlack
                    ? buildSingleBlackKeyPolygonView(keyIndex, destToImage)
                    : buildKeyPolygonView(keyIndex, destToImage);
            projections.add(new PianoProjection(keyIndex, isBlack, keyName, polygon, entry.getValue()));
        }

        return projections;
    }

    private List<float[]> buildPianoGridView(Mat destToImage) {
        List<Point> gridPoints = new ArrayList<>();
        for (int key = 0; key <= WHITE_KEY_COUNT; key++) {
            double x = DEST_W * key / (double) WHITE_KEY_COUNT;
            gridPoints.add(new Point(x, 0));
            gridPoints.add(new Point(x, DEST_H));
        }
        return projectDestPointsToView(gridPoints, destToImage);
    }

    private List<List<float[]>> buildBlackKeysView(Mat destToImage) {
        List<List<float[]>> blackKeyPolygons = new ArrayList<>();
        double whiteKeyWidth = DEST_W / (double) WHITE_KEY_COUNT;
        double blackKeyWidth = whiteKeyWidth * BLACK_KEY_WIDTH_RATIO;
        double blackKeyHeight = DEST_H * BLACK_KEY_HEIGHT_RATIO;

        for (int whiteIndex : BLACK_KEY_AFTER_WHITE) {
            double centerX = (whiteIndex + 1) * whiteKeyWidth;
            double left = centerX - blackKeyWidth / 2.0;
            double right = centerX + blackKeyWidth / 2.0;

            List<Point> corners = new ArrayList<>();
            corners.add(new Point(left, 0));
            corners.add(new Point(right, 0));
            corners.add(new Point(right, blackKeyHeight));
            corners.add(new Point(left, blackKeyHeight));

            blackKeyPolygons.add(projectDestPointsToView(corners, destToImage));
        }

        return blackKeyPolygons;
    }

    private boolean isBlackKeyName(String noteName) {
        for (String name : BLACK_KEY_NAMES) {
            if (name.equals(noteName)) return true;
        }
        return false;
    }

    private List<float[]> buildTargetKeyPolygonView(String noteName, Mat destToImage) {
        for (int i = 0; i < BLACK_KEY_NAMES.length; i++) {
            if (BLACK_KEY_NAMES[i].equals(noteName)) {
                return buildSingleBlackKeyPolygonView(i, destToImage);
            }
        }
        for (int i = 0; i < KEY_NAMES.length; i++) {
            if (KEY_NAMES[i].equals(noteName)) {
                return buildKeyPolygonView(i, destToImage);
            }
        }
        return null;
    }

    private int findBlackKeyIndex(Point pianoPoint) {
        if (pianoPoint.y > DEST_H * BLACK_KEY_HEIGHT_RATIO) {
            return -1;
        }
        double whiteKeyWidth = DEST_W / (double) WHITE_KEY_COUNT;
        double halfBlackKeyWidth = whiteKeyWidth * BLACK_KEY_WIDTH_RATIO / 2.0;
        for (int i = 0; i < BLACK_KEY_AFTER_WHITE.length; i++) {
            double centerX = (BLACK_KEY_AFTER_WHITE[i] + 1) * whiteKeyWidth;
            if (pianoPoint.x >= centerX - halfBlackKeyWidth
                    && pianoPoint.x <= centerX + halfBlackKeyWidth) {
                return i;
            }
        }
        return -1;
    }

    private List<float[]> buildSingleBlackKeyPolygonView(int blackKeyIndex, Mat destToImage) {
        double whiteKeyWidth = DEST_W / (double) WHITE_KEY_COUNT;
        double blackKeyWidth = whiteKeyWidth * BLACK_KEY_WIDTH_RATIO;
        double blackKeyHeight = DEST_H * BLACK_KEY_HEIGHT_RATIO;
        double centerX = (BLACK_KEY_AFTER_WHITE[blackKeyIndex] + 1) * whiteKeyWidth;
        double left = centerX - blackKeyWidth / 2.0;
        double right = centerX + blackKeyWidth / 2.0;

        List<Point> corners = new ArrayList<>();
        corners.add(new Point(left, 0));
        corners.add(new Point(right, 0));
        corners.add(new Point(right, blackKeyHeight));
        corners.add(new Point(left, blackKeyHeight));

        return projectDestPointsToView(corners, destToImage);
    }

    private List<float[]> buildKeyPolygonView(int keyIndex, Mat destToImage) {
        double keyWidth = DEST_W / (double) WHITE_KEY_COUNT;
        double left = keyIndex * keyWidth;
        double right = left + keyWidth;

        List<Point> keyPolygon = new ArrayList<>();
        keyPolygon.add(new Point(left, 0));
        keyPolygon.add(new Point(right, 0));
        keyPolygon.add(new Point(right, DEST_H));
        keyPolygon.add(new Point(left, DEST_H));

        return projectDestPointsToView(keyPolygon, destToImage);
    }

    private List<float[]> projectDestPointsToView(List<Point> destPoints, Mat destToImage) {
        MatOfPoint2f dest = new MatOfPoint2f();
        dest.fromList(destPoints);
        MatOfPoint2f image = new MatOfPoint2f();
        Core.perspectiveTransform(dest, image, destToImage);

        List<float[]> viewPoints = new ArrayList<>();
        for (Point point : image.toList()) {
            viewPoints.add(mapImageToView(point));
        }

        dest.release();
        image.release();
        return viewPoints;
    }

    private Point transformPoint(Point point, Mat transform) {
        MatOfPoint2f input = new MatOfPoint2f(point);
        MatOfPoint2f output = new MatOfPoint2f();
        Core.perspectiveTransform(input, output, transform);
        Point transformedPoint = output.toList().get(0);
        input.release();
        output.release();
        return transformedPoint;
    }

    private Point boardCenterFromQrs(@NonNull Map<String, Point[]> qrPoints) {
        Point tlCenter = qrCenter(qrPoints.get("TL"));
        Point trCenter = qrCenter(qrPoints.get("TR"));
        Point brCenter = qrCenter(qrPoints.get("BR"));
        Point blCenter = qrCenter(qrPoints.get("BL"));

        double centerX = (tlCenter.x + trCenter.x + brCenter.x + blCenter.x) / 4.0;
        double centerY = (tlCenter.y + trCenter.y + brCenter.y + blCenter.y) / 4.0;
        return new Point(centerX, centerY);
    }

    private Point exteriorCornerFurthestFrom(@NonNull Point target, @NonNull Point[] points) {
        Point bestPoint = points[0];
        double bestDistanceSquared = distanceSquared(bestPoint, target);

        for (int i = 1; i < points.length; i++) {
            double candidateDistanceSquared = distanceSquared(points[i], target);
            if (candidateDistanceSquared > bestDistanceSquared) {
                bestDistanceSquared = candidateDistanceSquared;
                bestPoint = points[i];
            }
        }

        return bestPoint;
    }

    private Point qrCenter(@NonNull Point[] points) {
        double x = 0;
        double y = 0;
        int count = Math.min(points.length, 4);

        for (int i = 0; i < count; i++) {
            x += points[i].x;
            y += points[i].y;
        }

        return new Point(x / count, y / count);
    }

    private double distanceSquared(@NonNull Point a, @NonNull Point b) {
        double dx = a.x - b.x;
        double dy = a.y - b.y;
        return dx * dx + dy * dy;
    }

    private Point normalizedToImagePoint(
            NormalizedLandmark landmark,
            int imageWidth,
            int imageHeight
    ) {
        double x = clamp01(landmark.x()) * imageWidth;
        double y = clamp01(landmark.y()) * imageHeight;
        return new Point(x, y);
    }

    private double clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    private boolean isInsidePianoBounds(Point point) {
        return point.x >= 0 && point.x <= DEST_W && point.y >= 0 && point.y <= DEST_H;
    }

    private float[] mapImageToView(Point imagePoint) {
        if (lastImgW == 0 || lastImgH == 0 || viewW == 0 || viewH == 0) {
            return new float[]{(float) imagePoint.x, (float) imagePoint.y};
        }

        float scale = Math.max((float) viewW / lastImgW, (float) viewH / lastImgH);
        float dx = (viewW - lastImgW * scale) / 2f;
        float dy = (viewH - lastImgH * scale) / 2f;

        float x = (float) (imagePoint.x * scale + dx);
        float y = (float) (imagePoint.y * scale + dy);
        return new float[]{x, y};
    }

    private String safeMessage(@NonNull Exception e) {
        String message = e.getMessage();
        if (message == null || message.trim().isEmpty()) {
            return "unexpected error";
        }
        return message;
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            @NonNull String[] permissions,
            @NonNull int[] grantResults
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == REQ_CAMERA) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startCamera();
            } else {
                synchronized (stateLock) {
                    lastQrError = "Camera permission required.";
                }
                updateOverlay();
            }
        }
    }

    private static class OverlayPayload {
        String statusLine = "";
        boolean calibrationLocked = false;
        List<float[]> quadPoints;
        List<float[]> gridLines;
        List<List<float[]>> handLandmarks = new ArrayList<>();
        List<List<float[]>> activeWhiteKeyPolygons = new ArrayList<>();
        List<List<float[]>> activeBlackHighlights = new ArrayList<>();
        List<float[]> fingertipPoints = new ArrayList<>();
        List<List<float[]>> blackKeyPolygons = new ArrayList<>();
        // Practice mode
        List<List<float[]>> targetKeyPolygons = new ArrayList<>();
        String[] validatedNotes;     // non-null when a chord step is confirmed this frame
        boolean targetNowPressed;    // true when all notes of current target are pressed
        List<String> pressedNoteNames = new ArrayList<>(); // all keys physically down this frame
    }

    private static class PianoProjection {
        final int keyIndex;
        final boolean isBlackKey;
        final String keyName;
        final List<float[]> keyPolygon;
        final List<float[]> fingertipViewPoints;

        PianoProjection(int keyIndex, boolean isBlackKey, String keyName,
                        List<float[]> keyPolygon, List<float[]> fingertipViewPoints) {
            this.keyIndex = keyIndex;
            this.isBlackKey = isBlackKey;
            this.keyName = keyName;
            this.keyPolygon = keyPolygon;
            this.fingertipViewPoints = fingertipViewPoints;
        }
    }
}
