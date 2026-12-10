package com.wodelaica;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.chaquo.python.Python;
import com.chaquo.python.PyObject;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.List;

public class MainActivity extends Activity {
    private static final int REQ_CAM = 100;
    private static final int REQ_PICK = 200;

    private CameraManager cm;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader imageReader;
    private TextureView preview;
    private HandlerThread bgThread;
    private Handler bgHandler;
    private String cameraId;
    private Size jpegSize;
    private CaptureRequest.Builder previewBuilder;

    private int evValue = 0;
    private String currentStyle = "m9";
    private String currentMode = "leica";
    private String watermarkType = "none";
    private String deviceModel = "蜗的徕卡";
    private Uri pickedUri = null;

    private TextView btnEv, btnRatio, btnWatermark;
    private SeekBar evSeekbar;
    private TextView modeLeica, modeLegend, modeColor;
    private LinearLayout styleBar;
    private ImageView thumbnail;
    private String currentRatio = "4:3";

    private static final String[][] STYLE_GROUPS = {
        {"m9", "m10r", "m3"},
        {"ccd", "contemporary", "bw_film"},
    };
    private static final String[][] STYLE_LABELS = {
        {"M9", "M10R", "M3"},
        {"CCD", "当代", "黑白"},
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        initViews();
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM);
        } else {
            openCamera();
        }
    }

    private void initViews() {
        preview = findViewById(R.id.preview);
        btnEv = findViewById(R.id.btn_ev);
        btnRatio = findViewById(R.id.btn_ratio);
        btnWatermark = findViewById(R.id.btn_watermark);
        evSeekbar = findViewById(R.id.ev_seekbar);
        modeLeica = findViewById(R.id.mode_leica);
        modeLegend = findViewById(R.id.mode_legend);
        modeColor = findViewById(R.id.mode_color);
        styleBar = findViewById(R.id.style_bar);
        thumbnail = findViewById(R.id.thumbnail);
        View shutter = findViewById(R.id.shutter);

        btnEv.setOnClickListener(v -> {
            boolean vis = evSeekbar.getVisibility() == View.VISIBLE;
            evSeekbar.setVisibility(vis ? View.GONE : View.VISIBLE);
        });
        btnRatio.setOnClickListener(v -> cycleRatio());
        btnWatermark.setOnClickListener(v -> showWatermarkDialog());

        evSeekbar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                evValue = p - 12;
                btnEv.setText("EV " + (evValue / 3.0f));
                applyEv();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });

        shutter.setOnClickListener(v -> capture());
        modeLeica.setOnClickListener(v -> switchMode("leica"));
        modeLegend.setOnClickListener(v -> switchMode("legend"));
        modeColor.setOnClickListener(v -> switchMode("color"));

        switchMode("leica");
    }

    private void showWatermarkDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(50, 30, 50, 10);

        RadioGroup rg = new RadioGroup(this);
        rg.setOrientation(LinearLayout.VERTICAL);
        RadioButton rbNone = new RadioButton(this);
        rbNone.setText("无水印");
        RadioButton rbLeica = new RadioButton(this);
        rbLeica.setText("徕卡水印");
        RadioButton rbHassel = new RadioButton(this);
        rbHassel.setText("哈苏水印");
        rg.addView(rbNone);
        rg.addView(rbLeica);
        rg.addView(rbHassel);
        if ("leica".equals(watermarkType)) rbLeica.setChecked(true);
        else if ("hasselblad".equals(watermarkType)) rbHassel.setChecked(true);
        else rbNone.setChecked(true);
        layout.addView(rg);

        final EditText editModel = new EditText(this);
        editModel.setHint("自定义机型名");
        editModel.setText(deviceModel);
        layout.addView(editModel);

        new AlertDialog.Builder(this)
            .setTitle("水印设置")
            .setView(layout)
            .setPositiveButton("确定", (d, w) -> {
                if (rbLeica.isChecked()) watermarkType = "leica";
                else if (rbHassel.isChecked()) watermarkType = "hasselblad";
                else watermarkType = "none";
                String m = editModel.getText().toString().trim();
                if (!m.isEmpty()) deviceModel = m;
                String show = "none".equals(watermarkType) ? "水印·关" :
                        ("leica".equals(watermarkType) ? "水印·徕卡" : "水印·哈苏");
                btnWatermark.setText(show);
            })
            .setNegativeButton("取消", null)
            .show();
    }

  private void cycleRatio() {
        String[] ratios = {"4:3", "16:9", "1:1", "全屏"};
        int i = 0;
        for (int j = 0; j < ratios.length; j++) if (ratios[j].equals(currentRatio)) i = (j+1)%ratios.length;
        currentRatio = ratios[i];
        btnRatio.setText(currentRatio);
        Toast.makeText(this, "比例: " + currentRatio, Toast.LENGTH_SHORT).show();
    }

    private void switchMode(String mode) {
        currentMode = mode;
        modeLeica.setTextColor(mode.equals("leica") ? 0xFFFFFFFF : 0x99FFFFFF);
        modeLegend.setTextColor(mode.equals("legend") ? 0xFFFFFFFF : 0x99FFFFFF);
        modeColor.setTextColor(mode.equals("color") ? 0xFFFFFFFF : 0x99FFFFFF);

        styleBar.removeAllViews();
        if (mode.equals("color")) {
            final String[] colorStyles = {"m9", "m10r", "m3", "ccd", "contemporary", "bw_film"};
            final String[] colorLabels = {"M9", "M10R", "M3", "CCD", "当代", "黑白"};
            for (int i = 0; i < 6; i++) {
                TextView sv = new TextView(this);
                final String style = colorStyles[i];
                sv.setText(colorLabels[i]);
                sv.setTextColor(0xFFFFFFFF);
                sv.setTextSize(12);
                sv.setPadding(12, 8, 12, 8);
                sv.setOnClickListener(v -> { currentStyle = style; pickPhoto(); });
                styleBar.addView(sv);
            }
        } else {
            final int idx = mode.equals("leica") ? 0 : 1;
            for (int i = 0; i < 3; i++) {
                TextView sv = new TextView(this);
                final String style = STYLE_GROUPS[idx][i];
                final int itemIndex = i;
                sv.setText(STYLE_LABELS[idx][i]);
                sv.setTextColor(i == 0 ? 0xFFFFFFFF : 0x66FFFFFF);
                sv.setTextSize(14);
                sv.setPadding(20, 8, 20, 8);
                sv.setOnClickListener(v -> {
                    currentStyle = style;
                    refreshStyleBar(idx, itemIndex);
                });
                styleBar.addView(sv);
            }
            currentStyle = STYLE_GROUPS[idx][0];
        }
    }

    private void refreshStyleBar(int groupIdx, int selected) {
        styleBar.removeAllViews();
        for (int i = 0; i < 3; i++) {
            TextView sv = new TextView(this);
            final String style = STYLE_GROUPS[groupIdx][i];
            final int itemIndex = i;
            sv.setText(STYLE_LABELS[groupIdx][i]);
            sv.setTextColor(i == selected ? 0xFFFFFFFF : 0x66FFFFFF);
            sv.setTextSize(14);
            sv.setPadding(20, 8, 20, 8);
            sv.setOnClickListener(v -> { currentStyle = style; refreshStyleBar(groupIdx, itemIndex); });
            styleBar.addView(sv);
        }
    }

    private void openCamera() {
        try {
            String[] ids = cm.getCameraIdList();
            cameraId = ids[0];
            for (String id : ids) {
                if (cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
                        == CameraCharacteristics.LENS_FACING_BACK) { cameraId = id; break; }
            }
            CameraCharacteristics c = cm.getCameraCharacteristics(cameraId);
            Size[] jpgs = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP).getOutputSizes(ImageFormat.JPEG);
            jpegSize = jpgs[0];
            for (Size s : jpgs) if (s.getWidth()*s.getHeight() > jpegSize.getWidth()*jpegSize.getHeight()) jpegSize = s;

            bgThread = new HandlerThread("cam");
            bgThread.start();
            bgHandler = new Handler(bgThread.getLooper());

            imageReader = ImageReader.newInstance(jpegSize.getWidth(), jpegSize.getHeight(), ImageFormat.JPEG, 2);
            imageReader.setOnImageAvailableListener(r -> {
                Image img = r.acquireLatestImage();
                if (img == null) return;
                ByteBuffer buf = img.getPlanes()[0].getBuffer();
                byte[] data = new byte[buf.remaining()];
                buf.get(data);
                img.close();
                onJpeg(data);
            }, bgHandler);

            if (preview.isAvailable()) startPreview();
            else preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { startPreview(); }
                @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {}
                @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { return true; }
                @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}
            });

            cm.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) { camera = d; createSession(); }
                @Override public void onDisconnected(CameraDevice d) { d.close(); camera = null; }
                @Override public void onError(CameraDevice d, int e) { d.close(); camera = null; }
            }, bgHandler);
        } catch (Exception e) {
            Toast.makeText(this, "相机失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void startPreview() {
        if (camera == null || !preview.isAvailable()) return;
        try {
            SurfaceTexture st = preview.getSurfaceTexture();
            st.setDefaultBufferSize(jpegSize.getWidth(), jpegSize.getHeight());
            Surface surface = new Surface(st);
            previewBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            previewBuilder.addTarget(surface);
            camera.createCaptureSession(Arrays.asList(surface, imageReader.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession s) { session = s; applyEv(); }
                        @Override public void onConfigureFailed(CameraCaptureSession s) {}
                    }, bgHandler);
        } catch (Exception e) {}
    }

    private void applyEv() {
        if (session == null || previewBuilder == null) return;
        try {
            previewBuilder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, evValue);
            previewBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            session.setRepeatingRequest(previewBuilder.build(), null, bgHandler);
        } catch (Exception e) {}
    }

    private void createSession() { if (camera != null) startPreview(); }

    private void capture() {
        if (session == null) return;
        try {
            CaptureRequest.Builder cap = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            cap.addTarget(imageReader.getSurface());
            cap.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            cap.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, evValue);
            session.capture(cap.build(), null, bgHandler);
        } catch (Exception e) {
            Toast.makeText(this, "拍照失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

  private void onJpeg(final byte[] jpegData) {
        new Thread(() -> {
            try {
                Bitmap bmp = BitmapFactory.decodeByteArray(jpegData, 0, jpegData.length);
                int w = bmp.getWidth(), h = bmp.getHeight();
                int max = 1500;
                if (Math.max(w, h) > max) {
                    float s = max / (float) Math.max(w, h);
                    bmp = Bitmap.createScaledBitmap(bmp, (int)(w*s), (int)(h*s), true);
                    w = bmp.getWidth(); h = bmp.getHeight();
                }
                final Bitmap thumb = Bitmap.createScaledBitmap(bmp, 112, 112, false);
                runOnUiThread(() -> thumbnail.setImageBitmap(thumb));

                int[] px = new int[w*h];
                bmp.getPixels(px, 0, w, 0, 0, w, h);
                float[] rgb = new float[w*h*3];
                for (int i = 0; i < w*h; i++) {
                    rgb[i*3]   = ((px[i]>>16)&0xFF)/255.0f;
                    rgb[i*3+1] = ((px[i]>>8)&0xFF)/255.0f;
                    rgb[i*3+2] = (px[i]&0xFF)/255.0f;
                }
                Python py = Python.getInstance();
                PyObject engine = py.getModule("style_engine");
                PyObject result = engine.callAttr("apply_style_rgb", w, h, rgb, currentStyle);
                List<PyObject> list = result.asList();
                int[] outPx = new int[w*h];
                for (int i = 0; i < w*h; i++) {
                    int r = list.get(i*3).toInt();
                    int g = list.get(i*3+1).toInt();
                    int bl = list.get(i*3+2).toInt();
                    outPx[i] = (0xFF<<24) | (r<<16) | (g<<8) | bl;
                }
                Bitmap outBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                outBmp.setPixels(outPx, 0, w, 0, 0, w, h);
                saveToGallery(outBmp);
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "处理失败: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void pickPhoto() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(i, REQ_PICK);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK && resultCode == RESULT_OK && data != null) {
            pickedUri = data.getData();
            processPickedPhoto(pickedUri);
        }
    }

    private void processPickedPhoto(Uri uri) {
        new Thread(() -> {
            try {
                InputStream in = getContentResolver().openInputStream(uri);
                Bitmap bmp = BitmapFactory.decodeStream(in);
                in.close();
                int w = bmp.getWidth(), h = bmp.getHeight();
                int max = 2000;
                if (Math.max(w, h) > max) {
                    float s = max / (float) Math.max(w, h);
                    bmp = Bitmap.createScaledBitmap(bmp, (int)(w*s), (int)(h*s), true);
                    w = bmp.getWidth(); h = bmp.getHeight();
                }
                final Bitmap thumb = Bitmap.createScaledBitmap(bmp, 112, 112, false);
                runOnUiThread(() -> thumbnail.setImageBitmap(thumb));

                int[] px = new int[w*h];
                bmp.getPixels(px, 0, w, 0, 0, w, h);
                float[] rgb = new float[w*h*3];
                for (int i = 0; i < w*h; i++) {
                    rgb[i*3]   = ((px[i]>>16)&0xFF)/255.0f;
                    rgb[i*3+1] = ((px[i]>>8)&0xFF)/255.0f;
                    rgb[i*3+2] = (px[i]&0xFF)/255.0f;
                }
                Python py = Python.getInstance();
                PyObject engine = py.getModule("style_engine");
                PyObject result = engine.callAttr("apply_style_rgb", w, h, rgb, currentStyle);
                List<PyObject> list = result.asList();
                int[] outPx = new int[w*h];
                for (int i = 0; i < w*h; i++) {
                    int r = list.get(i*3).toInt();
                    int g = list.get(i*3+1).toInt();
                    int bl = list.get(i*3+2).toInt();
                    outPx[i] = (0xFF<<24) | (r<<16) | (g<<8) | bl;
                }
                Bitmap outBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                outBmp.setPixels(outPx, 0, w, 0, 0, w, h);
                saveToGallery(outBmp);
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "处理失败: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private Bitmap applyWatermark(Bitmap src) {
        if ("none".equals(watermarkType)) return src;
        Bitmap out = src.copy(Bitmap.Config.ARGB_8888, true);
        Canvas canvas = new Canvas(out);
        int W = out.getWidth(), H = out.getHeight();
        int base = Math.max(W, H);

        Paint p = new Paint();
        p.setAntiAlias(true);
        p.setShadowLayer(4, 0, 2, 0x88000000);
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy.MM.dd HH:mm");
        String time = fmt.format(new Date());

        if ("leica".equals(watermarkType)) {
            float s = base / 1500f;
            p.setColor(Color.parseColor("#E60000"));
            canvas.drawCircle(40*s, H - 40*s, 12*s, p);
            p.setColor(0xFFFFFFFF);
            p.setTextSize(34*s);
            canvas.drawText("LEICA  " + deviceModel, 62*s, H - 34*s, p);
            p.setTextSize(28*s);
            canvas.drawText(currentStyle + "  " + time, 40*s, H - 90*s, p);
        } else if ("hasselblad".equals(watermarkType)) {
            float s = base / 1500f;
            p.setColor(0xFFFFFFFF);
            p.setTextSize(44*s);
            p.setTextSkewX(-0.25f);
            canvas.drawText("H", W - 130*s, H - 40*s, p);
            p.setTextSkewX(0f);
            p.setTextSize(28*s);
            canvas.drawText("HASSELBLAD  " + deviceModel, W - 300*s, H - 84*s, p);
            canvas.drawText(time, W - 300*s, H - 120*s, p);
        }
        return out;
    }

    private void saveToGallery(Bitmap bmp) {
        bmp = applyWatermark(bmp);
        try {
            String name = "Wodelaica_" + currentStyle + "_" + System.currentTimeMillis() + ".jpg";
            android.content.ContentValues v = new android.content.ContentValues();
            v.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name);
            v.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            v.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Wodelaica");
            android.net.Uri uri = getContentResolver().insert(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            java.io.OutputStream os = getContentResolver().openOutputStream(uri);
            bmp.compress(Bitmap.CompressFormat.JPEG, 95, os);
            os.close();
            runOnUiThread(() -> Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show());
        } catch (Exception e) {
            runOnUiThread(() -> Toast.makeText(this, "保存失败", Toast.LENGTH_SHORT).show());
        }
    }
}
