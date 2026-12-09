package com.muhammed.carlauncher;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Camera window on the side of the home screen. Tap: small / big / full screen.
 * It can only show a camera that Android itself can see; many MTCE units wire the reverse camera
 * straight to the MCU, and then this window stays black with a message.
 */
@SuppressWarnings("deprecation")
class CameraPanel extends FrameLayout implements TextureView.SurfaceTextureListener {
    private final float density;
    private final TextureView view;
    private final TextView message;
    private Camera camera;
    private int size = 0;
    private int id = 0;
    private boolean wanted = false;
    private boolean pinned = false;
    private long lastFrame = 0;
    private final TextView pinBtn;
    private Runnable pinListener;
    private Runnable noCameraAction;

    CameraPanel(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        setBackgroundColor(0xFF000000);
        setPadding(dp(2), dp(2), dp(2), dp(2));
        view = new TextureView(c);
        view.setSurfaceTextureListener(this);
        addView(view, new LayoutParams(-1, -1));
        message = new TextView(c);
        message.setTextColor(0xFFFFFFFF);
        message.setGravity(Gravity.CENTER);
        addView(message, new LayoutParams(-1, -1));
        TextView other = new TextView(c);
        other.setText("\uD83D\uDD01");
        other.setTextSize(22);
        other.setPadding(dp(8), dp(4), dp(8), dp(4));
        other.setOnClickListener(new OnClickListener() {
            public void onClick(View v) {
                close();
                id = (id + 1) % Math.max(1, Camera.getNumberOfCameras());
                open();
                android.widget.Toast.makeText(getContext(),
                        "\uD83D\uDCF7 " + (id + 1) + " / " + Camera.getNumberOfCameras(), 0).show();
            }
        });
        addView(other, new LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT));
        pinBtn = new TextView(c);
        pinBtn.setText("\uD83D\uDCCC");
        pinBtn.setTextSize(22);
        pinBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        pinBtn.setOnClickListener(new OnClickListener() {
            public void onClick(View v) {
                setPinned(!pinned);
                if (pinListener != null) pinListener.run();
                android.widget.Toast.makeText(getContext(), pinned
                        ? "\uD83D\uDCCC \u0627\u0644\u0643\u0627\u0645\u064A\u0631\u0627 \u0645\u062B\u0628\u062A\u0629 \u0648\u0631\u0627\u062D \u062A\u0638\u0644 \u0634\u063A\u0627\u0644\u0629"
                        : "\uD83D\uDCCC \u0627\u0646\u0641\u0643\u062A \u0627\u0644\u062A\u062B\u0628\u064A\u062A", 0).show();
            }
        });
        addView(pinBtn, new LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT));
        setOnClickListener(new OnClickListener() {
            public void onClick(View v) {
                resize((size + 1) % 3);
            }
        });
        setVisibility(GONE);
    }

    boolean pinned() {
        return pinned;
    }

    /** Pinned: the window stays on screen and a watchdog re-opens the camera whenever it drops or freezes. */
    void setPinned(boolean p) {
        pinned = p;
        pinBtn.setAlpha(p ? 1f : 0.45f);
        pinBtn.setBackgroundColor(p ? 0xAAE82127 : 0);
        removeCallbacks(watchdog);
        if (p) {
            wanted = true;
            setVisibility(VISIBLE);
            open();
            postDelayed(watchdog, 3000);
        }
    }

    /** What a tap on the "no camera" message does (opens the unit's own camera app). */
    void onNoCamera(Runnable r) {
        noCameraAction = r;
        message.setOnClickListener(new OnClickListener() {
            public void onClick(View v) {
                if (noCameraAction != null) noCameraAction.run();
            }
        });
    }

    void onPinChanged(Runnable r) {
        pinListener = r;
    }

    private final Runnable watchdog = new Runnable() {
        public void run() {
            if (!pinned) return;
            wanted = true;
            if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
            if (camera == null) {
                open();
            } else if (android.os.SystemClock.uptimeMillis() - lastFrame > 6000) {
                close(); // frozen picture: start again
                open();
            }
            postDelayed(this, 3000);
        }
    };

    LayoutParams params() {
        LayoutParams p = size == 2 ? new LayoutParams(-1, -1)
                : new LayoutParams(dp(size == 0 ? 260 : 600), dp(size == 0 ? 170 : 400), Gravity.BOTTOM | Gravity.RIGHT);
        if (size != 2) p.setMargins(0, 0, dp(10), dp(132));
        return p;
    }

    void resize(int s) {
        size = s;
        setLayoutParams(params());
    }

    int size() {
        return size;
    }

    void show(boolean on) {
        if (!on && pinned) return; // a pinned camera cannot be hidden by accident
        wanted = on;
        setVisibility(on ? VISIBLE : GONE);
        if (on) open();
        else close();
    }

    void resume() {
        if (wanted) open();
        if (pinned) {
            removeCallbacks(watchdog);
            postDelayed(watchdog, 3000);
        }
    }

    /** App goes to the background: free the camera for whoever is in front, the watchdog sleeps. */
    void pause() {
        removeCallbacks(watchdog);
        close();
    }

    private final Runnable retry = new Runnable() {
        public void run() {
            if (wanted && camera == null) open();
        }
    };

    /** Tries the chosen camera, then every other one, then the default; retries every 4 s while wanted. */
    void open() {
        if (camera != null || !view.isAvailable()) return;
        int n = Math.max(1, Camera.getNumberOfCameras());
        for (int k = 0; k < n + 1 && camera == null; k++) {
            try {
                Camera cam = k < n ? Camera.open((id + k) % n) : Camera.open();
                if (cam == null) continue;
                cam.setErrorCallback(new Camera.ErrorCallback() {
                    public void onError(int error, Camera c) {
                        close();
                        if (wanted) postDelayed(retry, 1000);
                    }
                });
                cam.setPreviewTexture(view.getSurfaceTexture());
                cam.startPreview();
                lastFrame = android.os.SystemClock.uptimeMillis();
                camera = cam;
                if (k < n) id = (id + k) % n;
            } catch (Exception e) {
                // try the next one
            }
        }
        if (camera != null) {
            message.setText("");
        } else {
            message.setText("\uD83D\uDCF7 \u274C\n\u0627\u0644\u0634\u0627\u0634\u0629 \u0645\u0627 \u0628\u062A\u0639\u0637\u064A \u0627\u0644\u0643\u0627\u0645\u064A\u0631\u0627 \u0644\u0644\u062A\u0637\u0628\u064A\u0642 (\u0628\u062A\u0634\u062A\u063A\u0644 \u0628\u0633 \u0645\u0639 \u0627\u0644\u0631\u064A\u0641\u0631\u0633). \uD83D\uDCCC \u062B\u0628\u0651\u062A\u0647\u0627 \u0644\u062A\u0638\u0644 \u062A\u062D\u0627\u0648\u0644");
            removeCallbacks(retry);
            postDelayed(retry, pinned ? 2000 : 4000);
        }
    }

    void close() {
        removeCallbacks(retry);
        if (camera == null) return;
        try {
            camera.stopPreview();
            camera.release();
        } catch (RuntimeException ignored) {
        }
        camera = null;
    }

    public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) {
        if (wanted) open();
    }

    public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {
    }

    public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
        close();
        return true;
    }

    public void onSurfaceTextureUpdated(SurfaceTexture s) {
        lastFrame = android.os.SystemClock.uptimeMillis();
    }

    private int dp(int v) {
        return (int) (v * density + 0.5f);
    }
}
