package dz.guelma.hanout;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;

import java.util.Arrays;
import java.util.List;

/** Full-screen barcode scanner: Camera2 preview + ML Kit bundled model.
 *  Mode "pos": continuous. The scanner resolves each code itself
 *  (shop DB -> embedded catalog -> OFF cache -> unknown dialog, all
 *  in-scanner) and returns scanned product ids/qtys as the activity
 *  result — no static listener, so process death can never turn a known
 *  product "unknown". Mode "single": returns first code (canonical). */
public class ScannerActivity extends Activity {
    public static final int RESULT_UNKNOWN = 7; // legacy, unused

    private TextureView preview;
    private TextView hint, lastAdded;
    private ImageView torchBtn;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader reader;
    private HandlerThread bgThread;
    private Handler bgHandler;
    private BarcodeScanner scanner;
    private boolean torchOn = false, hasFlash = false, processing = false, finished = false;
    private int sensorOrientation = 90;
    private String mode = "pos";
    private long lastFrameAt = 0;
    private Db db;
    private final java.util.ArrayList<Long> scannedIds = new java.util.ArrayList<Long>();
    private final java.util.ArrayList<Long> scannedQtys = new java.util.ArrayList<Long>();
    private final ScanLogic.Gate gate = new ScanLogic.Gate();
    private String pendingUnknownCode = "";
    private int pendingUnknownFrames = 0;
    private boolean dialogOpen = false;
    private volatile boolean catalogReady = false;
    private boolean catalogWaiting = false;
    private TextView settingsBtn;
    private EditText manualCode;
    static final int REQ_CAMERA = 71;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.forceRtl(this);
        Ui.initFonts(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(0xFF000000);
        getWindow().setNavigationBarColor(0xFF000000);
        mode = getIntent().getStringExtra("mode");
        if (mode == null) mode = "pos";
        BarcodeScannerOptions opts = new BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8,
                        Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
                .build();
        scanner = BarcodeScanning.getClient(opts);
        db = new Db(this);
        if (Db.corruptDetected) {
            Ui.toast(this, "قاعدة البيانات خاسرة — ارجع للرئيسية");
            finish();
            return;
        }
        buildUi();
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.CAMERA)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }
        Thread t = new Thread(new Runnable() {
            @Override public void run() { ensureCatalog(); }
        }, "scanner-catalog");
        t.setDaemon(true);
        t.start();
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        preview = new TextureView(this);
        root.addView(preview, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // dim + corner brackets overlay
        ScanOverlay overlay = new ScanOverlay(this);
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // top bar: close + title + torch
        LinearLayout top = Ui.row(this);
        top.setPadding(Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 10));
        ImageView close = Ui.icon(this, R.drawable.ic_close, Ui.PAPER, 26);
        LinearLayout closeWrap = wrapIcon(close, 0x33FFFFFF);
        Ui.label(closeWrap, "سكّر الماسح");
        closeWrap.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finishWithScanned(); }
        });
        top.addView(closeWrap);
        TextView title = Ui.text(this, "امسح الباركود", 18, Ui.bold(), Ui.PAPER);
        LinearLayout.LayoutParams tp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.weight = 1; tp.setMarginStart(Ui.dp(this, 12));
        top.addView(title, tp);
        torchBtn = Ui.icon(this, R.drawable.ic_flash, Ui.PAPER, 26);
        LinearLayout torchWrap = wrapIcon(torchBtn, 0x33FFFFFF);
        Ui.label(torchWrap, "الفلاش");
        torchWrap.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleTorch(); }
        });
        top.addView(torchWrap);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        root.addView(top, topLp);

        // bottom panel: hint, last added, manual entry
        LinearLayout bottom = Ui.col(this);
        bottom.setPadding(Ui.dp(this, 18), Ui.dp(this, 14), Ui.dp(this, 18), Ui.dp(this, 20));
        bottom.setBackground(Ui.bg(0xE60A0A0A, 0, this));
        hint = Ui.text(this, "امسح الباركود", 15, Ui.med(), Ui.PAPER);
        hint.setGravity(Gravity.CENTER);
        bottom.addView(hint);
        lastAdded = Ui.text(this, "", 17, Ui.bold(), Ui.PAPER);
        lastAdded.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lap = Ui.lpW();
        lap.topMargin = Ui.dp(this, 6);
        bottom.addView(lastAdded, lap);

        LinearLayout manual = Ui.row(this);
        LinearLayout.LayoutParams mp = Ui.lpW();
        mp.topMargin = Ui.dp(this, 14);
        final EditText code = Ui.input(this, "الكود", true, false);
        manualCode = code;
        code.setBackground(Ui.bgStroke(0xFF1C1C1C, 0xFF444444, 1, 14, this));
        code.setTextColor(Ui.PAPER);
        code.setHintTextColor(0xFF9A9A9A);
        LinearLayout.LayoutParams cp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.weight = 1; cp.setMarginEnd(Ui.dp(this, 10));
        manual.addView(code, cp);
        TextView go = Ui.text(this, "ابحث", 16, Ui.semi(), Ui.INK);
        go.setGravity(Gravity.CENTER);
        go.setMinHeight(Ui.dp(this, 54));
        go.setPadding(Ui.dp(this, 22), Ui.dp(this, 12), Ui.dp(this, 22), Ui.dp(this, 12));
        go.setBackground(Ui.bg(Ui.PAPER, 14, this));
        go.setClickable(true);
        Ui.pressable(go);
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String c = code.getText().toString().trim();
                if (c.isEmpty()) return;
                code.setText("");
                handleCode(c, true);
            }
        });
        manual.addView(go);
        bottom.addView(manual, mp);
        settingsBtn = Ui.text(this, "إعدادات الكاميرا", 14, Ui.semi(), Ui.PAPER);
        settingsBtn.setGravity(Gravity.CENTER);
        settingsBtn.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 2));
        settingsBtn.setVisibility(View.GONE);
        settingsBtn.setClickable(true);
        settingsBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    Intent i = new Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                    i.setData(android.net.Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                } catch (Exception e) { Ui.toast(ScannerActivity.this, "ما تفتحتش الإعدادات"); }
            }
        });
        bottom.addView(settingsBtn, Ui.lpW());

        if ("pos".equals(mode)) {
            TextView done = Ui.text(this, "تم", 16, Ui.semi(), Ui.PAPER);
            done.setGravity(Gravity.CENTER);
            done.setMinHeight(Ui.dp(this, 52));
            done.setBackground(Ui.bgStroke(0x00000000, 0xFF555555, 1, 14, this));
            done.setClickable(true);
            Ui.pressable(done);
            LinearLayout.LayoutParams dp2 = Ui.lpW();
            dp2.topMargin = Ui.dp(this, 12);
            done.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { finishWithScanned(); }
            });
            bottom.addView(done, dp2);
        }
        FrameLayout.LayoutParams botLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        botLp.gravity = Gravity.BOTTOM;
        root.addView(bottom, botLp);

        setContentView(root);
        preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { openCamera(); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { configureTransform(w, h); }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {}
        });
    }

    private LinearLayout wrapIcon(ImageView iv, int bgColor) {
        LinearLayout l = Ui.col(this);
        l.setGravity(Gravity.CENTER);
        l.setBackground(Ui.bg(bgColor, 14, this));
        l.setLayoutParams(Ui.lp(Ui.dp(this, 50), Ui.dp(this, 50)));
        l.addView(iv);
        l.setClickable(true);
        Ui.pressable(l);
        return l;
    }

    // ---------- camera ----------
    @Override protected void onResume() {
        super.onResume();
        bgThread = new HandlerThread("hanout-camera");
        bgThread.start();
        bgHandler = new Handler(bgThread.getLooper());
        if (preview.isAvailable()) openCamera();
    }

    @Override protected void onPause() {
        closeCamera();
        if (bgThread != null) { bgThread.quitSafely(); bgThread = null; }
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (scanner != null) scanner.close();
        super.onDestroy();
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms,
                                                     int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req != REQ_CAMERA) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            if (settingsBtn != null) settingsBtn.setVisibility(View.GONE);
            hint.setText("امسح الباركود");
            if (preview != null && preview.isAvailable()) openCamera();
        } else {
            // Manual entry stays fully usable without the camera.
            hint.setText("الكاميرا مرفوضة — اكتب الكود");
            if (settingsBtn != null) settingsBtn.setVisibility(View.VISIBLE);
            if (manualCode != null) manualCode.requestFocus();
        }
    }

    private void openCamera() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            hint.setText("الكاميرا مرفوضة — اكتب الكود");
            if (settingsBtn != null) settingsBtn.setVisibility(View.VISIBLE);
            return;
        }
        if (settingsBtn != null) settingsBtn.setVisibility(View.GONE);
        try {
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            String camId = null;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    camId = id;
                    Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    sensorOrientation = so == null ? 90 : so;
                    Boolean flash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    hasFlash = flash != null && flash;
                    break;
                }
            }
            if (camId == null) { hint.setText("ما كاش كاميرا"); return; }
            reader = ImageReader.newInstance(1280, 720, ImageFormat.YUV_420_888, 2);
            reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override public void onImageAvailable(ImageReader r) { processFrame(r); }
            }, bgHandler);
            cm.openCamera(camId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) { camera = d; startPreview(); }
                @Override public void onDisconnected(CameraDevice d) { d.close(); camera = null; }
                @Override public void onError(CameraDevice d, int e) { d.close(); camera = null; }
            }, bgHandler);
        } catch (Exception e) {
            hint.setText("الكاميرا ما تفتحتش");
        }
    }

    private void startPreview() {
        try {
            SurfaceTexture st = preview.getSurfaceTexture();
            if (st == null || camera == null) return;
            st.setDefaultBufferSize(1280, 720);
            final Surface previewSurface = new Surface(st);
            List<Surface> surfaces = Arrays.asList(previewSurface, reader.getSurface());
            camera.createCaptureSession(surfaces, new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    session = s;
                    sendRequest(previewSurface);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            configureTransform(preview.getWidth(), preview.getHeight());
                        }
                    });
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) {}
            }, bgHandler);
        } catch (Exception e) { /* preview failure leaves manual entry usable */ }
    }

    private void sendRequest(Surface previewSurface) {
        try {
            CaptureRequest.Builder b = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(previewSurface);
            b.addTarget(reader.getSurface());
            b.set(CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            if (hasFlash) {
                b.set(CaptureRequest.FLASH_MODE,
                        torchOn ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
            }
            session.setRepeatingRequest(b.build(), null, bgHandler);
        } catch (Exception e) {}
    }

    private void toggleTorch() {
        if (!hasFlash) { Ui.toast(this, "ما كاش فلاش"); return; }
        torchOn = !torchOn;
        torchBtn.setColorFilter(torchOn ? 0xFFFFD54F : Ui.PAPER);
        if (torchBtn.getParent() instanceof android.view.View) {
            android.view.View wrap = (android.view.View) torchBtn.getParent();
            wrap.setSelected(torchOn);
            wrap.setContentDescription(torchOn ? "الفلاش مشعّل" : "الفلاش طافي");
        }
        if (camera != null && session != null && preview.getSurfaceTexture() != null) {
            sendRequest(new Surface(preview.getSurfaceTexture()));
        }
    }

    private void closeCamera() {
        try { if (session != null) { session.close(); session = null; } } catch (Exception e) {}
        try { if (camera != null) { camera.close(); camera = null; } } catch (Exception e) {}
        try { if (reader != null) { reader.close(); reader = null; } } catch (Exception e) {}
    }

    private void configureTransform(int w, int h) {
        if (w == 0 || h == 0) return;
        Matrix m = new Matrix();
        RectF viewRect = new RectF(0, 0, w, h);
        RectF bufferRect = new RectF(0, 0, 720, 1280);
        float cx = viewRect.centerX(), cy = viewRect.centerY();
        bufferRect.offset(cx - bufferRect.centerX(), cy - bufferRect.centerY());
        m.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL);
        float scale = Math.max((float) h / 1280, (float) w / 720);
        m.postScale(scale, scale, cx, cy);
        preview.setTransform(m);
    }

    private int rotationDegrees() {
        int rotation = getWindowManager().getDefaultDisplay().getRotation();
        int degrees = 0;
        switch (rotation) {
            case Surface.ROTATION_90: degrees = 90; break;
            case Surface.ROTATION_180: degrees = 180; break;
            case Surface.ROTATION_270: degrees = 270; break;
        }
        return (sensorOrientation - degrees + 360) % 360;
    }

    private void processFrame(ImageReader r) {
        Image image;
        try { image = r.acquireLatestImage(); } catch (Exception e) { return; }
        if (image == null) return;
        long now = System.currentTimeMillis();
        if (processing || finished || dialogOpen || now - lastFrameAt < 110) {
            image.close();
            return;
        }
        processing = true;
        lastFrameAt = now;
        final Image img = image;
        try {
            InputImage input = InputImage.fromMediaImage(img, rotationDegrees());
            scanner.process(input)
                .addOnSuccessListener(new com.google.android.gms.tasks.OnSuccessListener<List<Barcode>>() {
                    @Override public void onSuccess(List<Barcode> barcodes) {
                        Barcode best = null;
                        int bestRank = Integer.MAX_VALUE;
                        for (Barcode bc : barcodes) {
                            String raw = bc.getRawValue();
                            if (raw == null || raw.trim().isEmpty()) continue;
                            int rank;
                            switch (bc.getFormat()) {
                                case Barcode.FORMAT_EAN_13: rank = 0; break;
                                case Barcode.FORMAT_UPC_A: rank = 1; break;
                                case Barcode.FORMAT_EAN_8: rank = 2; break;
                                case Barcode.FORMAT_UPC_E: rank = 3; break;
                                default: continue;
                            }
                            if (rank < bestRank) { bestRank = rank; best = bc; }
                        }
                        if (best != null) {
                            final String raw = best.getRawValue().trim();
                            runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    gate.noteSeen(Barcodes.canonical(raw));
                                    handleCode(raw, false);
                                }
                            });
                        } else {
                            runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    gate.noteAbsent();
                                    // unknown needs CONSECUTIVE sightings
                                    pendingUnknownCode = "";
                                    pendingUnknownFrames = 0;
                                }
                            });
                        }
                    }
                })
                .addOnCompleteListener(new com.google.android.gms.tasks.OnCompleteListener<List<Barcode>>() {
                    @Override public void onComplete(com.google.android.gms.tasks.Task<List<Barcode>> t) {
                        try { img.close(); } catch (Exception e) {}
                        processing = false;
                    }
                });
        } catch (Exception e) {
            try { img.close(); } catch (Exception ignored) {}
            processing = false;
        }
    }

    // ---------- result handling ----------
    private synchronized void ensureCatalog() {
        if (!Catalog.isLoaded()) {
            try {
                java.io.InputStream in = getAssets().open("catalog-off.json.gz");
                Catalog.loadGzip(in);
                in.close();
            } catch (Exception e) { /* manual entry still works */ }
        }
        catalogReady = true;
    }

    private void finishWithScanned() {
        if (finished) return;
        finished = true;
        Intent data = new Intent();
        long[] ids = new long[scannedIds.size()];
        long[] qtys = new long[scannedQtys.size()];
        for (int i = 0; i < ids.length; i++) { ids[i] = scannedIds.get(i); qtys[i] = scannedQtys.get(i); }
        data.putExtra("productIds", ids);
        data.putExtra("qtys", qtys);
        setResult(RESULT_OK, data);
        finish();
    }

    @Override public void onBackPressed() { finishWithScanned(); }

    private void handleCode(final String rawCode, final boolean manual) {
        if (finished || dialogOpen) return;
        final String code = Barcodes.canonical(rawCode);
        if (code.isEmpty()) return;
        if ("single".equals(mode)) {
            if (manual && Barcodes.isGtinShaped(code)
                    && !Barcodes.isValidGtin(code)) {
                hint.setText("الكود غلط — تأكد من الأرقام");
                return;
            }
            finished = true;
            Beeper.beep(this);
            Intent data = new Intent();
            data.putExtra("barcode", code);
            setResult(RESULT_OK, data);
            finish();
            return;
        }
        // Re-arm gate: a held product is added once; it must leave the
        // frame before the same code can be accepted again. Manual
        // entry is deliberate and bypasses the gate.
        if (!manual && !gate.mayAccept(code)) {
            hint.setText("تسجّل — بعّد المنتج");
            return;
        }
        // 1) shop product
        Db.Product p = db.byBarcode(code);
        if (p != null) { acceptProduct(p, code); return; }
        // Manual typo gate: GTIN-shaped codes must pass the check
        // digit; short internal codes only when they already exist.
        if (manual && !Barcodes.manualCodeAcceptable(code, false)) {
            hint.setText("الكود غلط — تأكد من الأرقام");
            return;
        }
        // catalog must be loaded before anything is declared unknown;
        // ONE coalesced retry, preserving the manual/camera guards.
        if (!catalogReady && !Catalog.isLoaded()) {
            hint.setText("…");
            if (catalogWaiting) return;
            catalogWaiting = true;
            Thread t = new Thread(new Runnable() {
                @Override public void run() {
                    ensureCatalog();
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            catalogWaiting = false;
                            handleCode(code, manual);
                        }
                    });
                }
            }, "scanner-catalog-wait");
            t.setDaemon(true);
            t.start();
            return;
        }
        // 2) embedded catalog, 3) positive OFF cache
        Catalog.Entry entry = Catalog.lookup(code);
        boolean fromCache = false;
        if (entry == null) {
            Db.OffCacheRow row = db.offCacheGet(code);
            if (row != null && !row.negative) { entry = row.entry; fromCache = true; }
        }
        int verdict = ScanLogic.resolve(false, entry != null && !fromCache,
                entry != null && fromCache);
        if (verdict == ScanLogic.CATALOG || verdict == ScanLogic.CACHE) {
            pendingUnknownCode = ""; pendingUnknownFrames = 0;
            gate.block(code);
            showRegisterDialog(code, entry);
            return;
        }
        // 4) unknown: camera needs the same code in 2 consecutive frames
        if (code.equals(pendingUnknownCode)) pendingUnknownFrames++;
        else { pendingUnknownCode = code; pendingUnknownFrames = 1; }
        if (!ScanLogic.unknownConfirmed(pendingUnknownCode, code,
                pendingUnknownFrames, manual)) {
            hint.setText("…");
            return;
        }
        pendingUnknownCode = ""; pendingUnknownFrames = 0;
        gate.block(code);
        showRegisterDialog(code, null);
    }

    private void acceptProduct(Db.Product p, String code) {
        gate.block(code);
        if (p.weightBased) { showWeightDialog(p, code); return; }
        addScanned(p.id, 1);
        Beeper.beep(this);
        long q = 0;
        for (int i = 0; i < scannedIds.size(); i++)
            if (scannedIds.get(i) == p.id) q += scannedQtys.get(i);
        lastAdded.setText(Money.iso(p.name)
                + (q > 1 ? " ×" + Money.iso(String.valueOf(q)) : "")
                + " — " + Money.fmt(p.price * q));
        hint.setText("امسح اللي بعدو");
    }

    private long scannedGrams(long productId) {
        long g = 0;
        for (int i = 0; i < scannedIds.size(); i++)
            if (scannedIds.get(i) == productId) g += scannedQtys.get(i);
        return g;
    }

    private void addScanned(long productId, long qty) {
        scannedIds.add(productId);
        scannedQtys.add(qty);
    }

    private void showWeightDialog(final Db.Product p, final String code) {
        dialogOpen = true;
        gate.block(code); // cancel must not reopen while product is held
        final long already = scannedGrams(p.id);
        LinearLayout body = Ui.sheetBody(this, p.name, Money.fmtPerKg(p.price)
                + (already > 0 ? " · تسجّل " + Money.weightLabel(already) : ""));
        final EditText grams = Ui.input(this, "الوزن (غ)", true, false);
        body.addView(Ui.field(this, "الوزن (غ)", grams));
        LinearLayout chips = Ui.row(this);
        for (final long g : new long[]{100, 250, 500, 750, 1000}) {
            TextView chip = Ui.chip(this, Money.weightLabel(g), false);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    grams.setText(String.valueOf(g));
                    grams.setSelection(grams.getText().length());
                }
            });
            chips.addView(chip);
        }
        body.addView(chips, Ui.lpW());
        final TextView preview = Ui.text(this, "", 17, Ui.bold(), Ui.INK);
        LinearLayout.LayoutParams pvp = Ui.lpW();
        pvp.topMargin = Ui.dp(this, 16);
        preview.setGravity(Gravity.CENTER);
        body.addView(preview, pvp);
        grams.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                long g = Ui.parseLong(grams);
                if (g <= 0) { preview.setText(""); return; }
                long total = Money.lineTotal(p.price, g, true);
                String t = Money.weightLabel(g) + " = " + Money.fmt(total);
                if (already > 0) {
                    t += " · المجموع " + Money.weightLabel(already + g)
                            + " = " + Money.fmt(
                                    Money.lineTotal(p.price, already + g, true));
                }
                preview.setText(t);
                preview.setTextColor(total <= 0 ? Ui.DANGER : Ui.INK);
            }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });
        LinearLayout actions = Ui.row(this);
        LinearLayout.LayoutParams ap = Ui.lpW(); ap.topMargin = Ui.dp(this, 18);
        TextView cancel = Ui.softButton(this, "إلغاء");
        LinearLayout.LayoutParams c1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c1.weight = 1; c1.setMarginEnd(Ui.dp(this, 10));
        actions.addView(cancel, c1);
        TextView ok = Ui.button(this, "زيد", true);
        LinearLayout.LayoutParams c2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2.weight = 1;
        actions.addView(ok, c2);
        body.addView(actions, ap);
        final android.app.AlertDialog d = Ui.sheetWithKeyboard(this, Ui.scroll(this, body), grams);
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface di) { dialogOpen = false; }
        });
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                long g = Ui.parseLong(grams);
                if (g <= 0) { Ui.toast(ScannerActivity.this, "اكتب الوزن"); return; }
                if (g > 200000) {
                    Ui.toast(ScannerActivity.this, "الوزن كبير بزاف — تأكد");
                    return;
                }
                if (Money.lineTotal(p.price, g, true) <= 0) {
                    Ui.toast(ScannerActivity.this, "الوزن بالغرام — ذا يسوى 0 دج");
                    return;
                }
                addScanned(p.id, g);
                gate.block(code);
                Beeper.beep(ScannerActivity.this);
                long totalG = scannedGrams(p.id);
                lastAdded.setText(Money.iso(p.name) + " " + Money.weightLabel(totalG)
                        + " — " + Money.fmt(Money.lineTotal(p.price, totalG, true)));
                hint.setText("امسح اللي بعدو");
                d.dismiss();
            }
        });
    }

    /** Register a catalog/cache/unknown code in-scanner: price prompt with
     *  the name prefilled when known; «موجود عندي؟» attaches the barcode to
     *  an existing product instead of duplicating it. Scanner stays open. */
    private void showRegisterDialog(final String code, final Catalog.Entry found) {
        dialogOpen = true;
        final String[] photo = {found != null ? found.photo : ""};
        final String[] category = {found != null && !found.category.isEmpty()
                ? found.category : "متفرقات"};
        LinearLayout body = Ui.sheetBody(this,
                found != null ? found.name : "منتج جديد", code);
        if (found != null && !found.photo.isEmpty()) {
            View thumb = ImageLoader.thumb(this, found.photo, found.name, 84);
            LinearLayout.LayoutParams tp = Ui.lp(Ui.dp(this, 84), Ui.dp(this, 84));
            tp.gravity = Gravity.CENTER_HORIZONTAL;
            tp.bottomMargin = Ui.dp(this, 12);
            body.addView(thumb, tp);
        }
        final EditText name = Ui.input(this, "اسم المنتج", false, false);
        if (found != null) name.setText(found.name);
        body.addView(Ui.field(this, "الاسم", name));
        final TextView meta = Ui.text(this,
                found != null ? found.metaLine() : "", 13, Ui.reg(), Ui.MUTED);
        LinearLayout.LayoutParams mp = Ui.lpW(); mp.bottomMargin = Ui.dp(this, 12);
        body.addView(meta, mp);
        LinearLayout rowL = Ui.row(this);
        final EditText price = Ui.input(this, "0", true, false);
        LinearLayout f1 = Ui.field(this, "السعر (دج)", price);
        LinearLayout.LayoutParams f1p = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        f1p.weight = 1; f1p.setMarginEnd(Ui.dp(this, 10));
        rowL.addView(f1, f1p);
        final EditText cost = Ui.input(this, "غير معروف", true, false);
        LinearLayout f2 = Ui.field(this, "سعر الشراء", cost);
        LinearLayout.LayoutParams f2p = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        f2p.weight = 1;
        rowL.addView(f2, f2p);
        body.addView(rowL, Ui.lpW());

        // «موجود عندي؟» — attach to an existing product
        TextView attachToggle = Ui.softButton(this, "موجود عندي؟");
        body.addView(attachToggle, Ui.lpW());
        final LinearLayout attachBox = Ui.col(this);
        attachBox.setVisibility(View.GONE);
        final EditText attachSearch = Ui.input(this, "ابحث بالاسم…", false, false);
        LinearLayout.LayoutParams asp = Ui.lpW(); asp.topMargin = Ui.dp(this, 12);
        attachBox.addView(attachSearch, asp);
        final LinearLayout attachResults = Ui.col(this);
        attachBox.addView(attachResults, Ui.lpW());
        body.addView(attachBox, Ui.lpW());

        LinearLayout actions = Ui.row(this);
        LinearLayout.LayoutParams ap = Ui.lpW(); ap.topMargin = Ui.dp(this, 16);
        TextView cancel = Ui.softButton(this, "إلغاء");
        LinearLayout.LayoutParams c1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c1.weight = 1; c1.setMarginEnd(Ui.dp(this, 10));
        actions.addView(cancel, c1);
        TextView ok = Ui.button(this, "سجّل وزيد", true);
        LinearLayout.LayoutParams c2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2.weight = 1;
        actions.addView(ok, c2);
        body.addView(actions, ap);

        final android.app.AlertDialog d = Ui.sheet(this, Ui.scroll(this, body));
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface di) { dialogOpen = false; }
        });
        if (found != null) price.requestFocus(); else name.requestFocus();
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                gate.block(code); // stays blocked until it leaves frame
                d.dismiss();
            }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String n = name.getText().toString().trim();
                long pr = Ui.parseLong(price);
                if (n.isEmpty() || pr <= 0) {
                    Ui.toast(ScannerActivity.this, "الاسم والسعر لازمين");
                    return;
                }
                if (!Money.validPrice(pr)
                        || !Money.validCost(Ui.parseLong(cost))) {
                    Ui.toast(ScannerActivity.this, "السعر كبير بزاف — تأكد");
                    return;
                }
                Db.Product p = new Db.Product();
                p.name = n; p.barcode = code; p.price = pr;
                // Honest: stock untracked, cost unknown when left empty.
                p.cost = Ui.parseLong(cost); p.stock = 0; p.stockTracked = false;
                p.category = category[0]; p.photo = photo[0];
                long id = db.saveProduct(p);
                if (id <= 0) {
                    Ui.toast(ScannerActivity.this, "ما تسجّلش — عاود");
                    return;
                }
                Db.Product back = db.byBarcode(code);
                if (back == null) {
                    Ui.toast(ScannerActivity.this, "ما تسجّلش — عاود");
                    return;
                }
                d.dismiss();
                acceptProduct(back, code);
            }
        });
        attachToggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                attachBox.setVisibility(attachBox.getVisibility() == View.VISIBLE
                        ? View.GONE : View.VISIBLE);
                if (attachBox.getVisibility() == View.VISIBLE) attachSearch.requestFocus();
            }
        });
        attachSearch.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable s) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                attachResults.removeAllViews();
                String q = s.toString().trim();
                if (q.length() < 2) return;
                java.util.List<Db.Product> hits = db.products(q, "");
                int shown = 0;
                for (final Db.Product cand : hits) {
                    if (shown++ >= 8) break;
                    LinearLayout row = Ui.row(ScannerActivity.this);
                    row.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE, 1, 14, ScannerActivity.this));
                    row.setPadding(Ui.dp(ScannerActivity.this, 12), Ui.dp(ScannerActivity.this, 10),
                            Ui.dp(ScannerActivity.this, 12), Ui.dp(ScannerActivity.this, 10));
                    row.addView(ImageLoader.thumb(ScannerActivity.this, cand.photo, cand.name, 40));
                    LinearLayout info = Ui.col(ScannerActivity.this);
                    LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                    ilp.weight = 1; ilp.setMarginStart(Ui.dp(ScannerActivity.this, 10));
                    info.addView(Ui.text(ScannerActivity.this, cand.name, 15, Ui.semi(), Ui.INK));
                    info.addView(Ui.text(ScannerActivity.this,
                            cand.barcode.isEmpty() ? "بلا باركود" : cand.barcode,
                            12.5f, Ui.reg(), Ui.MUTED));
                    row.addView(info, ilp);
                    row.addView(Ui.text(ScannerActivity.this, Money.fmt(cand.price),
                            15, Ui.bold(), Ui.INK));
                    row.setClickable(true);
                    Ui.pressable(row);
                    row.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            if (!db.attachBarcode(cand.id, code)) {
                                Ui.toast(ScannerActivity.this, "ما تربطش الباركود");
                                return;
                            }
                            Db.Product back = db.byBarcode(code);
                            if (back == null) {
                                Ui.toast(ScannerActivity.this, "ما تربطش الباركود");
                                return;
                            }
                            d.dismiss();
                            acceptProduct(back, code);
                        }
                    });
                    LinearLayout.LayoutParams rp = Ui.lpW();
                    rp.topMargin = Ui.dp(ScannerActivity.this, 8);
                    attachResults.addView(row, rp);
                }
            }
        });

        // Unknown everywhere: optional online OFF lookup fills the name.
        if (found == null) {
            Db.OffCacheRow row = db.offCacheGet(code);
            boolean freshNegative = row != null && row.negative
                    && ScanLogic.negativeCacheFresh(row.ts, System.currentTimeMillis());
            if (!freshNegative) {
                meta.setText("Open Food Facts…");
                final String initialName = name.getText().toString();
                OffApi.lookupAsync(code, new OffApi.Callback() {
                    @Override public void onResult(final OffApi.Result r) {
                        if (r.status == OffApi.FOUND && r.entry != null) {
                            db.offCachePut(r.entry, false);
                        } else if (r.status == OffApi.NOT_FOUND) {
                            Catalog.Entry neg = new Catalog.Entry();
                            neg.barcode = code;
                            db.offCachePut(neg, true);
                        }
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                if (!d.isShowing()) return;
                                if (r.status == OffApi.FOUND && r.entry != null) {
                                    if (name.getText().toString().equals(initialName)) {
                                        name.setText(r.entry.name);
                                        if (!r.entry.category.isEmpty())
                                            category[0] = r.entry.category;
                                        photo[0] = r.entry.photo;
                                        price.requestFocus();
                                    }
                                    meta.setText(r.entry.metaLine());
                                } else {
                                    meta.setText("");
                                }
                            }
                        });
                    }
                });
            }
        }
    }

    /** Dimmed surround + white corner brackets. */
    static class ScanOverlay extends View {
        private final android.graphics.Paint dim = new android.graphics.Paint();
        private final android.graphics.Paint line = new android.graphics.Paint();
        ScanOverlay(Context c) {
            super(c);
            dim.setColor(0x59000000);
            line.setColor(0xFFFFFFFF);
            line.setStyle(android.graphics.Paint.Style.STROKE);
            line.setStrokeWidth(Ui.dp(c, 3.5f));
            line.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        }
        @Override protected void onDraw(android.graphics.Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float fw = w * 0.82f, fh = fw * 0.62f;
            float left = (w - fw) / 2, top = h * 0.30f;
            float right = left + fw, bottom = top + fh;
            canvas.drawRect(0, 0, w, top, dim);
            canvas.drawRect(0, bottom, w, h, dim);
            canvas.drawRect(0, top, left, bottom, dim);
            canvas.drawRect(right, top, w, bottom, dim);
            float len = Ui.dp(getContext(), 34), r = Ui.dp(getContext(), 18);
            android.graphics.Path p = new android.graphics.Path();
            // top-start
            p.moveTo(left, top + len); p.lineTo(left, top + r);
            p.quadTo(left, top, left + r, top); p.lineTo(left + len, top);
            // top-end
            p.moveTo(right - len, top); p.lineTo(right - r, top);
            p.quadTo(right, top, right, top + r); p.lineTo(right, top + len);
            // bottom-end
            p.moveTo(right, bottom - len); p.lineTo(right, bottom - r);
            p.quadTo(right, bottom, right - r, bottom); p.lineTo(right - len, bottom);
            // bottom-start
            p.moveTo(left + len, bottom); p.lineTo(left + r, bottom);
            p.quadTo(left, bottom, left, bottom - r); p.lineTo(left, bottom - len);
            canvas.drawPath(p, line);
            // center scan line
            android.graphics.Paint thin = new android.graphics.Paint();
            thin.setColor(0x66FFFFFF);
            thin.setStrokeWidth(Ui.dp(getContext(), 1.5f));
            canvas.drawLine(left + Ui.dp(getContext(), 18), (top + bottom) / 2,
                    right - Ui.dp(getContext(), 18), (top + bottom) / 2, thin);
        }
    }
}
