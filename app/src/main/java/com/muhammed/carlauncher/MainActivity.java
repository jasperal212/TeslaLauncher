package com.muhammed.carlauncher;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.WallpaperManager;
import android.app.admin.DevicePolicyManager;
import android.bluetooth.BluetoothAdapter;
import android.content.ComponentName;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.InsetDrawable;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Environment;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.HashMap;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Tesla-style home screen for a 1024x600 Android head unit.
 * Left: speed + car (doors, lights, windows). Centre: map + media keys. Right: event log.
 * Bottom: shortcuts. Car data comes from GPS, an optional Bluetooth OBD-II adapter,
 * manual buttons, and an optional broadcast (see README) for CAN-bus apps.
 */
public class MainActivity extends Activity implements LocationListener {

    public static final String ACTION_CAR_EVENT = "com.muhammed.carlauncher.CAR_EVENT";

    private static final int BG = 0xFF0B0B0D;
    private static final int PANEL = 0xFF18181B;
    private static final int PANEL_PRESSED = 0xFF2A2A30;
    private static final int TEXT = 0xFFF4F4F5;
    private static final int MUTED = 0xFF8E8E93;
    private static final int ACCENT = 0xFF3E6AE1;
    private static final int AMBER = 0xFFFFB020;
    private static final int RED = 0xFFFF5A5F;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int REQ_LOCATION = 1;
    private static final int REQ_PHOTO = 2;
    private static final int REQ_CAMERA = 3;
    private static final String[] CP_KEYS = {"carplay", "zlink", "carlink", "carbit", "autokit", "autobox",
            "easyconn", "android auto", "zjinnova", "carlinkit"};

    private static class AppItem {
        String label;
        String pkg;
        Drawable icon;
        Intent intent;
    }

    private final List<AppItem> apps = new ArrayList<AppItem>();
    private final Handler handler = new Handler();
    private final SimpleDateFormat fmtTime = new SimpleDateFormat("h:mm a", Locale.getDefault());
    private final SimpleDateFormat fmtLong = new SimpleDateFormat("d/M h:mm a", Locale.getDefault());

    private BaseAdapter appAdapter;
    private FrameLayout root;
    private FrameLayout drawer;
    private TextView speedView;
    private LinearLayout speedBlock;
    private TextView obdView, litresView;
    private TextView refuelView;
    private TextView odoView;
    private TextView banner;
    private LinearLayout eventsBox;
    private CarView car;
    private RoadMap map;
    private LinearLayout pinBar, guideBar;
    private TextView guideText;
    private long lastReroute = 0;
    private TextView pinLabel;
    private double[] pinAt;
    private LocationManager locationManager;
    private SharedPreferences prefs;
    private EventStore store;
    private ObdClient obd;
    private ObdClient.Callback obdCallback;
    private Curtain curtain;
    private ControlPanel controls;
    private MediaHub media;
    private SpeedLimit speedLimit;
    private TextView limitView, rangeView, nowView, playBtn;
    private TextView gearView;
    private View dimView;
    private CameraPanel camera;
    private Welcome welcome;
    private long screenOffAt = 0;
    private EditText searchBox;
    private double[] destination;
    private String destName = "";
    private int panelColor = PANEL;
    private int bgColor = BG;
    private Drawable bgDrawable;
    private int autoLimit = 0;
    private boolean autoEstimated = false;
    private GradientDrawable limitSign;
    private long lastSpeedAlert = 0;
    private float totalM = 0f;
    private boolean refuelPending = false;
    private int fillFrom = 0, fillMax = 0;
    private boolean adapterSeen = false;
    private boolean usbFirst = true;
    private float gy;
    private boolean gTop;
    private float density;
    private boolean askedLocationPermission = false;

    // live state
    private int kmh = 0;
    private long lastGpsTime = 0;
    private Location lastLoc = null;
    private float tripMeters = 0f;
    private float savedTripMeters = 0f;

    // alert state (so we do not repeat the same alert every second)
    private boolean prevMil = false;
    private boolean overheatAlerted = false;
    private boolean lowVoltAlerted = false;
    private boolean lowFuelAlerted = false;
    private int prevFuel = -1;
    private String obdLine = "";

    private final Runnable hideBanner = new Runnable() {
        public void run() {
            banner.setVisibility(View.GONE);
        }
    };

    private final BroadcastReceiver carEventReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            handleCarEvent(intent.getStringExtra("type"), intent.getBooleanExtra("state", true));
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        density = getResources().getDisplayMetrics().density;
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        prefs = getSharedPreferences("car", MODE_PRIVATE);
        store = new EventStore(prefs);
        tripMeters = prefs.getFloat("trip_m", 0f);
        savedTripMeters = tripMeters;
        totalM = prefs.getFloat("total_m", 0f);

        Unit.connectBluetooth(this);
        media = new MediaHub(this);
        speedLimit = new SpeedLimit(new SpeedLimit.Listener() {
            public void onLimit(final int kmh) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        autoLimit = kmh;
                        autoEstimated = false;
                        updateLimitView();
                    }
                });
            }
        });

        loadBackground();
        root = new FrameLayout(this);
        root.setBackgroundColor(bgColor);
        if (bgDrawable != null) root.setBackground(bgDrawable);
        root.addView(buildHome(), new FrameLayout.LayoutParams(MATCH, MATCH));

        View pill = new View(this);
        pill.setBackground(new InsetDrawable(rounded(0x88FFFFFF), 0, dp(12), 0, dp(12)));
        pill.setClickable(true);
        pill.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                curtain.open();
            }
        });
        root.addView(pill, new FrameLayout.LayoutParams(dp(110), dp(30), Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        banner = new TextView(this);
        banner.setTextColor(0xFFFFFFFF);
        banner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding(dp(16), dp(12), dp(16), dp(12));
        banner.setVisibility(View.GONE);
        root.addView(banner, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP));

        handler.postDelayed(new Runnable() {
            public void run() {
                killBackground();
                handler.postDelayed(this, 180000);
            }
        }, 20000);
        camera = new CameraPanel(this);
        camera.onNoCamera(new Runnable() {
            public void run() {
                openStockCamera();
            }
        });
        camera.onPinChanged(new Runnable() {
            public void run() {
                prefs.edit().putBoolean("camera_pin", camera.pinned()).putBoolean("camera", true).apply();
            }
        });
        camera.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                if (camera.pinned()) {
                    toast("\uD83D\uDCCC \u0627\u0644\u0643\u0627\u0645\u064A\u0631\u0627 \u0645\u062B\u0628\u062A\u0629 - \u0627\u0636\u063A\u0637 \u0627\u0644\u062F\u0628\u0648\u0633 \u0644\u0641\u0643\u0647\u0627");
                    return true;
                }
                showCamera(false);
                return true;
            }
        });
        root.addView(camera, camera.params());

        drawer = buildDrawer();
        drawer.setVisibility(View.GONE);
        root.addView(drawer, new FrameLayout.LayoutParams(MATCH, MATCH));

        controls = new ControlPanel(this);
        controls.setVisibility(View.GONE);
        root.addView(controls, new FrameLayout.LayoutParams(MATCH, MATCH));

        curtain = new Curtain(this);
        root.addView(curtain, new FrameLayout.LayoutParams(MATCH, MATCH));

        welcome = new Welcome(this);
        root.addView(welcome, new FrameLayout.LayoutParams(MATCH, MATCH));

        dimView = new View(this);
        dimView.setBackgroundColor(0xFF000000);
        dimView.setAlpha(0f);
        root.addView(dimView, new FrameLayout.LayoutParams(MATCH, MATCH));

        setContentView(root);

        if (savedInstanceState == null) welcome.play();
        // First start (or something important still off): show the setup list after the welcome.
        handler.postDelayed(new Runnable() {
            public void run() {
                if (!prefs.getBoolean("setup_done", false) || setupMissing() > 0) showSetup();
            }
        }, 7000);
        if (prefs.getBoolean("camera", true)) showCamera(true);
        if (prefs.getBoolean("camera_pin", false)) camera.setPinned(true);
        IntentFilter power = new IntentFilter();
        power.addAction(Intent.ACTION_SCREEN_OFF);
        power.addAction(Intent.ACTION_SCREEN_ON);
        power.addAction("com.microntek.acc");
        registerReceiver(powerReceiver, power);
        lockHome();

        if (isKeepOn()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (prefs.contains("brightness")) setBrightness(prefs.getInt("brightness", 100), false);

        IntentFilter f = new IntentFilter(ACTION_CAR_EVENT);
        registerReceiver(carEventReceiver, f);
        IntentFilter bt = new IntentFilter();
        bt.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        bt.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        registerReceiver(btReceiver, bt);
        refreshEvents();
        refreshStatusTexts();
        updateLimitView();

        obdCallback = new ObdClient.Callback() {
            public void onStatus(final String text) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        obdLine = text;
                        obdView.setText(text);
                    }
                });
            }

            public void onData(final int rpm, final int speed, final int coolant, final int fuel,
                               final float volts, final boolean mil, final int dtc) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        onObdData(rpm, speed, coolant, fuel, volts, mil, dtc);
                    }
                });
            }

            public void onCodes(final String codes) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        onFaultCodes(codes);
                    }
                });
            }
        };
        obd = new ObdClient(obdCallback, prefs.getString("obd_address", ""));
        obd.start();

        handler.postDelayed(mediaTick, 1500);
        handler.postDelayed(mapTick, 8000);
        handler.postDelayed(usbTick, 2500);
        handler.postDelayed(boostTick, 60000);
    }

    /** Plays the welcome again when the unit wakes up after the car was off. */
    private final BroadcastReceiver powerReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String a = intent.getAction();
            String state = intent.getStringExtra("state");
            if (Intent.ACTION_SCREEN_OFF.equals(a) || "accoff".equals(state)) {
                if (screenOffAt == 0) screenOffAt = System.currentTimeMillis();
            } else if (screenOffAt != 0 && (Intent.ACTION_SCREEN_ON.equals(a) || "accon".equals(state))) {
                if (System.currentTimeMillis() - screenOffAt > 30000) welcome.play();
                screenOffAt = 0;
            }
        }
    };

    private final Runnable mediaTick = new Runnable() {
        public void run() {
            media.poll();
            nowView.setText(media.line());
            playBtn.setText(media.playing() ? "\u23F8" : "\u25B6");
            if (curtain != null && curtain.isOpen()) curtain.refresh();
            handler.postDelayed(this, 2000);
        }
    };

    private final Runnable usbTick = new Runnable() {
        public void run() {
            checkUsb();
            handler.postDelayed(this, 3000);
        }
    };

    private final Runnable boostTick = new Runnable() {
        public void run() {
            long free = Booster.freeMb(MainActivity.this);
            long total = Booster.totalMb(MainActivity.this);
            if (total > 0 && free * 100 / total < 18) boost();
            handler.postDelayed(this, 90000);
        }
    };

    private final BroadcastReceiver btReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            BluetoothDevice d = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            String n = "Bluetooth device";
            try {
                if (d != null && d.getName() != null) n = d.getName();
            } catch (SecurityException ignored) {
            }
            boolean on = BluetoothDevice.ACTION_ACL_CONNECTED.equals(intent.getAction());
            post(n + (on ? " connected" : " disconnected"), 0);
        }
    };


    // ================================================================ UI

    private View buildHome() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(8);
        page.setPadding(pad, pad, pad, pad);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        page.addView(top, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        top.addView(buildLeftPanel(), cardLp(3f));
        top.addView(buildCentre(), cardLp(5f));
        top.addView(buildRightPanel(), cardLp(2.6f));

        page.addView(buildBottomBar(), new LinearLayout.LayoutParams(MATCH, dp(60)));
        return page;
    }

    private View buildLeftPanel() {
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setBackground(rounded(panelColor));
        left.setPadding(dp(14), dp(8), dp(14), dp(8));

        LinearLayout clockRow = new LinearLayout(this);
        clockRow.setOrientation(LinearLayout.HORIZONTAL);
        clockRow.setGravity(Gravity.CENTER_VERTICAL);
        left.addView(clockRow, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextClock clock = new TextClock(this);
        clock.setFormat24Hour("h:mm a");
        clock.setFormat12Hour("h:mm a");
        clock.setTextColor(TEXT);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clockRow.addView(clock);

        TextClock date = new TextClock(this);
        date.setFormat24Hour("  EEE d MMM");
        date.setFormat12Hour("  EEE d MMM");
        date.setTextColor(MUTED);
        date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        clockRow.addView(date);

        LinearLayout speedRow = new LinearLayout(this);
        speedRow.setOrientation(LinearLayout.HORIZONTAL);
        speedRow.setGravity(Gravity.BOTTOM);
        left.addView(speedRow, new LinearLayout.LayoutParams(MATCH, WRAP));

        speedBlock = new LinearLayout(this);
        speedBlock.setOrientation(LinearLayout.HORIZONTAL);
        speedBlock.setGravity(Gravity.BOTTOM);
        speedRow.addView(speedBlock, new LinearLayout.LayoutParams(0, WRAP, 1f));
        speedBlock.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (r - l != or - ol) fitSpeed();
            }
        });

        speedView = new TextView(this);
        speedView.setText("--");
        speedView.setTextColor(TEXT);
        speedView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 56);
        speedView.setSingleLine(true);
        speedView.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        speedBlock.addView(speedView);

        LinearLayout unitCol = new LinearLayout(this);
        unitCol.setOrientation(LinearLayout.VERTICAL);
        unitCol.setPadding(dp(4), 0, 0, dp(8));
        TextView unit = new TextView(this);
        unit.setText("km/h");
        unit.setTextColor(ACCENT);
        unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        unit.setSingleLine(true);
        unitCol.addView(unit);
        gearView = new TextView(this);
        gearView.setTextColor(ACCENT);
        gearView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        gearView.setTypeface(Typeface.DEFAULT_BOLD);
        gearView.setSingleLine(true);
        unitCol.addView(gearView);
        speedBlock.addView(unitCol);

        limitView = new TextView(this);
        limitView.setTextColor(0xFF111111);
        limitView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        limitView.setTypeface(Typeface.DEFAULT_BOLD);
        limitView.setGravity(Gravity.CENTER);
        limitView.setSingleLine(true);
        GradientDrawable sign = new GradientDrawable();
        sign.setShape(GradientDrawable.OVAL);
        sign.setColor(0xFFFFFFFF);
        sign.setStroke(dp(4), 0xFFE5262B);
        limitView.setBackground(sign);
        limitSign = sign;
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(44), dp(44));
        slp.setMargins(dp(6), 0, 0, dp(8));
        speedRow.addView(limitView, slp);

        car = new CarView(this);
        FrameLayout carBox = new FrameLayout(this);
        carBox.addView(car, new FrameLayout.LayoutParams(MATCH, MATCH));
        carBox.addView(button("\u2139\uFE0F", new View.OnClickListener() {
            public void onClick(View v) {
                showDetails();
            }
        }), new FrameLayout.LayoutParams(dp(48), dp(42), Gravity.TOP | Gravity.END));
        left.addView(carBox, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        obdView = smallText("\uD83D\uDD0C \u2026");
        LinearLayout obdRow = new LinearLayout(this);
        obdRow.setGravity(Gravity.CENTER_VERTICAL);
        obdRow.addView(obdView, new LinearLayout.LayoutParams(0, WRAP, 1f));
        TextView obdAll = button("\uD83D\uDD14", new View.OnClickListener() {
            public void onClick(View v) {
                showObdAll(); // everything OBD gives: readings, faults and notifications
            }
        });
        obdAll.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        obdRow.addView(obdAll, new LinearLayout.LayoutParams(dp(38), dp(30)));
        left.addView(obdRow);
        litresView = smallText("");
        left.addView(litresView);
        refuelView = smallText("");
        left.addView(refuelView);
        rangeView = smallText("");
        left.addView(rangeView);
        odoView = smallText("");
        odoView.setClickable(true);
        odoView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                askOdometer();
            }
        });
        left.addView(odoView);
        return left;
    }

    private View buildCentre() {
        LinearLayout centre = new LinearLayout(this);
        centre.setOrientation(LinearLayout.VERTICAL);
        centre.setBackground(rounded(panelColor));

        FrameLayout mapFrame = new FrameLayout(this);
        centre.addView(mapFrame, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        map = new RoadMap(this);
        applyMapFilter();
        mapFrame.addView(map, new FrameLayout.LayoutParams(MATCH, MATCH));
        map.setListener(new RoadMap.Listener() {
            public void onPin(double lat, double lon) {
                showPin(lat, lon);
            }

            public void onPlace(int index) {
                placeMenu(index);
            }
        });
        syncPlaces();

        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchBox = new EditText(this);
        searchBox.setHint("\uD83D\uDD0D");
        searchBox.setHintTextColor(MUTED);
        searchBox.setTextColor(TEXT);
        searchBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        searchBox.setSingleLine(true);
        searchBox.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchBox.setPadding(dp(14), dp(6), dp(14), dp(6));
        searchBox.setBackground(rounded(0xDD18181B));
        searchBox.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                search(searchBox.getText().toString());
                return true;
            }
        });
        searchRow.addView(searchBox, new LinearLayout.LayoutParams(dp(260), dp(40)));
        searchRow.addView(mapChip("\uD83D\uDD0D", new View.OnClickListener() {
            public void onClick(View v) {
                search(searchBox.getText().toString());
            }
        }));
        searchRow.addView(mapChip("\u27A4", new View.OnClickListener() {
            public void onClick(View v) {
                navigate();
            }
        }));
        searchRow.addView(mapChip("\uD83D\uDCCD", new View.OnClickListener() {
            public void onClick(View v) {
                map.followMe();
            }
        }));
        searchRow.addView(mapChip("\uD83D\uDCCC", new View.OnClickListener() {
            public void onClick(View v) {
                placesList();
            }
        }));
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.START);
        nlp.setMargins(dp(10), dp(34), 0, 0);
        mapFrame.addView(searchRow, nlp);

        LinearLayout zoomBox = new LinearLayout(this);
        zoomBox.setOrientation(LinearLayout.VERTICAL);
        zoomBox.addView(mapChip("\u2795", new View.OnClickListener() {
            public void onClick(View v) {
                map.zoomBy(1);
            }
        }));
        zoomBox.addView(mapChip("\u2796", new View.OnClickListener() {
            public void onClick(View v) {
                map.zoomBy(-1);
            }
        }));
        FrameLayout.LayoutParams zlp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM | Gravity.START);
        zlp.setMargins(dp(4), 0, 0, dp(10));
        mapFrame.addView(zoomBox, zlp);

        // appears after a long press on the map: save the area, go there, or close
        pinBar = new LinearLayout(this);
        pinBar.setOrientation(LinearLayout.HORIZONTAL);
        pinBar.setGravity(Gravity.CENTER_VERTICAL);
        pinBar.setPadding(dp(12), 0, dp(6), 0);
        pinBar.setBackground(rounded(0xEE18181B));
        pinLabel = new TextView(this);
        pinLabel.setTextColor(TEXT);
        pinLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        pinBar.addView(pinLabel, new LinearLayout.LayoutParams(WRAP, WRAP));
        pinBar.addView(mapChip("\uD83D\uDCBE \u062D\u0641\u0638 \u0627\u0644\u0645\u0646\u0637\u0642\u0629", new View.OnClickListener() {
            public void onClick(View v) {
                if (pinAt != null) savePlace(pinAt[0], pinAt[1]);
            }
        }));
        pinBar.addView(mapChip("\u27A4", new View.OnClickListener() {
            public void onClick(View v) {
                if (pinAt == null) return;
                setDestination(pinAt[0], pinAt[1], "\uD83D\uDCCD");
                hidePin();
                navigate();
            }
        }));
        pinBar.addView(mapChip("\u2716", new View.OnClickListener() {
            public void onClick(View v) {
                hidePin();
            }
        }));
        pinBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(WRAP, dp(44), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        plp.setMargins(0, 0, 0, dp(10));
        mapFrame.addView(pinBar, plp);

        // next turn while a route is active
        guideBar = new LinearLayout(this);
        guideBar.setOrientation(LinearLayout.HORIZONTAL);
        guideBar.setGravity(Gravity.CENTER_VERTICAL);
        guideBar.setPadding(dp(12), 0, dp(6), 0);
        guideBar.setBackground(rounded(0xEE1F4FA8));
        guideText = new TextView(this);
        guideText.setTextColor(0xFFFFFFFF);
        guideText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        guideText.setTypeface(Typeface.DEFAULT_BOLD);
        guideBar.addView(guideText, new LinearLayout.LayoutParams(WRAP, WRAP));
        guideBar.addView(mapChip("\u26D4", new View.OnClickListener() {
            public void onClick(View v) {
                map.clearRoute();
                guideBar.setVisibility(View.GONE);
            }
        }));
        guideBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(WRAP, dp(46), Gravity.TOP | Gravity.START);
        glp.setMargins(dp(10), dp(82), dp(10), 0);
        mapFrame.addView(guideBar, glp);

        LinearLayout mediaRow = new LinearLayout(this);
        mediaRow.setOrientation(LinearLayout.HORIZONTAL);
        mediaRow.setGravity(Gravity.CENTER_VERTICAL);
        mediaRow.setPadding(dp(4), dp(2), dp(4), dp(2));
        centre.addView(mediaRow, new LinearLayout.LayoutParams(MATCH, dp(56)));
        nowView = new TextView(this);
        nowView.setTextColor(TEXT);
        nowView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        nowView.setMaxLines(2);
        nowView.setPadding(dp(12), 0, dp(8), 0);
        nowView.setGravity(Gravity.CENTER_VERTICAL);
        nowView.setClickable(true);
        nowView.setText(media.line());
        nowView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (media.hasAccess()) openMusic();
                else askMediaAccess();
            }
        });
        mediaRow.addView(nowView, new LinearLayout.LayoutParams(0, MATCH, 2.4f));
        mediaRow.addView(button("\u23EE", new View.OnClickListener() {
            public void onClick(View v) {
                media.previous();
            }
        }), btnLp());
        playBtn = button("\u25B6", new View.OnClickListener() {
            public void onClick(View v) {
                media.playPause();
            }
        });
        mediaRow.addView(playBtn, btnLp());
        mediaRow.addView(button("\u23ED", new View.OnClickListener() {
            public void onClick(View v) {
                media.next();
            }
        }), btnLp());
        return centre;
    }

    private View buildRightPanel() {
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setBackground(rounded(panelColor));
        right.setPadding(dp(10), dp(8), dp(10), dp(8));

        TextView title = new TextView(this);
        title.setText("\uD83D\uDD14");
        title.setTextColor(TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setPadding(dp(4), 0, 0, dp(6));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(title, new LinearLayout.LayoutParams(0, WRAP, 1f));
        head.addView(button("\uD83D\uDDD1", new View.OnClickListener() {
            public void onClick(View v) {
                clearEvents();
            }
        }), new LinearLayout.LayoutParams(dp(52), dp(40)));
        head.addView(button("\uD83D\uDCDC", new View.OnClickListener() {
            public void onClick(View v) {
                showHistory(0);
            }
        }), new LinearLayout.LayoutParams(dp(52), dp(40)));
        right.addView(head);

        ScrollView sv = new ScrollView(this);
        eventsBox = new LinearLayout(this);
        eventsBox.setOrientation(LinearLayout.VERTICAL);
        sv.addView(eventsBox, new ViewGroup.LayoutParams(MATCH, WRAP));
        right.addView(sv, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        right.addView(buttons, new LinearLayout.LayoutParams(MATCH, dp(50)));
        buttons.addView(button("\u26FD", new View.OnClickListener() {
            public void onClick(View v) {
                markRefuel("");
            }
        }), btnLp());
        buttons.addView(button("\uD83D\uDEE2", new View.OnClickListener() {
            public void onClick(View v) {
                markOilChange();
            }
        }), btnLp());
        buttons.addView(button("\uD83D\uDD27", new View.OnClickListener() {
            public void onClick(View v) {
                markRepair();
            }
        }), btnLp());
        return right;
    }

    private View buildBottomBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        addIcon(bar, "\uD83D\uDD32", "Apps", new Runnable() { public void run() { openDrawer(); } });
        addIcon(bar, "\uD83D\uDCF1", "CarPlay", new Runnable() { public void run() { openCarPlay(false); } });
        addIcon(bar, "\uD83D\uDCDE", "Phone", new Runnable() { public void run() {
            safeStart(new Intent(Intent.ACTION_DIAL), "No phone app found"); } });
        addIcon(bar, "\uD83C\uDFB5", "Bluetooth music", new Runnable() { public void run() { openMusic(); } });
        addIcon(bar, "\uD83D\uDCF7", "Camera", new Runnable() { public void run() {
            if (camera.pinned()) {
                toast("\uD83D\uDCCC \u0627\u0644\u0643\u0627\u0645\u064A\u0631\u0627 \u0645\u062B\u0628\u062A\u0629 - \u0627\u0636\u063A\u0637 \u0627\u0644\u062F\u0628\u0648\u0633 \u0639\u0644\u0649 \u0634\u0627\u0634\u062A\u0647\u0627 \u0644\u0641\u0643\u0647\u0627");
                return;
            }
            if (android.hardware.Camera.getNumberOfCameras() == 0) { // the unit wires the camera to its own app
                openStockCamera();
                return;
            }
            showCamera(!prefs.getBoolean("camera", true)); } });
        addIcon(bar, "\uD83D\uDD27", "OBD adapter", new Runnable() { public void run() { chooseObd(); } });
        addIcon(bar, "\u2699", "Control centre", new Runnable() { public void run() { openControls(); } });
        addIcon(bar, "\uD83D\uDD09", "Volume down", new Runnable() { public void run() { volume(false); } });
        addIcon(bar, "\uD83D\uDD0A", "Volume up", new Runnable() { public void run() { volume(true); } });
        addIcon(bar, "\uD83D\uDD05", "Dimmer", new Runnable() { public void run() { brightnessStep(false); } });
        addIcon(bar, "\uD83D\uDD06", "Brighter", new Runnable() { public void run() { brightnessStep(true); } });
        return bar;
    }

    /** Icon-only button; a long press shows its name. */
    private void addIcon(LinearLayout bar, String icon, final String name, final Runnable action) {
        TextView b = button(icon, new View.OnClickListener() {
            public void onClick(View v) {
                action.run();
            }
        });
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        b.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                toast(name);
                return true;
            }
        });
        bar.addView(b, btnLp());
    }

    private TextView mapChip(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(TEXT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setBackground(rounded(0xDD18181B));
        t.setClickable(true);
        t.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(WRAP, dp(40));
        p.setMargins(dp(6), 0, 0, 0);
        t.setLayoutParams(p);
        return t;
    }

    private FrameLayout buildDrawer() {
        FrameLayout layer = new FrameLayout(this);
        layer.setBackgroundColor(BG);
        layer.setClickable(true);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(16), dp(10), dp(16), dp(10));
        layer.addView(column, new FrameLayout.LayoutParams(MATCH, MATCH));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        column.addView(header, new LinearLayout.LayoutParams(MATCH, dp(56)));

        TextView title = new TextView(this);
        title.setText("\uD83D\uDD32");
        title.setTextColor(TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(title, new LinearLayout.LayoutParams(0, MATCH, 1f));

        TextView close = new TextView(this);
        close.setText("\u2716");
        close.setTextColor(TEXT);
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(24), 0, dp(24), 0);
        close.setBackground(panelBg());
        close.setClickable(true);
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                closeDrawer();
            }
        });
        header.addView(close, new LinearLayout.LayoutParams(WRAP, MATCH));

        GridView grid = new GridView(this);
        grid.setNumColumns(6);
        grid.setVerticalSpacing(dp(6));
        grid.setHorizontalSpacing(dp(6));
        grid.setSelector(new GradientDrawable());
        appAdapter = new BaseAdapter() {
            public int getCount() {
                return apps.size();
            }

            public Object getItem(int position) {
                return apps.get(position);
            }

            public long getItemId(int position) {
                return position;
            }

            public View getView(int position, View convertView, ViewGroup parent) {
                AppItem a = apps.get(position);
                LinearLayout cell = new LinearLayout(MainActivity.this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                cell.setPadding(dp(4), dp(10), dp(4), dp(10));
                cell.setBackground(panelBg());

                ImageView iv = new ImageView(MainActivity.this);
                iv.setImageDrawable(a.icon);
                cell.addView(iv, new LinearLayout.LayoutParams(dp(52), dp(52)));

                TextView tv = new TextView(MainActivity.this);
                tv.setText(a.label);
                tv.setTextColor(TEXT);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setGravity(Gravity.CENTER);
                cell.addView(tv, new LinearLayout.LayoutParams(MATCH, WRAP));
                return cell;
            }
        };
        grid.setAdapter(appAdapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                closeDrawer();
                safeStart(apps.get(position).intent, "Cannot open this app");
            }
        });
        column.addView(grid, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        return layer;
    }

    // ---- small view helpers

    private TextView smallText(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(MUTED);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(0, dp(2), 0, dp(2));
        return t;
    }

    private TextView button(String label, View.OnClickListener l) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(TEXT);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setBackground(panelBg());
        b.setClickable(true);
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout.LayoutParams btnLp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, MATCH, 1f);
        int m = dp(3);
        p.setMargins(m, m, m, m);
        return p;
    }

    private LinearLayout.LayoutParams cardLp(float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, MATCH, weight);
        int m = dp(4);
        p.setMargins(m, m, m, m);
        return p;
    }

    private Drawable panelBg() {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, rounded(PANEL_PRESSED));
        s.addState(new int[]{}, rounded(0xFF202024));
        return s;
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(18));
        return g;
    }

    private int dp(int v) {
        return (int) (v * density + 0.5f);
    }

    // ================================================================ events / alerts

    /** Adds an event to the log, refreshes the list, and shows a banner (and beep) for warnings. */
    private void post(String text, int severity) {
        store.add(severity, text);
        refreshEvents();
        if (severity >= 1) showBanner(text, severity);
    }

    private void showBanner(String text, int severity) {
        banner.setText(text);
        banner.setBackgroundColor(severity >= 2 ? 0xEED62F35 : 0xEEC98A00);
        banner.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideBanner);
        handler.postDelayed(hideBanner, 6000);
        if (severity >= 2) {
            try {
                final ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_MUSIC, 80);
                tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 400);
                handler.postDelayed(new Runnable() {
                    public void run() {
                        tg.release();
                    }
                }, 800);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private void refreshEvents() {
        eventsBox.removeAllViews();
        List<EventStore.Event> list = store.recent(9);
        if (list.isEmpty()) {
            TextView none = smallText("\u2014");
            eventsBox.addView(none);
            return;
        }
        long now = System.currentTimeMillis();
        for (EventStore.Event e : list) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(3), 0, dp(3));

            TextView t = new TextView(this);
            Date d = new Date(e.time);
            t.setText(now - e.time < 12L * 3600L * 1000L ? fmtTime.format(d) : fmtLong.format(d));
            t.setTextColor(MUTED);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            row.addView(t, new LinearLayout.LayoutParams(dp(62), WRAP));

            TextView x = new TextView(this);
            x.setText(e.text);
            x.setTextColor(e.severity >= 2 ? RED : (e.severity == 1 ? AMBER : TEXT));
            x.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            x.setMaxLines(3);
            row.addView(x, new LinearLayout.LayoutParams(0, WRAP, 1f));
            eventsBox.addView(row);
        }
    }

    /** Called when a CAN-bus app / Tasker / adb sends the CAR_EVENT broadcast. */
    private void handleCarEvent(String type, boolean state) {
        if (type == null) return;
        String text = car.set(type, state);
        if (text == null) return;
        if (type.startsWith("signal")) {
            if (prefs.getBoolean("camera", true) && !camera.pinned()) camera.resize(state ? 1 : 0);
            tick();
            return; // blinking is shown on the car only, not in the log
        }
        boolean opening = type.startsWith("door") || type.equals("hood") || type.equals("trunk");
        if (opening && state && kmh >= 5) {
            post(text + " \u26A0 والسيارة ماشية", 2);
        } else if (opening && state) {
            post(text, 1);
        } else if (type.equals("seatbelt")) {
            post(text, state ? (kmh >= 10 ? 2 : 1) : 0);
        } else if (type.equals("handbrake") && state && kmh >= 15) {
            post("\uD83C\uDD7F فرامل اليد مشدودة والسيارة ماشية", 2);
        } else if (type.equals("fuelcap")) {
            post(text, state ? 1 : 0);
        } else {
            post(text, 0);
        }
    }

    private void tick() {
        try {
            final ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_MUSIC, 25);
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 40);
            handler.postDelayed(new Runnable() {
                public void run() {
                    tg.release();
                }
            }, 200);
        } catch (RuntimeException ignored) {
        }
    }

    private void onFaultCodes(String codes) {
        String[] list = codes.split(",");
        for (int i = 0; i < list.length && i < 4; i++) {
            String c = list[i].trim();
            post(c + ": " + DtcInfo.describe(c), 2);
        }
    }

    // ================================================================ OBD data

    private void onObdData(int rpm, int speed, int coolant, int fuel, float volts, boolean mil, int dtc) {
        StringBuilder sb = new StringBuilder();
        if (coolant > -1) sb.append("\uD83C\uDF21").append(coolant).append("°  ");
        if (volts > 0) sb.append("\uD83D\uDD0B").append(String.format(Locale.US, "%.1fV  ", volts));
        if (fuel > -1) sb.append("\u26FD").append(fuel).append("%  ");
        else sb.append("\u26FD\u2014  ");
        if (rpm > -1) sb.append("\u23F1").append(rpm);
        // OBD has no gear value on this car: estimate it from engine speed against road speed
        int gear = Obd.gear(rpm, speed);
        gearView.setText(gear > 0 ? "D" + gear + "~" : "");
        obdView.setText(sb.toString());

        // use the car's own speed if the GPS has no fix
        if (speed > -1 && System.currentTimeMillis() - lastGpsTime > 5000) setSpeed(speed);

        if (coolant >= 105 && !overheatAlerted) {
            overheatAlerted = true;
            post("\uD83C\uDF21 حرارة المحرك عالية " + coolant + "°", 2);
        } else if (coolant > -1 && coolant < 100) {
            overheatAlerted = false;
        }

        if (volts > 0 && rpm > 500 && volts < 12.0f && !lowVoltAlerted) {
            lowVoltAlerted = true;
            post(String.format(Locale.US, "\uD83D\uDD0B فولت واطي %.1f V", volts), 1);
        } else if (volts > 12.6f) {
            lowVoltAlerted = false;
        }

        if (mil && !prevMil) {
            post("\u26A0 لمبة المحرك (" + dtc + ")", 2);
        } else if (!mil && prevMil) {
            post("\u2705 لمبة المحرك طفت", 0);
        }
        prevMil = mil;

        if (fuel > -1) {
            if (refuelPending) {
                if (fuel > fillMax) fillMax = fuel;
            } else {
                if (prevFuel > -1 && fuel - prevFuel >= 8 && kmh < 3) {
                    refuelPending = true;
                    fillFrom = prevFuel;
                    fillMax = fuel;
                    post("Fuel filling detected (" + fillFrom + "% to " + fuel + "%)", 0);
                    handler.postDelayed(finishRefuel, 90000);
                }
                prevFuel = fuel;
            }
            if (fuel <= 12 && !lowFuelAlerted) {
                lowFuelAlerted = true;
                float cons = prefs.getFloat("l100", 0f);
                String extra = cons > 0
                        ? String.format(Locale.US, " (about %.0f km left)", fuel * tankL() / 100f / cons * 100f) : "";
                post("Low fuel: " + fuel + "%" + extra, 1);
            } else if (fuel > 20) {
                lowFuelAlerted = false;
            }
            refreshStatusTexts();
        }
    }

    private final Runnable finishRefuel = new Runnable() {
        public void run() {
            refuelPending = false;
            float litres = (fillMax - fillFrom) * tankL() / 100f;
            markRefuel(String.format(Locale.US, "+%.0f L (%d%% to %d%%)", litres, fillFrom, fillMax), litres);
            prevFuel = fillMax;
        }
    };

    private float tankL() {
        return prefs.getFloat("tank_l", 65f);
    }

    boolean obdRunning() {
        return obd != null && obd.isRunning();
    }

    void toggleObd() {
        if (obd.isRunning()) {
            obd.stop();
            obdView.setText("OBD: off");
            toast("OBD stopped");
        } else {
            obd = new ObdClient(obdCallback, prefs.getString("obd_address", ""));
            obd.start();
            obdView.setText("OBD: starting...");
        }
    }

    // ================================================================ refuel / oil / odometer

    private void markRefuel(String note) {
        markRefuel(note, 0f);
    }

    private void markRefuel(String note, float litres) {
        SharedPreferences.Editor ed = prefs.edit();
        long prev = prefs.getLong("last_refuel", 0L);
        float sinceKm = (totalM - prefs.getFloat("refuel_total_m", totalM)) / 1000f;
        if (litres > 3f && prev != 0L && sinceKm > 30f) {
            ed.putFloat("l100", litres / sinceKm * 100f);
        }
        if (litres > 3f) ed.putFloat("last_fill_l", litres);
        ed.putLong("last_refuel", System.currentTimeMillis()).putFloat("refuel_total_m", totalM).apply();
        float odo = odometer();
        String t = "\u26FD بنزين" + (note.length() > 0 ? " " + note : "");
        if (odo > 0) t += String.format(Locale.US, " - %.0f km", odo);
        if (prev != 0L && sinceKm > 5f) t += String.format(Locale.US, " (+%.0f km)", sinceKm);
        post(t, 0);
        refreshStatusTexts();
    }

    private void markOilChange() {
        prefs.edit().putLong("last_oil", System.currentTimeMillis()).apply();
        float odo = odometer();
        if (odo <= 0) {
            post("\uD83D\uDEE2 Oil changed (set the odometer to track the next change)", 0);
            askOdometer();
            return;
        }
        prefs.edit().putFloat("oil_odo", odo).apply();
        post(String.format(Locale.US, "\uD83D\uDEE2 تغيير زيت - %.0f km", odo), 0);
        refreshStatusTexts();
    }

    private void markRepair() {
        final EditText input = new EditText(this);
        input.setHint("\uD83D\uDD27 شو تصلح؟");
        new AlertDialog.Builder(this)
                .setTitle("\uD83D\uDD27")
                .setView(input)
                .setNegativeButton("\u2716", null)
                .setPositiveButton("\u2714", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        prefs.edit().putLong("last_repair", System.currentTimeMillis()).apply();
                        post("\uD83D\uDD27 تصليح " + input.getText(), 0);
                    }
                })
                .show();
    }

    private String when(String key) {
        long t = prefs.getLong(key, 0);
        return t == 0 ? "\u2014" : new java.text.SimpleDateFormat("d/M/yyyy", Locale.US).format(new Date(t));
    }

    /** filter: 0 all, 1 faults and warnings, 2 fuel, 3 oil, 4 repairs. */
    private void showHistory(final int filter) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        TextView last = new TextView(this);
        last.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        last.setText("\u26FD " + when("last_refuel") + "     \uD83D\uDEE2 " + when("last_oil")
                + "     \uD83D\uDD27 " + when("last_repair"));
        box.addView(last);
        final AlertDialog[] dialog = new AlertDialog[1];
        LinearLayout tabs = new LinearLayout(this);
        String[] icons = {"\uD83D\uDCCB", "\u26A0", "\u26FD", "\uD83D\uDEE2", "\uD83D\uDD27"};
        for (int i = 0; i < icons.length; i++) {
            final int f = i;
            TextView tab = button(icons[i], new View.OnClickListener() {
                public void onClick(View v) {
                    dialog[0].dismiss();
                    showHistory(f);
                }
            });
            if (i == filter) tab.setAlpha(1f);
            else tab.setAlpha(0.45f);
            tabs.addView(tab, new LinearLayout.LayoutParams(0, dp(46), 1f));
        }
        box.addView(tabs);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("d/M/yy h:mm a", Locale.US);
        int shown = 0;
        for (EventStore.Event e : store.history()) {
            String x = e.text;
            boolean ok = filter == 0 || filter == 1 && e.severity >= 1
                    || filter == 2 && (x.startsWith("\u26FD") || x.startsWith("Refuel"))
                    || filter == 3 && (x.startsWith("\uD83D\uDEE2") || x.startsWith("Oil"))
                    || filter == 4 && x.startsWith("\uD83D\uDD27");
            if (!ok) continue;
            TextView row = new TextView(this);
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            row.setPadding(0, dp(4), 0, dp(4));
            row.setText(f.format(new Date(e.time)) + "   " + x);
            list.addView(row);
            if (++shown >= 200) break;
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(list);
        box.addView(sv, new LinearLayout.LayoutParams(MATCH, dp(260)));
        dialog[0] = new AlertDialog.Builder(this).setView(box).setPositiveButton("\u2716", null).show();
    }

    /** Every reading the car gives, as icons and numbers; tap one to see what it is. */
    private void showDetails() {
        showDetails(false);
    }

    /** The bell next to the OBD line: status, fault codes and notifications first, then every reading. */
    private void showObdAll() {
        showDetails(true);
    }

    private void showDetails(boolean withAlerts) {
        final android.widget.GridLayout grid = new android.widget.GridLayout(this);
        grid.setColumnCount(3);
        grid.setPadding(dp(16), dp(12), dp(16), dp(12));
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        if (withAlerts) {
            TextView head = new TextView(this);
            head.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            head.setPadding(dp(16), dp(10), dp(16), 0);
            StringBuilder sb = new StringBuilder("\uD83D\uDD27 ").append(obdLine == null ? "" : obdLine).append("\n");
            int n = 0;
            for (EventStore.Event e : store.history()) {
                if (n >= 25) break;
                boolean obdEvent = e.severity >= 1 || e.text.startsWith("\uD83D\uDD27") || e.text.matches("^[PCBU][0-9A-F]{4}.*");
                if (!obdEvent) continue;
                sb.append("\n").append(e.severity >= 2 ? "\uD83D\uDD34 " : e.severity == 1 ? "\uD83D\uDFE0 " : "\u26AA ")
                        .append(fmtLong.format(new Date(e.time))).append("  ").append(e.text);
                n++;
            }
            if (n == 0) sb.append("\n\u2705");
            head.setText(sb.toString());
            box.addView(head);
        }
        box.addView(grid);
        sv.addView(box);
        final AlertDialog d = new AlertDialog.Builder(this).setTitle("\uD83D\uDE97 \u2139")
                .setView(sv).setPositiveButton("\u2716", null).show();
        final Runnable[] fill = new Runnable[1];
        fill[0] = new Runnable() {
            public void run() {
                if (!d.isShowing()) return;
                grid.removeAllViews();
                addCell(grid, "\uD83D\uDD70 " + fmtTime.format(new Date()), "الساعة");
                addCell(grid, obd.volts > 0 ? String.format(Locale.US, "\uD83D\uDD0B %.1f V", obd.volts)
                        : "\uD83D\uDD0B \u2014", "فولت البطارية");
                for (int pid : Obd.EXTRA) {
                    String v = obd.readings.get(pid);
                    if (v == null && (pid == 0x05 || pid == 0x2F)) v = pid == 0x05 ? "\uD83C\uDF21 \u2014" : "\u26FD \u2014";
                    if (v != null) addCell(grid, v, Obd.name(pid));
                }
                float odo = odometer();
                if (odo > 0) addCell(grid, String.format(Locale.US, "\uD83D\uDEE3 %.0f km", odo), "العداد");
                addCell(grid, "\u26FD\uD83D\uDCC5 " + when("last_refuel"), "آخر تعباية");
                addCell(grid, "\uD83D\uDEE2\uD83D\uDCC5 " + when("last_oil"), "آخر تغيير زيت");
                addCell(grid, "\uD83D\uDD27\uD83D\uDCC5 " + when("last_repair"), "آخر تصليح");
                handler.postDelayed(fill[0], 1500);
            }
        };
        fill[0].run();
    }

    private void addCell(android.widget.GridLayout grid, String value, final String name) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        t.setMinWidth(dp(190));
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                toast(name);
            }
        });
        grid.addView(t);
    }

    private float odometer() {
        float base = prefs.getFloat("odo_base", 0f);
        if (base <= 0) return 0f;
        return base + tripMeters / 1000f;
    }

    void askOdometer() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setHint("e.g. 187500");
        new AlertDialog.Builder(this)
                .setTitle("Current odometer (km)")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        try {
                            float v = Float.parseFloat(input.getText().toString().trim());
                            tripMeters = 0f;
                            savedTripMeters = 0f;
                            prefs.edit().putFloat("odo_base", v).putFloat("trip_m", 0f).apply();
                            refreshStatusTexts();
                        } catch (NumberFormatException e) {
                            toast("Enter a number");
                        }
                    }
                })
                .show();
    }

    private float oilInterval() {
        return prefs.getFloat("oil_int", 5000f);
    }

    private void refreshStatusTexts() {
        long lr = prefs.getLong("last_refuel", 0L);
        String rs = lr == 0L ? "\u26FD -" : "\u26FD " + fmtLong.format(new Date(lr));
        float fl = prefs.getFloat("last_fill_l", 0f);
        if (lr != 0L && fl > 0) rs += String.format(Locale.US, "  +%.0f L", fl);
        refuelView.setText(rs);
        float lit = prefs.getFloat("last_fill_l", 0f);
        litresView.setText(lit > 0 ? String.format(Locale.US, "\u26FD \u0622\u062E\u0631 \u062A\u0639\u0628\u064A\u0629: %.0f L", lit)
                : "\u26FD \u0622\u062E\u0631 \u062A\u0639\u0628\u064A\u0629: \u2014 L");
        String rg = "";
        if (lr != 0L) {
            float since = (totalM - prefs.getFloat("refuel_total_m", totalM)) / 1000f;
            rg = String.format(Locale.US, "\uD83D\uDEE3 %.0f km", since);
            float cons = prefs.getFloat("l100", 0f);
            if (prevFuel > -1 && cons > 0) {
                rg += String.format(Locale.US, "  |  \u27A1 ~%.0f km", prevFuel * tankL() / 100f / cons * 100f);
            }
        }
        rangeView.setText(rg);
        float odo = odometer();
        if (odo <= 0) {
            odoView.setText("\uD83D\uDD22 +");
            return;
        }
        String s = String.format(Locale.US, "\uD83D\uDD22 %.0f km", odo);
        float oil = prefs.getFloat("oil_odo", 0f);
        if (oil > 0) {
            float left = oilInterval() - (odo - oil);
            s += left > 0 ? String.format(Locale.US, "  |  \uD83D\uDEE2 %.0f km", left) : "  |  \uD83D\uDEE2 \u26A0";
            if (left <= 0) {
                int day = (int) (System.currentTimeMillis() / 86400000L);
                if (prefs.getInt("oil_alert_day", -1) != day) {
                    prefs.edit().putInt("oil_alert_day", day).apply();
                    post("Oil change is due", 1);
                }
            }
        }
        odoView.setText(s);
    }

    // ================================================================ actions

    private AppItem findCarPlayApp() {
        loadApps();
        for (AppItem a : apps) {
            String k = (a.label + " " + a.pkg).toLowerCase(Locale.US);
            for (String key : CP_KEYS) {
                if (k.contains(key)) return a;
            }
        }
        return null;
    }

    void openCarPlay(boolean silent) {
        AppItem a = findCarPlayApp();
        if (a != null) {
            safeStart(a.intent, "Cannot open " + a.label);
        } else if (!silent) {
            showCarPlayInfo();
        }
    }

    private boolean isAdapter(UsbDevice d) {
        if (d.getVendorId() == 0x1314) return true; // Carlinkit family
        String n = ((d.getProductName() == null ? "" : d.getProductName()) + " "
                + (d.getManufacturerName() == null ? "" : d.getManufacturerName())).toLowerCase(Locale.US);
        for (String key : CP_KEYS) if (n.contains(key)) return true;
        return false;
    }

    private String usbSummary() {
        UsbManager um = (UsbManager) getSystemService(Context.USB_SERVICE);
        if (um == null) return "USB: not available";
        HashMap<String, UsbDevice> m = um.getDeviceList();
        if (m.isEmpty()) return "USB devices: none connected";
        StringBuilder sb = new StringBuilder("USB devices:");
        for (UsbDevice d : m.values()) {
            sb.append("\n  ").append(String.format(Locale.US, "%04X:%04X", d.getVendorId(), d.getProductId()))
                    .append(" ").append(d.getProductName() == null ? "" : d.getProductName())
                    .append(isAdapter(d) ? "  (CarPlay adapter)" : "");
        }
        return sb.toString();
    }

    private void checkUsb() {
        UsbManager um = (UsbManager) getSystemService(Context.USB_SERVICE);
        if (um == null) return;
        boolean found = false;
        for (UsbDevice d : um.getDeviceList().values()) {
            if (isAdapter(d)) found = true;
        }
        if (found && !adapterSeen) {
            adapterSeen = true;
            if (!usbFirst) post("CarPlay adapter connected", 0);
            if (isAutoCarPlay()) openCarPlay(true);
        } else if (!found && adapterSeen) {
            adapterSeen = false;
            post("CarPlay adapter disconnected", 0);
        }
        usbFirst = false;
    }

    private void showCarPlayInfo() {
        AppItem a = findCarPlayApp();
        String msg = (a != null ? "CarPlay app found: " + a.label + "\n\n"
                : "No CarPlay app is installed on this unit.\n\n")
                + usbSummary()
                + "\n\nHow CarPlay works here:\n"
                + "1. Plug a CarPlay adapter (for example Carlinkit) into the unit's USB port.\n"
                + "2. Install the adapter's app on the unit (for example ZLink) and open it once.\n"
                + "3. Pair the iPhone with the adapter. This button then opens CarPlay, and \"Auto-open\" in the Control centre does it when the adapter is plugged in.";
        new AlertDialog.Builder(this)
                .setTitle("CarPlay")
                .setMessage(msg)
                .setPositiveButton(a != null ? "Open" : "OK", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        openCarPlay(true);
                    }
                })
                .show();
    }

    private void openDrawer() {
        loadApps();
        drawer.setVisibility(View.VISIBLE);
    }

    private void closeDrawer() {
        drawer.setVisibility(View.GONE);
    }

    private void loadApps() {
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN, null);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
        apps.clear();
        for (ResolveInfo ri : list) {
            if (ri.activityInfo.packageName.equals(getPackageName())) continue;
            AppItem a = new AppItem();
            a.label = String.valueOf(ri.loadLabel(pm));
            a.pkg = ri.activityInfo.packageName;
            a.icon = ri.loadIcon(pm);
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            i.setClassName(ri.activityInfo.packageName, ri.activityInfo.name);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            a.intent = i;
            apps.add(a);
        }
        Collections.sort(apps, new Comparator<AppItem>() {
            public int compare(AppItem x, AppItem y) {
                return x.label.compareToIgnoreCase(y.label);
            }
        });
        appAdapter.notifyDataSetChanged();
    }

    private void launchCategory(String category, String errorText) {
        try {
            Intent i = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, category);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast(errorText);
        }
    }

    private void safeStart(Intent i, String errorText) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast(errorText);
        }
    }

    void volume(boolean up) {
        String level = Unit.volume(this, up, usesUnitVolume());
        if (level != null) toast(level);
    }

    boolean usesUnitVolume() {
        return prefs.getBoolean("unit_volume", Unit.isMtc(this));
    }

    void toggleVolumeMethod() {
        prefs.edit().putBoolean("unit_volume", !usesUnitVolume()).apply();
    }

    void openMusic() {
        Intent i = Unit.bluetoothApp(this);
        if (i != null) safeStart(i, "Cannot open the Bluetooth music screen");
        else launchCategory(Intent.CATEGORY_APP_MUSIC, "No music app found");
    }

    /** Many head units show the reverse camera only in their own app (AVIN / Camera): find it once, remember it. */
    void openStockCamera() {
        PackageManager pm = getPackageManager();
        String saved = prefs.getString("cam_pkg", "");
        if (saved.length() > 0) {
            Intent li = pm.getLaunchIntentForPackage(saved);
            if (li != null) {
                try {
                    startActivity(li);
                    return;
                } catch (Exception ignored) {
                }
            }
            prefs.edit().remove("cam_pkg").apply();
        }
        final List<String> pk = new ArrayList<String>();
        final List<String> names = new ArrayList<String>();
        for (android.content.pm.ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (ai.packageName.equals(getPackageName()) || pm.getLaunchIntentForPackage(ai.packageName) == null) continue;
            String n = ai.packageName.toLowerCase();
            String label = String.valueOf(pm.getApplicationLabel(ai));
            String l = label.toLowerCase();
            if (n.contains("avin") || n.contains("camera") || n.contains("backcar") || n.contains("cvbs")
                    || n.contains("reverse") || n.contains("dvr") || l.contains("camera") || l.contains("avin")
                    || l.contains("\u0643\u0627\u0645\u064A\u0631\u0627") || l.contains("aux")) {
                pk.add(ai.packageName);
                names.add(label + "\n" + ai.packageName);
            }
        }
        if (pk.isEmpty()) {
            toast("\uD83D\uDCF7 \u274C \u0645\u0627 \u0644\u0642\u064A\u062A \u062A\u0637\u0628\u064A\u0642 \u0643\u0627\u0645\u064A\u0631\u0627 \u0628\u0627\u0644\u0634\u0627\u0634\u0629");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("\uD83D\uDCF7 \u0627\u062E\u062A\u0631 \u062A\u0637\u0628\u064A\u0642 \u0643\u0627\u0645\u064A\u0631\u0627 \u0627\u0644\u0634\u0627\u0634\u0629")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        prefs.edit().putString("cam_pkg", pk.get(which)).apply();
                        openStockCamera();
                    }
                })
                .setNegativeButton("\u2716", null)
                .show();
    }

    void showCamera(boolean on) {
        if (on && Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            return;
        }
        prefs.edit().putBoolean("camera", on).apply();
        camera.show(on);
    }

    /** Picks the OBD adapter by hand, for adapters whose name is not recognised. */
    void chooseObd() {
        new AlertDialog.Builder(this)
                .setTitle("\uD83D\uDD27 OBD")
                .setItems(new String[]{"\uD83D\uDCF6 WiFi", "\uD83D\uDD35 Bluetooth"},
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int which) {
                                if (which == 0) askWifi();
                                else scanObd();
                            }
                        })
                .setNegativeButton("\u2716", null)
                .show();
    }

    /** WiFi ELM327: join the adapter's WiFi network on the unit first, then type its address here. */
    private void askWifi() {
        String saved = prefs.getString("obd_address", "");
        final EditText box = new EditText(this);
        box.setText(saved.startsWith("wifi:") ? saved.substring(5) : "192.168.0.10:35000");
        box.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("\uD83D\uDCF6 WiFi OBD")
                .setMessage("1) WiFi: " + "connect the unit to the adapter's network (WiFi OBDII...)\n2) address:")
                .setView(box)
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String t = box.getText().toString().trim();
                        if (t.length() == 0) return;
                        useObd("wifi:" + t);
                        toast("OBD WiFi: " + t);
                    }
                })
                .setNeutralButton("WiFi \u2699", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        openSystem(Settings.ACTION_WIFI_SETTINGS);
                    }
                })
                .setNegativeButton("\u2716", null)
                .show();
    }

    /** Already-paired devices, plus typing an adapter address by hand. */
    void pairedList() {
        final List<String> names = new ArrayList<String>();
        final List<String> addresses = new ArrayList<String>();
        names.add("\u2728 Automatic");
        addresses.add("");
        try {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            if (a != null) {
                for (BluetoothDevice d : a.getBondedDevices()) {
                    names.add(d.getName() + "  " + d.getAddress());
                    addresses.add(d.getAddress());
                }
            }
        } catch (SecurityException ignored) {
        }
        new AlertDialog.Builder(this)
                .setTitle("\uD83D\uDD27 OBD")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        useObd(addresses.get(which));
                    }
                })
                .setPositiveButton("\uD83D\uDD0D Scan", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        scanObd();
                    }
                })
                .setNeutralButton("MAC \u270F", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        askMac();
                    }
                })
                .show();
    }

    /** Type the adapter's Bluetooth address (like 00:1D:A5:68:98:8B) when it cannot be found by scanning. */
    private void askMac() {
        final EditText box = new EditText(this);
        box.setHint("00:1D:A5:68:98:8B");
        new AlertDialog.Builder(this)
                .setTitle("MAC")
                .setView(box)
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface x, int w) {
                        String t = box.getText().toString().trim().toUpperCase();
                        if (BluetoothAdapter.checkBluetoothAddress(t)) {
                            useObd(t);
                            toast("OBD: " + t);
                        } else {
                            toast("Wrong address");
                        }
                    }
                })
                .setNegativeButton("\u2716", null)
                .show();
    }

    private void useObd(String address) {
        prefs.edit().putString("obd_address", address).apply();
        obd.stop();
        obd = new ObdClient(obdCallback, address);
        obd.start();
    }

    /** Looks for Bluetooth devices with the tablet's own Bluetooth (not the car's phone module) and pairs the one you tap. */
    void scanObd() {
        ensureBluetooth(new Runnable() {
            public void run() {
                scanObdNow();
            }
        });
    }

    /** Turns the unit's Bluetooth on by itself (no system settings), then runs the action. */
    void ensureBluetooth(final Runnable then) {
        final BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null) {
            toast("\u26A0 No Bluetooth found on this unit");
            return;
        }
        if (a.isEnabled()) {
            then.run();
            return;
        }
        boolean started = false;
        try {
            started = a.enable();
        } catch (Exception ignored) {
        }
        if (!started) { // some head units block it: ask the system once
            try {
                startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            } catch (Exception e) {
                openSystem(Settings.ACTION_BLUETOOTH_SETTINGS);
            }
        }
        toast("Turning Bluetooth on...");
        final Handler h = new Handler();
        final int[] tries = {0};
        h.postDelayed(new Runnable() {
            public void run() {
                if (a.isEnabled()) {
                    h.postDelayed(new Runnable() {
                        public void run() {
                            then.run();
                        }
                    }, 800);
                } else if (++tries[0] < 24) {
                    h.postDelayed(this, 500);
                } else {
                    btUnavailableDialog(a);
                }
            }
        }, 500);
    }

    /** Android's own Bluetooth stays off: on many head units the Bluetooth chip belongs to the unit's MCU, not to Android. */
    private void btUnavailableDialog(BluetoothAdapter a) {
        String msg = "\u0628\u0644\u0648\u062A\u0648\u062B \u0623\u0646\u062F\u0631\u0648\u064A\u062F \u0628\u0627\u0644\u0634\u0627\u0634\u0629 \u0645\u0637\u0641\u064A \u0648\u0645\u0627 \u0642\u062F\u0631\u062A \u0623\u0634\u063A\u0651\u0644\u0647 (state " + a.getState() + ").\n\n"
                + "\u0639\u0644\u0649 \u0647\u0627\u0644\u0646\u0648\u0639 \u0645\u0646 \u0627\u0644\u0634\u0627\u0634\u0627\u062A \u0634\u0631\u064A\u062D\u0629 \u0627\u0644\u0628\u0644\u0648\u062A\u0648\u062B \u0645\u0646\u0641\u0635\u0644\u0629 \u0648\u0628\u062A\u062A\u062D\u0643\u0651\u0645 \u0641\u064A\u0647\u0627 \u0627\u0644\u0634\u0627\u0634\u0629 \u0646\u0641\u0633\u0647\u0627\u060C \u0648\u0627\u0644\u062A\u0637\u0628\u064A\u0642\u0627\u062A \u0645\u0627 \u0628\u062A\u0634\u0648\u0641\u0647\u0627. "
                + "\u0647\u0627\u0644\u0634\u064A \u0645\u0634 \u0645\u0646 \u0627\u0644\u062A\u0637\u0628\u064A\u0642.";
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Bluetooth").setMessage(msg)
                .setPositiveButton("OK", null);
        Intent bt = getPackageManager().getLaunchIntentForPackage("com.microntek.bluetooth");
        if (bt != null) {
            final Intent open = bt;
            b.setNeutralButton("Unit Bluetooth", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    try {
                        startActivity(open);
                    } catch (Exception ignored) {
                    }
                }
            });
        }
        b.show();
    }

    void scanObdNow() {
        final BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null || !a.isEnabled()) {
            toast("Bluetooth is off");
            return;
        }
        final List<BluetoothDevice> found = new ArrayList<BluetoothDevice>();
        final List<String> labels = new ArrayList<String>();
        final android.widget.ArrayAdapter<String> adapter =
                new android.widget.ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels);
        // common PINs of ELM327 adapters; each failed pairing moves on to the next one by itself
        final ArrayList<String> pins = new ArrayList<String>(java.util.Arrays.asList(
                "0000", "1234", "6789", "1111", "0001", "8888", "9999"));
        final int[] pinIdx = {0};
        final BluetoothDevice[] pairing = {null};
        try { // paired devices first (marked with a tick), the scan adds the unpaired ones below
            for (BluetoothDevice b : a.getBondedDevices()) {
                found.add(b);
                labels.add((b.getName() == null ? "(no name)" : b.getName()) + "  " + b.getAddress() + "  \u2713");
            }
        } catch (Throwable ignored) {
        }
        final android.os.Handler h = new android.os.Handler();
        final boolean[] open = {true};
        final AlertDialog[] dlg = {null};
        final android.content.BroadcastReceiver rx = new android.content.BroadcastReceiver() {
            public void onReceive(Context c, Intent i) {
                String act = i.getAction();
                if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(act)) {
                    if (open[0]) { // keep searching until the window is closed
                        if (dlg[0] != null) dlg[0].setTitle("\uD83D\uDD0D " + found.size() + " ...");
                        h.postDelayed(new Runnable() {
                            public void run() {
                                try {
                                    if (open[0] && !a.isDiscovering()) a.startDiscovery();
                                } catch (Throwable ignored) {
                                }
                            }
                        }, 1000);
                    }
                    return;
                }
                final BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (d == null) return;
                if (BluetoothDevice.ACTION_FOUND.equals(act) || BluetoothDevice.ACTION_NAME_CHANGED.equals(act)) {
                    for (int k = 0; k < found.size(); k++) {
                        if (found.get(k).getAddress().equals(d.getAddress())) {
                            if (d.getName() != null) { // the name often arrives a moment later
                                labels.set(k, d.getName() + "  " + d.getAddress()
                                        + (d.getBondState() == BluetoothDevice.BOND_BONDED ? "  \u2713" : ""));
                                adapter.notifyDataSetChanged();
                            }
                            return;
                        }
                    }
                    found.add(d);
                    String n = d.getName() == null ? "(no name)" : d.getName();
                    labels.add(n + "  " + d.getAddress()
                            + (d.getBondState() == BluetoothDevice.BOND_BONDED ? "  \u2713" : ""));
                    adapter.notifyDataSetChanged();
                    if (dlg[0] != null) dlg[0].setTitle("\uD83D\uDD0D " + found.size());
                } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(act)) {
                    int st = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1);
                    int prev = i.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, -1);
                    if (st == BluetoothDevice.BOND_BONDED) {
                        pairing[0] = null;
                        toast("\u2705 Paired");
                        useObd(d.getAddress());
                    } else if (st == BluetoothDevice.BOND_NONE && prev == BluetoothDevice.BOND_BONDING
                            && pairing[0] != null && pairing[0].getAddress().equals(d.getAddress())) {
                        pinIdx[0]++;
                        if (pinIdx[0] < pins.size()) {
                            toast("Wrong PIN - trying " + pins.get(pinIdx[0]));
                            h.postDelayed(new Runnable() {
                                public void run() {
                                    try {
                                        d.createBond();
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }, 1500);
                        } else {
                            pairing[0] = null;
                            askPin(d, pins, pinIdx, pairing);
                        }
                    }
                } else if ("android.bluetooth.device.action.PAIRING_REQUEST".equals(act)) {
                    try {
                        String pin = pins.get(Math.min(pinIdx[0], pins.size() - 1));
                        d.setPin(pin.getBytes());
                        try { abortBroadcast(); } catch (Throwable ignored2) { }
                        toast("PIN " + pin);
                    } catch (Throwable ignored) {
                    }
                }
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(BluetoothDevice.ACTION_FOUND);
        f.addAction(BluetoothDevice.ACTION_NAME_CHANGED);
        f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        f.addAction("android.bluetooth.device.action.PAIRING_REQUEST");
        f.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY);
        try {
            registerReceiver(rx, f);
        } catch (Exception ignored) {
        }
        a.cancelDiscovery();
        a.startDiscovery();
        dlg[0] = new AlertDialog.Builder(this)
                .setTitle("\uD83D\uDD0D Searching... (adapter plugged in, ignition on)")
                .setAdapter(adapter, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        BluetoothDevice dev = found.get(which);
                        a.cancelDiscovery();
                        if (dev.getBondState() == BluetoothDevice.BOND_BONDED) {
                            useObd(dev.getAddress());
                            toast("OBD: " + dev.getName());
                        } else { // not paired: connect straight away, with no pairing and no PIN at all
                            useObd(dev.getAddress());
                            toast("Connecting without pairing (no PIN)...");
                        }
                    }
                })
                .setNeutralButton("\u26A1 No PIN", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        // try the link without pairing at all (some adapters accept it)
                        BluetoothDevice pick = null;
                        for (BluetoothDevice x : found) {
                            String n = x.getName() == null ? "" : x.getName().toUpperCase();
                            if (n.contains("OBD") || n.contains("ELM") || n.contains("LINK") || n.contains("SCAN")) {
                                pick = x;
                                break;
                            }
                        }
                        if (pick == null && !found.isEmpty()) pick = found.get(0);
                        if (pick != null) {
                            useObd(pick.getAddress());
                            toast("Trying " + pick.getName() + " without PIN");
                        }
                    }
                })
                .setPositiveButton("Paired", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        pairedList();
                    }
                })
                .setNegativeButton("\u2716", null)
                .setOnDismissListener(new DialogInterface.OnDismissListener() {
                    public void onDismiss(DialogInterface d) {
                        open[0] = false;
                        try {
                            a.cancelDiscovery();
                        } catch (Exception ignored) {
                        }
                        // keep the receiver alive a little: pairing may still be running
                        final android.content.BroadcastReceiver r = rx;
                        h.postDelayed(new Runnable() {
                            public void run() {
                                try {
                                    unregisterReceiver(r);
                                } catch (Exception ignored) {
                                }
                            }
                        }, 60000);
                    }
                })
                .show();
        try { // long press an unpaired device: pair it with PIN (0000 first) instead
            dlg[0].getListView().setOnItemLongClickListener(new android.widget.AdapterView.OnItemLongClickListener() {
                public boolean onItemLongClick(android.widget.AdapterView<?> parent, View view, int pos, long id) {
                    BluetoothDevice dev = found.get(pos);
                    if (dev.getBondState() == BluetoothDevice.BOND_BONDED) return true;
                    a.cancelDiscovery();
                    pinIdx[0] = 0;
                    pairing[0] = dev;
                    toast("Pairing with PIN 0000...");
                    try {
                        dev.createBond();
                    } catch (Throwable e) {
                        toast("Pairing failed");
                    }
                    return true;
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /** All the usual PINs failed: let the user type the one printed on the adapter or its box. */
    private void askPin(final BluetoothDevice d, final ArrayList<String> pins, final int[] pinIdx,
                        final BluetoothDevice[] pairing) {
        final EditText box = new EditText(this);
        box.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        box.setHint("PIN");
        new AlertDialog.Builder(this)
                .setTitle("\uD83D\uDD11 PIN?")
                .setView(box)
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface x, int w) {
                        String t = box.getText().toString().trim();
                        if (t.length() == 0) return;
                        pins.clear();
                        pins.add(t);
                        pinIdx[0] = 0;
                        pairing[0] = d;
                        try {
                            d.createBond();
                        } catch (Throwable ignored) {
                        }
                    }
                })
                .setNegativeButton("\u2716", null)
                .show();
    }

    private ComponentName adminName() {
        return new ComponentName(this, Admin.class);
    }

    /** If the app was made device owner (adb, once), keep it as the home screen so it cannot be changed. */
    private void lockHome() {
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (dpm == null || !dpm.isDeviceOwnerApp(getPackageName())) return;
        IntentFilter home = new IntentFilter(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        home.addCategory(Intent.CATEGORY_DEFAULT);
        dpm.addPersistentPreferredActivity(adminName(), home, new ComponentName(this, MainActivity.class));
    }

    void homeLockDialog() {
        final DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
        final boolean owner = dpm != null && dpm.isDeviceOwnerApp(getPackageName());
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("\uD83D\uDD12 Main screen lock");
        if (owner) {
            b.setMessage("Locked: this app is the home screen.")
                    .setPositiveButton("OK", null)
                    .setNegativeButton("Remove lock", new DialogInterface.OnClickListener() {
                        @SuppressWarnings("deprecation")
                        public void onClick(DialogInterface d, int w) {
                            dpm.clearPackagePersistentPreferredActivities(adminName(), getPackageName());
                            dpm.clearDeviceOwnerApp(getPackageName());
                        }
                    });
        } else {
            b.setMessage("Not locked yet. Connect a computer once and run:\n\n"
                    + "adb shell dpm set-device-owner com.muhammed.carlauncher/.Admin\n\n"
                    + "(The unit must have no accounts added.) Then restart the app.")
                    .setPositiveButton("Set as default only", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w) {
                            setAsDefaultHome();
                        }
                    })
                    .setNegativeButton("Close", null);
        }
        b.show();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ================================================================ lifecycle

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        closeDrawer();
        closeControls();
        curtain.close();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            volume(keyCode == KeyEvent.KEYCODE_VOLUME_UP);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        if (camera.size() == 2) {
            camera.resize(0);
        } else if (curtain.isOpen()) {
            curtain.close();
        } else if (controls.getVisibility() == View.VISIBLE) {
            closeControls();
        } else if (drawer.getVisibility() == View.VISIBLE) {
            closeDrawer();
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (curtain != null && !curtain.isOpen() && controls.getVisibility() != View.VISIBLE
                && drawer.getVisibility() != View.VISIBLE) {
            int a = e.getAction();
            if (a == MotionEvent.ACTION_DOWN) {
                gTop = e.getY() < dp(46);
                gy = e.getY();
            } else if (a == MotionEvent.ACTION_MOVE && gTop && e.getY() - gy > dp(60)) {
                gTop = false;
                curtain.open();
                MotionEvent cancel = MotionEvent.obtain(e);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                return true;
            }
        }
        return super.dispatchTouchEvent(e);
    }

    @Override
    protected void onResume() {
        super.onResume();
        camera.resume();
        startLocation();
        refreshStatusTexts();
        if (setupRows != null) refreshSetup();
    }

    @Override
    protected void onPause() {
        super.onPause();
        camera.pause();
        prefs.edit().putFloat("trip_m", tripMeters).putFloat("total_m", totalM).apply();
        try {
            locationManager.removeUpdates(this);
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            unregisterReceiver(carEventReceiver);
        } catch (Exception ignored) {
        }
        try {
            unregisterReceiver(btReceiver);
        } catch (Exception ignored) {
        }
        media.release();
        try {
            unregisterReceiver(powerReceiver);
        } catch (Exception ignored) {
        }
        obd.stop();
        handler.removeCallbacksAndMessages(null);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    // ================================================================ GPS

    private void startLocation() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            if (!askedLocationPermission) {
                askedLocationPermission = true;
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOCATION);
            }
            return;
        }
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this);
        } catch (SecurityException e) {
            // no permission: speed stays "--"
        } catch (IllegalArgumentException e) {
            // no GPS provider on this unit
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            showCamera(true);
        }
        if (requestCode == REQ_LOCATION && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startLocation();
        }
    }

    /** Shrinks the speed digits until they fit, so the street-limit sign on the right is never pushed out. */
    private void fitSpeed() {
        if (speedView == null || speedBlock == null) return;
        int avail = speedBlock.getWidth() - dp(54); // room kept for "km/h" and the gear
        if (avail <= dp(40)) {
            speedView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40);
            return;
        }
        android.text.TextPaint tp = new android.text.TextPaint(speedView.getPaint());
        String t = speedView.getText().toString();
        for (int sp = 56; sp >= 24; sp -= 2) {
            tp.setTextSize(sp * getResources().getDisplayMetrics().scaledDensity);
            if (tp.measureText(t) <= avail || sp == 24) {
                speedView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
                return;
            }
        }
    }

    private long lastKill = 0;

    /** Stops installed apps that run in the background for nothing (never system apps, never the music player in front). */
    void killBackground() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastKill < 120000) return;
        lastKill = now;
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            PackageManager pm = getPackageManager();
            List<android.app.ActivityManager.RunningAppProcessInfo> list = am.getRunningAppProcesses();
            if (list == null) return;
            for (android.app.ActivityManager.RunningAppProcessInfo pi : list) {
                if (pi.importance < android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE) continue;
                for (String pkg : pi.pkgList) {
                    if (pkg.equals(getPackageName())) continue;
                    try {
                        android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                        if ((ai.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                        if (pkg.contains("microntek") || pkg.contains("keyboard") || pkg.contains("inputmethod")) continue;
                        am.killBackgroundProcesses(pkg);
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void setSpeed(int v) {
        kmh = v;
        speedView.setText(String.valueOf(v));
        boolean moving = v >= 5;
        if (moving && !RoadMap.light) killBackground(); // first moment of driving: free the memory
        RoadMap.light = moving;
        fitSpeed();
        if (car != null) car.setSpeed(v);
        checkSpeedAlert();
    }

    @Override
    public void onLocationChanged(Location l) {
        long now = System.currentTimeMillis();
        lastGpsTime = now;
        int v = l.hasSpeed() ? Math.round(l.getSpeed() * 3.6f) : 0;
        if (v < 2) v = 0;
        setSpeed(v);

        // trip distance for the odometer
        if (lastLoc != null && l.hasAccuracy() && l.getAccuracy() < 30f) {
            float d = lastLoc.distanceTo(l);
            if (d > 3f && d < 500f) {
                tripMeters += d;
                totalM += d;
            }
            if (tripMeters - savedTripMeters > 500f) {
                savedTripMeters = tripMeters;
                prefs.edit().putFloat("trip_m", tripMeters).putFloat("total_m", totalM).apply();
            }
        }
        lastLoc = l;
        if ("auto".equals(limitMode())) {
            if (map.hasDataAt(l.getLatitude(), l.getLongitude())) {
                int v2 = map.speedLimitAt(l.getLatitude(), l.getLongitude());
                autoEstimated = v2 < 0;
                autoLimit = Math.abs(v2);
                updateLimitView();
            } else {
                speedLimit.update(l.getLatitude(), l.getLongitude());
            }
        }
        checkSpeedAlert();

        map.setMe(l.getLatitude(), l.getLongitude(), l.getBearing(), l.hasBearing() && v > 3);
        updateGuide();
    }

    @Override
    public void onProviderDisabled(String provider) {
        speedView.setText("--");
    }

    @Override
    public void onProviderEnabled(String provider) {
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {
    }

    // ================================================================ speed limit

    private String limitMode() {
        return prefs.getString("limit_mode", "auto");
    }

    private int effectiveLimit() {
        String m = limitMode();
        if ("fixed".equals(m)) return prefs.getInt("fixed_limit", 0);
        if ("auto".equals(m)) return autoLimit;
        return 0;
    }

    private void updateLimitView() {
        int lim = effectiveLimit();
        boolean estimated = "auto".equals(limitMode()) && autoEstimated;
        limitView.setVisibility(View.VISIBLE);
        limitView.setText(lim > 0 ? String.valueOf(lim) : "--");
        limitView.setAlpha(lim > 0 ? 1f : 0.35f);
        if (limitSign != null) limitSign.setStroke(dp(5), estimated ? 0xFFFF9F0A : 0xFFE5262B);
        checkSpeedAlert();
    }

    /** Over the posted limit by more than the margin (default 10 km/h): red speed, banner and beep every 10 s. */
    private void checkSpeedAlert() {
        if (speedView == null) return;
        int lim = effectiveLimit();
        int tol = prefs.getInt("tol", 10);
        boolean estimated = "auto".equals(limitMode()) && autoEstimated;
        boolean over = lim > 0 && !estimated && kmh > lim + tol;
        speedView.setTextColor(over ? RED : TEXT);
        long now = System.currentTimeMillis();
        if (over && now - lastSpeedAlert > 10000) {
            lastSpeedAlert = now;
            post("\u26A0 \u0642\u0644\u0651\u0644 \u0627\u0644\u0633\u0631\u0639\u0629! \u0623\u0646\u062A " + kmh + " \u0648\u0627\u0644\u062D\u062F " + lim, 2);
        }
    }

    void askSpeedLimit() {
        final String[] items = {"Auto from map (needs internet)", "Fixed limit...", "Alert margin (km/h over)...", "Off"};
        new AlertDialog.Builder(this)
                .setTitle("Speed limit alert")
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            prefs.edit().putString("limit_mode", "auto").apply();
                            toast("Auto: the limit shows when the unit has internet (phone hotspot)");
                        } else if (which == 1) {
                            askNumber("Fixed speed limit (km/h)", "e.g. 120", new NumberCallback() {
                                public void onNumber(float v) {
                                    prefs.edit().putString("limit_mode", "fixed").putInt("fixed_limit", Math.round(v)).apply();
                                    updateLimitView();
                                }
                            });
                            return;
                        } else if (which == 2) {
                            askNumber("Alert when over the limit by (km/h)", "e.g. 5", new NumberCallback() {
                                public void onNumber(float v) {
                                    prefs.edit().putInt("tol", Math.round(v)).apply();
                                }
                            });
                            return;
                        } else {
                            prefs.edit().putString("limit_mode", "off").apply();
                        }
                        updateLimitView();
                    }
                })
                .show();
    }

    private interface NumberCallback {
        void onNumber(float v);
    }

    private void askNumber(String title, String hint, final NumberCallback cb) {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setHint(hint);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        try {
                            cb.onNumber(Float.parseFloat(input.getText().toString().trim()));
                        } catch (NumberFormatException e) {
                            toast("Enter a number");
                        }
                    }
                })
                .show();
    }

    void askOilInterval() {
        askNumber("Oil change every (km)", "e.g. 5000", new NumberCallback() {
            public void onNumber(float v) {
                prefs.edit().putFloat("oil_int", v).apply();
                refreshStatusTexts();
            }
        });
    }

    // ================================================================ background, brightness, toggles

    private File bgFile() {
        return new File(getFilesDir(), "bg.jpg");
    }

    private void loadBackground() {
        String t = prefs.getString("theme", "road");
        bgColor = BG;
        panelColor = PANEL;
        bgDrawable = null;
        if (t.equals("black")) {
            bgColor = 0xFF000000;
            panelColor = 0xFF121214;
        } else if (t.equals("graphite")) {
            bgColor = 0xFF1C1C1E;
            panelColor = 0xFF2A2A2E;
        } else if (t.equals("blue")) {
            bgColor = 0xFF0A1630;
            panelColor = 0xFF132343;
        } else if (t.equals("road") || t.equals("sunset") || t.equals("night")) {
            bgDrawable = new BitmapDrawable(getResources(), Wallpapers.draw(t));
            panelColor = 0xC0121418;
        } else if (t.equals("wallpaper")) {
            try {
                bgDrawable = WallpaperManager.getInstance(this).getDrawable();
            } catch (Exception ignored) {
            }
            if (bgDrawable != null) panelColor = 0xB818181B;
        } else if (t.equals("photo")) {
            Bitmap b = bgFile().exists() ? BitmapFactory.decodeFile(bgFile().getPath()) : null;
            if (b != null) {
                bgDrawable = new BitmapDrawable(getResources(), b);
                panelColor = 0xB818181B;
            }
        }
    }

    void chooseTheme(String t) {
        prefs.edit().putString("theme", t).apply();
        recreate();
    }

    void pickPhoto() {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            startActivityForResult(Intent.createChooser(i, "Choose a background"), REQ_PHOTO);
        } catch (Exception e) {
            File sd = new File(Environment.getExternalStorageDirectory(), "background.jpg");
            if (sd.exists()) {
                saveBackground(sd);
            } else {
                toast("No gallery app. Copy a picture to the unit as /sdcard/background.jpg and press My photo again");
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PHOTO || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        try {
            InputStream in = getContentResolver().openInputStream(data.getData());
            File tmp = new File(getCacheDir(), "pick.tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.close();
            in.close();
            saveBackground(tmp);
        } catch (Exception e) {
            toast("Could not read that picture");
        }
    }

    private void saveBackground(File src) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(src.getPath(), o);
            o.inSampleSize = Math.max(1, o.outWidth / 1280);
            o.inJustDecodeBounds = false;
            Bitmap b = BitmapFactory.decodeFile(src.getPath(), o);
            if (b == null) {
                toast("Could not read that picture");
                return;
            }
            FileOutputStream out = new FileOutputStream(bgFile());
            b.compress(Bitmap.CompressFormat.JPEG, 88, out);
            out.close();
            chooseTheme("photo");
        } catch (Exception e) {
            toast("Could not save the picture");
        }
    }

    int brightness() {
        return prefs.getInt("brightness", 100);
    }

    void brightnessStep(boolean up) {
        int p = Math.max(10, Math.min(100, prefs.getInt("brightness", 100) + (up ? 10 : -10)));
        setBrightness(p, true);
        toast("\u2600 " + p + " %");
        if (Build.VERSION.SDK_INT >= 23 && !Settings.System.canWrite(this) && !prefs.getBoolean("asked_write", false)) {
            prefs.edit().putBoolean("asked_write", true).apply();
            allowSystemBrightness(); // one time: lets the real screen backlight change too
        }
    }

    void setBrightness(int percent, boolean persist) {
        int p = Math.max(5, Math.min(100, percent));
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = p / 100f;
        getWindow().setAttributes(lp);
        if (dimView != null) dimView.setAlpha((100 - p) * 0.009f);
        if (!persist) return;
        prefs.edit().putInt("brightness", p).apply();
        try {
            if (Build.VERSION.SDK_INT < 23 || Settings.System.canWrite(this)) {
                Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
                Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, p * 255 / 100);
            }
        } catch (Exception ignored) {
        }
    }

    void allowSystemBrightness() {
        if (Build.VERSION.SDK_INT >= 23) {
            safeStart(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName())),
                    "Cannot open the permission screen");
        } else {
            toast("Already allowed");
        }
    }

    private void applyMapFilter() {
        map.setDark(isDarkMap());
    }

    boolean isDarkMap() {
        return prefs.getBoolean("dark_map", true);
    }

    void toggleDarkMap() {
        prefs.edit().putBoolean("dark_map", !isDarkMap()).apply();
        applyMapFilter();
    }

    boolean isKeepOn() {
        return prefs.getBoolean("keep_on", true);
    }

    void toggleKeepOn() {
        boolean now = !isKeepOn();
        prefs.edit().putBoolean("keep_on", now).apply();
        if (now) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    boolean isAutoCarPlay() {
        return prefs.getBoolean("auto_cp", false);
    }

    void toggleAutoCarPlay() {
        prefs.edit().putBoolean("auto_cp", !isAutoCarPlay()).apply();
    }

    void openSystem(String action) {
        safeStart(new Intent(action), "Not available on this unit");
    }

    void openControls() {
        controls.refresh();
        controls.setVisibility(View.VISIBLE);
    }

    void closeControls() {
        if (controls != null) controls.setVisibility(View.GONE);
    }

    MediaHub media() {
        return media;
    }

    List<EventStore.Event> recentEvents(int n) {
        return store.recent(n);
    }

    void testAlert() {
        closeControls();
        post("Test alert: this is how a warning looks", 2);
    }

    void clearEvents() {
        store.clear();
        refreshEvents();
    }


    // ================================================================ first-start setup list

    private LinearLayout setupRows;
    private AlertDialog setupDialog;

    private boolean gpsOn() {
        try {
            return locationManager != null && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean btOn() {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        return a != null && a.isEnabled();
    }

    private boolean canWriteSettings() {
        return Build.VERSION.SDK_INT < 23 || Settings.System.canWrite(this);
    }

    private boolean isDefaultHome() {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo r = getPackageManager().resolveActivity(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            return r != null && r.activityInfo != null && getPackageName().equals(r.activityInfo.packageName);
        } catch (Exception e) {
            return false;
        }
    }

    /** How many of the important items (GPS, offline map) are still not done. */
    private int setupMissing() {
        int n = 0;
        if (!gpsOn()) n++;
        if (map == null || map.savedSquares() == 0) n++;
        return n;
    }

    /** List shown on first start: every item says if it is done (green) or not (red), with a button to fix it. */
    void showSetup() {
        if (setupDialog != null && setupDialog.isShowing()) {
            refreshSetup();
            return;
        }
        setupRows = new LinearLayout(this);
        setupRows.setOrientation(LinearLayout.VERTICAL);
        setupRows.setPadding(dp(16), dp(8), dp(16), dp(8));
        ScrollView sv = new ScrollView(this);
        sv.addView(setupRows);
        refreshSetup();
        setupDialog = new AlertDialog.Builder(this)
                .setTitle("MZ Cars - الإعداد الأول")
                .setView(sv)
                .setPositiveButton("تم ✔", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        prefs.edit().putBoolean("setup_done", true).apply();
                    }
                })
                .setNegativeButton("لاحقاً", null)
                .show();
        setupDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            public void onDismiss(DialogInterface d) {
                setupRows = null;
            }
        });
    }

    private void refreshSetup() {
        if (setupRows == null) return;
        setupRows.removeAllViews();
        boolean online = map != null && map.online();
        int squares = map == null ? 0 : map.savedSquares();
        setupRow("📍 الموقع GPS", gpsOn(), "فعّل", new Runnable() {
            public void run() { safeStart(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS), "Not available on this unit"); }
        });
        setupRow("🌐 الإنترنت (لتنزيل الخريطة - هوتسبوت الجوال)", online, "واي فاي", new Runnable() {
            public void run() { safeStart(new Intent(Settings.ACTION_WIFI_SETTINGS), "Not available on this unit"); }
        });
        setupRow("🗺 الخريطة بدون نت" + (squares > 0 ? " (" + squares + ")" : ""), squares > 0, "نزّل", new Runnable() {
            public void run() {
                if (!map.online()) {
                    toast("شغّل النت أول (هوتسبوت الجوال)");
                    return;
                }
                downloadOfflineMap();
            }
        });
        setupRow("🏠 الشاشة الرئيسية", isDefaultHome(), "اختر", new Runnable() {
            public void run() { setAsDefaultHome(); }
        });
        setupRow("🎵 أغاني الجوال", media.hasAccess(), "فعّل", new Runnable() {
            public void run() { safeStart(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"), "Not available on this unit"); }
        });
        setupRow("🔵 البلوتوث (OBD)", btOn(), "فعّل", new Runnable() {
            public void run() { safeStart(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "Not available on this unit"); }
        });
        setupRow("☀ التحكم بالإضاءة", canWriteSettings(), "سماح", new Runnable() {
            public void run() { allowSystemBrightness(); }
        });
    }

    private void setupRow(String label, boolean ok, String action, final Runnable fix) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        TextView mark = new TextView(this);
        mark.setText(ok ? "✅" : "❌");
        mark.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        mark.setPadding(0, 0, dp(10), 0);
        row.addView(mark);
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(ok ? 0xFF1B7F3B : 0xFFB00020);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        row.addView(t, new LinearLayout.LayoutParams(0, WRAP, 1f));
        if (!ok) {
            android.widget.Button b = new android.widget.Button(this);
            b.setText(action);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { fix.run(); }
            });
            row.addView(b, new LinearLayout.LayoutParams(dp(130), WRAP));
        }
        setupRows.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    // ================================================================ boost, media access, home, diagnostics

    void boost() {
        toast("Closing background apps...");
        new Thread(new Runnable() {
            public void run() {
                final Booster.Result r = Booster.boost(MainActivity.this);
                runOnUiThread(new Runnable() {
                    public void run() {
                        post("RAM: closed " + r.closed + " apps, freed " + r.freedMb + " MB (free "
                                + r.freeMb + " of " + r.totalMb + " MB)", 0);
                    }
                });
            }
        }).start();
    }

    void askMediaAccess() {
        if (media.hasAccess()) {
            toast("Music info is on. Play a song on the phone to see it here.");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Music from your phone")
                .setMessage("To show the song title and use the next / previous buttons for the phone's music, "
                        + "switch on \"Car Launcher music info\" in the next screen.")
                .setNegativeButton("Later", null)
                .setPositiveButton("Open", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        safeStart(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"),
                                "Not available on this unit");
                    }
                })
                .show();
    }

    void setAsDefaultHome() {
        new AlertDialog.Builder(this)
                .setTitle("Make this the main screen")
                .setMessage("Press Open, pick \"Car Launcher\" and choose Always.\n\n"
                        + "If the old screen keeps coming back: Settings > Apps > the old launcher > Clear defaults, "
                        + "or Disable it if the unit allows it. Pre-installed apps cannot be uninstalled without root.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        Intent i = new Intent(Intent.ACTION_MAIN);
                        i.addCategory(Intent.CATEGORY_HOME);
                        safeStart(i, "Cannot open the chooser");
                    }
                })
                .show();
    }

    void showDiagnostics() {
        StringBuilder sb = new StringBuilder();
        sb.append(obdLine.length() > 0 ? obdLine : "OBD: not started").append('\n');
        sb.append("GPS: ").append(System.currentTimeMillis() - lastGpsTime < 5000 ? "fix OK" : "no fix").append('\n');
        sb.append("Speed: ").append(kmh).append(" km/h").append('\n');
        long free = Booster.freeMb(this), total = Booster.totalMb(this);
        sb.append("RAM free: ").append(free).append(" of ").append(total).append(" MB").append('\n');
        sb.append("Music info access: ").append(media.hasAccess() ? "ON" : "OFF (tap the song line)").append('\n');
        boolean canWrite = Build.VERSION.SDK_INT < 23 || Settings.System.canWrite(this);
        sb.append("System brightness permission: ").append(canWrite ? "yes" : "no").append('\n');
        sb.append("Speed limit now: ").append(effectiveLimit() > 0 ? effectiveLimit() + " km/h" : "unknown").append('\n');
        sb.append(usbSummary()).append('\n');
        sb.append("CarPlay app: ");
        AppItem cp = findCarPlayApp();
        sb.append(cp != null ? cp.label : "not installed").append("\n\n");
        sb.append("Heaviest apps:\n");
        for (String h : Booster.heaviest(this, 5)) sb.append("  ").append(h).append('\n');
        TextView tv = new TextView(this);
        tv.setText(sb.toString());
        tv.setTextColor(0xFF222222);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setPadding(dp(20), dp(10), dp(20), dp(10));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this).setTitle("Diagnostics").setView(sv).setPositiveButton("OK", null).show();
    }

    // ================================================================ search and offline map

    /** Looks in everything saved on the unit first (roads, places, shops); the internet is only the second try. */
    private void search(final String q) {
        if (q == null || q.trim().length() == 0) return;
        toast("\uD83D\uDD0D ...");
        final double lat = lastLoc != null ? lastLoc.getLatitude() : map.centerLat();
        final double lon = lastLoc != null ? lastLoc.getLongitude() : map.centerLon();
        new Thread(new Runnable() {
            public void run() {
                final List<RoadMap.Hit> hits = map.search(q, lat, lon);
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (hits.isEmpty()) onlineSearch(q);
                        else showHits(hits);
                    }
                });
            }
        }).start();
    }

    private void showHits(final List<RoadMap.Hit> hits) {
        String[] items = new String[hits.size()];
        for (int i = 0; i < items.length; i++) {
            RoadMap.Hit h = hits.get(i);
            items[i] = (h.kind == 0 ? "\uD83C\uDFD8 " : h.kind == 1 ? "\uD83D\uDCCD " : "\uD83D\uDEE3 ") + h.name + "  \u2022  "
                    + (h.dist < 1000 ? Math.round(h.dist / 10) * 10 + " \u0645"
                    : String.format(Locale.US, "%.1f \u0643\u0645", h.dist / 1000));
        }
        new AlertDialog.Builder(this)
                .setTitle("\uD83D\uDD0D")
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        RoadMap.Hit h = hits.get(which);
                        setDestination(h.lat, h.lon, h.name);
                        navigate();
                    }
                })
                .setNegativeButton("\u2716", null)
                .show();
    }

    private void onlineSearch(final String q) {
        toast("Searching online...");
        new Thread(new Runnable() {
            public void run() {
                try {
                    URL u = new URL("https://nominatim.openstreetmap.org/search?format=json&limit=1&q="
                            + URLEncoder.encode(q.trim(), "UTF-8"));
                    HttpURLConnection c = (HttpURLConnection) u.openConnection();
                    c.setConnectTimeout(7000);
                    c.setReadTimeout(9000);
                    c.setRequestProperty("User-Agent", getPackageName());
                    BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    br.close();
                    JSONArray arr = new JSONArray(sb.toString());
                    if (arr.length() == 0) {
                        runOnUiThread(new Runnable() {
                            public void run() {
                                toast("Nothing found");
                            }
                        });
                        return;
                    }
                    JSONObject o = arr.getJSONObject(0);
                    final double lat = Double.parseDouble(o.getString("lat"));
                    final double lon = Double.parseDouble(o.getString("lon"));
                    final String name = o.optString("display_name", q);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            setDestination(lat, lon, name);
                            navigate();
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            toast("Search needs internet (connect the phone hotspot)");
                        }
                    });
                }
            }
        }).start();
    }

    private void setDestination(double lat, double lon, String name) {
        destination = new double[]{lat, lon};
        destName = name;
        map.setDestination(lat, lon);
        post("\uD83D\uDCCD " + name, 0);
    }

    /** Works out the route over the roads saved on the unit; if there are none for this trip, hands over to a maps app. */
    private void navigate() {
        if (destination == null) {
            launchCategory(Intent.CATEGORY_APP_MAPS, "No maps app found");
            return;
        }
        final double[] d = destination;
        toast("\uD83E\uDDED ...");
        map.routeTo(d[0], d[1], new RoadMap.RouteDone() {
            public void onRoute(final boolean ok, final String message) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        toast(message);
                        post(message, 0);
                        if (ok) {
                            lastReroute = System.currentTimeMillis();
                            updateGuide();
                        } else {
                            String at = d[0] + "," + d[1];
                            safeStart(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + at + "?q=" + at)), "No navigation app found");
                        }
                    }
                });
            }
        });
    }

    /** Next turn on the screen; a new route when the car has left the old one. */
    private void updateGuide() {
        if (guideBar == null || !map.hasRoute() || lastLoc == null) return;
        String g = map.guidance(lastLoc.getLatitude(), lastLoc.getLongitude());
        if (g == null) return;
        guideText.setText(g);
        guideBar.setVisibility(View.VISIBLE);
        if (g.startsWith("\uD83C\uDFC1") && g.indexOf('\u0628') < 0) { // arrived
            map.clearRoute();
            guideBar.setVisibility(View.GONE);
            toast(g);
        } else if (map.offRoute() && destination != null && System.currentTimeMillis() - lastReroute > 15000) {
            lastReroute = System.currentTimeMillis();
            map.routeTo(destination[0], destination[1], new RoadMap.RouteDone() {
                public void onRoute(boolean ok, String message) {
                }
            });
        }
    }

    /** Map download choices. The roads are saved in small squares, so nothing is lost if the internet drops. */
    void downloadOfflineMap() {
        new AlertDialog.Builder(this)
                .setTitle("\uD83D\uDDFA")
                .setItems(new String[]{"\uD83D\uDCCD \u062D\u0648\u0644 \u0645\u0648\u0642\u0639\u064A \u0648\u0627\u0644\u0623\u0645\u0627\u0643\u0646 \u0627\u0644\u0645\u062D\u0641\u0648\u0638\u0629",
                        "\uD83C\uDF06 \u0643\u0644 \u0639\u062C\u0645\u0627\u0646 - \u0627\u0644\u0634\u0627\u0631\u0642\u0629 - \u062F\u0628\u064A (\u062D\u0648\u0627\u0644\u064A 70 \u0645\u0646\u0637\u0642\u0629)",
                        "\uD83C\uDDE6\uD83C\uDDEA \u0643\u0644 \u0627\u0644\u0625\u0645\u0627\u0631\u0627\u062A: \u0627\u0644\u0637\u0631\u0642 \u0627\u0644\u0631\u0626\u064A\u0633\u064A\u0629 + \u0623\u0628\u0648\u0638\u0628\u064A \u0648\u0627\u0644\u0639\u064A\u0646 \u0648\u0631\u0623\u0633 \u0627\u0644\u062E\u064A\u0645\u0629 \u0648\u063A\u064A\u0631\u0647\u0627 (\u062A\u0646\u0632\u064A\u0644 \u0643\u0628\u064A\u0631\u060C \u0633\u0627\u0639\u0629 \u0623\u0648 \u0623\u0643\u062B\u0631)"},
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) {
                                startMapDownload(which);
                            }
                        })
                .setNegativeButton("\u2716", null)
                .show();
    }

    private RoadMap.Done mapDone() {
        return new RoadMap.Done() {
            public void onDone(final String message) {
                runOnUiThread(new Runnable() {
                    public void run() {
                        post(message, 0);
                        toast(message);
                    }
                });
            }
        };
    }

    private void startMapDownload(int mode) {
        int n = mode == 2 ? map.downloadCountry(mapDone()) : mode == 1 ? map.downloadCorridor(mapDone()) : map.autoFill(mapDone());
        toast(n == 0 ? "\uD83D\uDDFA \u2705 \u0627\u0644\u062E\u0631\u064A\u0637\u0629 \u0645\u0648\u062C\u0648\u062F\u0629 \u0648\u0645\u062D\u0641\u0648\u0638\u0629"
                : !map.online() ? "\uD83D\uDDFA \u0645\u0627 \u0641\u064A \u0646\u062A - \u0631\u0627\u062D \u062A\u0646\u0632\u0644 \u0623\u0648\u0644 \u0645\u0627 \u064A\u0631\u062C\u0639"
                : "\uD83D\uDDFA \u2B07 \u0639\u0645 \u062A\u0646\u0632\u0644 " + n + " \u0645\u0646\u0637\u0642\u0629\u060C \u062E\u0644\u064A \u0627\u0644\u0646\u062A \u0634\u063A\u0627\u0644");
    }

    /** Every 30 s: if the unit is online, fetch whatever is missing around the car and around the saved places. */
    private final Runnable mapTick = new Runnable() {
        public void run() {
            if (!map.busy() && map.online()) map.autoFill(mapDone());
            handler.postDelayed(this, 30000);
        }
    };

    // ---------------------------------------------------------------- pins and saved places

    private List<String[]> loadPlaces() {
        List<String[]> list = new ArrayList<String[]>();
        for (String line : prefs.getString("places", "").split("\n")) {
            String[] f = line.split("\t");
            if (f.length == 3) list.add(f);
        }
        return list;
    }

    private void storePlaces(List<String[]> list) {
        StringBuilder sb = new StringBuilder();
        for (String[] f : list) sb.append(f[0]).append('\t').append(f[1]).append('\t').append(f[2]).append('\n');
        prefs.edit().putString("places", sb.toString()).apply();
        syncPlaces();
    }

    private void syncPlaces() {
        List<String> names = new ArrayList<String>();
        List<double[]> pos = new ArrayList<double[]>();
        for (String[] f : loadPlaces()) {
            try {
                pos.add(new double[]{Double.parseDouble(f[1]), Double.parseDouble(f[2])});
                names.add(f[0]);
            } catch (NumberFormatException ignored) {
            }
        }
        map.setPlaces(names, pos);
    }

    private void showPin(double lat, double lon) {
        pinAt = new double[]{lat, lon};
        pinLabel.setText(String.format(Locale.US, "\uD83D\uDCCD %.4f, %.4f", lat, lon));
        pinBar.setVisibility(View.VISIBLE);
    }

    private void hidePin() {
        pinAt = null;
        map.clearPin();
        pinBar.setVisibility(View.GONE);
    }

    /** Names the place and keeps the roads around it on the unit; they download now or as soon as there is internet. */
    private void savePlace(final double lat, final double lon) {
        final EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setText("\u0645\u0643\u0627\u0646 " + (loadPlaces().size() + 1));
        name.selectAll();
        new AlertDialog.Builder(this)
                .setTitle("\uD83D\uDCBE")
                .setView(name)
                .setNegativeButton("\u2716", null)
                .setPositiveButton("\uD83D\uDCBE", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        String n = name.getText().toString().replaceAll("[\\t\\n]", " ").trim();
                        if (n.length() == 0) n = "\u0645\u0643\u0627\u0646";
                        List<String[]> list = loadPlaces();
                        list.add(new String[]{n, String.valueOf(lat), String.valueOf(lon)});
                        storePlaces(list);
                        hidePin();
                        int missing = map.autoFill(mapDone());
                        toast(missing == 0 ? "\uD83D\uDCBE \u2705 \u0627\u0646\u062D\u0641\u0638 \u0648\u0627\u0644\u062E\u0631\u064A\u0637\u0629 \u0645\u0648\u062C\u0648\u062F\u0629"
                                : map.online() ? "\uD83D\uDCBE \u0627\u0646\u062D\u0641\u0638\u060C \u0639\u0645 \u062A\u0646\u0632\u0644 \u0627\u0644\u0645\u0646\u0637\u0642\u0629"
                                : "\uD83D\uDCBE \u0627\u0646\u062D\u0641\u0638\u060C \u0627\u0644\u0645\u0646\u0637\u0642\u0629 \u0631\u0627\u062D \u062A\u0646\u0632\u0644 \u0644\u0645\u0627 \u064A\u0631\u062C\u0639 \u0627\u0644\u0646\u062A");
                    }
                })
                .show();
    }

    /** The saved places; the first entry saves the part of the map that is on screen. */
    private void placesList() {
        final List<String[]> list = loadPlaces();
        String[] items = new String[list.size() + 1];
        items[0] = "\u2795 \u062D\u0641\u0638 \u0627\u0644\u0645\u0646\u0637\u0642\u0629 \u0627\u0644\u0644\u064A \u0639\u0627\u0644\u0634\u0627\u0634\u0629";
        for (int i = 0; i < list.size(); i++) items[i + 1] = "\uD83D\uDCCC " + list.get(i)[0];
        new AlertDialog.Builder(this)
                .setTitle("\uD83D\uDCCC")
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) savePlace(map.centerLat(), map.centerLon());
                        else placeMenu(which - 1);
                    }
                })
                .setNegativeButton("\u2716", null)
                .show();
    }

    private void placeMenu(final int index) {
        final List<String[]> list = loadPlaces();
        if (index < 0 || index >= list.size()) return;
        final String[] f = list.get(index);
        new AlertDialog.Builder(this)
                .setTitle("\uD83D\uDCCC " + f[0])
                .setItems(new String[]{"\uD83D\uDCCD \u0631\u0648\u062D \u0639\u0644\u064A\u0647", "\u27A4 \u0648\u062C\u0651\u0647\u0646\u064A \u0644\u0647\u0648\u0646",
                        "\uD83D\uDDD1 \u0634\u064A\u0644\u0647"}, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        double lat = Double.parseDouble(f[1]), lon = Double.parseDouble(f[2]);
                        if (which == 0) {
                            map.jumpTo(lat, lon);
                        } else if (which == 1) {
                            setDestination(lat, lon, f[0]);
                            navigate();
                        } else {
                            list.remove(index);
                            storePlaces(list);
                        }
                    }
                })
                .setNegativeButton("\u2716", null)
                .show();
    }
}
