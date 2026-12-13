package com.Abo;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;
import android.speech.tts.TextToSpeech;
import java.nio.ByteBuffer;
import java.util.Locale;

public class FloatingService extends Service {
    private WindowManager windowManager;
    private View floatingView;
    private LinearLayout mainOverlayContainer;
    private Button bubbleBtn;
    private TextToSpeech tts;
    
    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private Handler captureHandler = new Handler();
    private boolean isCapturing = false;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        startForegroundServiceNotification();

        tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int status) {
                if (status != TextToSpeech.ERROR) {
                    SharedPreferences prefs = getSharedPreferences("AboSettings", MODE_PRIVATE);
                    String gender = prefs.getString("VOICE_GENDER", "female");
                    String language = prefs.getString("VOICE_LANGUAGE", "en");

                    if (language.equals("hi")) tts.setLanguage(new Locale("hi", "IN"));
                    else tts.setLanguage(Locale.US);

                    if (gender.equals("male")) tts.setPitch(0.8f);
                    else tts.setPitch(1.2f);
                }
            }
        });

        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        floatingView = LayoutInflater.from(this).inflate(R.layout.overlay_layout, null);

        mainOverlayContainer = (LinearLayout) floatingView.findViewById(R.id.mainOverlayContainer);
        bubbleBtn = (Button) floatingView.findViewById(R.id.bubbleBtn);
        WebView webView = (WebView) floatingView.findViewById(R.id.webView);

        WebSettings webSettings = webView.getSettings();
        webSettings.setJavaScriptEnabled(true);
        webSettings.setDomStorageEnabled(true);
        webView.addJavascriptInterface(new WebAppInterface(), "AndroidApp");
        webView.loadUrl("file:///android_asset/overlay.html");
        webView.setWebViewClient(new WebViewClient());

        bubbleBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mainOverlayContainer.setVisibility(View.VISIBLE);
                bubbleBtn.setVisibility(View.GONE);
            }
        });

        int layoutFlag;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            layoutFlag = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        } else {
            layoutFlag = WindowManager.LayoutParams.TYPE_PHONE;
        }

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, 
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutFlag,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);

        params.gravity = Gravity.CENTER; 
        windowManager.addView(floatingView, params);
    }
    
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.hasExtra("RESULT_CODE")) {
            int resultCode = intent.getIntExtra("RESULT_CODE", -1);
            Intent data = intent.getParcelableExtra("DATA");
            setupMediaProjection(resultCode, data);
        }
        return START_NOT_STICKY;
    }

    private void setupMediaProjection(int resultCode, Intent data) {
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        mediaProjection = mpm.getMediaProjection(resultCode, data);

        DisplayMetrics metrics = getResources().getDisplayMetrics();
        int width = metrics.widthPixels;
        int height = metrics.heightPixels;
        int density = metrics.densityDpi;

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
        virtualDisplay = mediaProjection.createVirtualDisplay("ScreenCapture",
                width, height, density, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.getSurface(), null, null);
    }

    private void startCapturing() {
        isCapturing = true;
        captureHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!isCapturing) return;
                takeScreenshot();
                captureHandler.postDelayed(this, 5000);
            }
        }, 5000);
    }

    private void takeScreenshot() {
        if (imageReader == null) return;
        Image image = imageReader.acquireLatestImage();
        if (image != null) {
            Image.Plane[] planes = image.getPlanes();
            ByteBuffer buffer = planes[0].getBuffer();
            int pixelStride = planes[0].getPixelStride();
            int rowStride = planes[0].getRowStride();
            int rowPadding = rowStride - pixelStride * image.getWidth();

            Bitmap bitmap = Bitmap.createBitmap(image.getWidth() + rowPadding / pixelStride, image.getHeight(), Bitmap.Config.ARGB_8888);
            bitmap.copyPixelsFromBuffer(buffer);
            
            image.close();
            bitmap.recycle();
        }
    }

    public class WebAppInterface {
        @JavascriptInterface
        public void hideOverlay() {
            new Handler(getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    mainOverlayContainer.setVisibility(View.GONE);
                    bubbleBtn.setVisibility(View.VISIBLE);
                }
            });
        }

        @JavascriptInterface
        public void speak(String text) {
            if (tts != null) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, null);
        }

        @JavascriptInterface
        public void toggleScreenshot() {
            new Handler(getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    if (!isCapturing) {
                        startCapturing();
                        Toast.makeText(FloatingService.this, "Auto Screenshot Started", Toast.LENGTH_SHORT).show();
                    } else {
                        isCapturing = false;
                        Toast.makeText(FloatingService.this, "Auto Screenshot Stopped", Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }
    }

    private void startForegroundServiceNotification() {
        String channelId = "abo_service";
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(channelId, "Abo Assistant", NotificationManager.IMPORTANCE_LOW);
            manager.createNotificationChannel(channel);
        }
        
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, channelId);
        } else {
            builder = new Notification.Builder(this);
        }
        
        Notification notification = builder
                .setContentTitle("Abo Assistant is running")
                .setContentText("MLBB Overlay is active.")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .build();
        startForeground(1, notification);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        isCapturing = false;
        if (tts != null) { tts.stop(); tts.shutdown(); }
        if (mediaProjection != null) mediaProjection.stop();
        if (floatingView != null) windowManager.removeView(floatingView);
    }
    }
