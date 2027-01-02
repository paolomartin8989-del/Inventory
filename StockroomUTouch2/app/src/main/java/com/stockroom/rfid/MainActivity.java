package com.stockroom.rfid;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.seuic.scankey.IKeyEventCallback;
import com.seuic.scankey.ScanKeyService;

import org.json.JSONObject;
import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private static final int GOLD = Color.rgb(255, 199, 0);
    private static final int GOLD_DARK = Color.rgb(151, 108, 0);
    private static final int DARK = Color.rgb(20, 20, 20);
    private static final int MUTED = Color.rgb(104, 104, 104);
    private static final int LINE = Color.rgb(226, 223, 214);
    private static final String SETUP_USERNAME = "qwerty";
    private static final String SETUP_PASSWORD = "1234567890";
    private static final int FIND_FEEDBACK_INTERVAL_MS = 100;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LinkedHashSet<String> scanned = new LinkedHashSet<>();
    private final LinkedHashSet<String> observedSetupTags = new LinkedHashSet<>();
    private final Map<String, TagMap> mappings = new HashMap<>();
    private final List<SkuEntry> catalog = new ArrayList<>();
    private final List<SearchTarget> recentSearches = new ArrayList<>();
    private final Map<String, Integer> currentRssiByEpc = new HashMap<>();
    private UhfBridge uhf;
    private ScanKeyService scanKeys;
    private IKeyEventCallback keyCallback;
    private boolean scanning = false;
    private boolean setupMode = false;
    private boolean searchMode = false;
    private boolean triggerHeld = false;
    private final LinkedHashSet<String> pendingTags = new LinkedHashSet<>();
    private LinearLayout root, page, results, setupPanel, searchChoices;
    private TextView status, metrics, setupTag, setupEpcList, signalArrow, signalLevel, searchModeLabel;
    private EditText groupInput, skuInput, searchTarget;
    private Spinner groupSpinner, skuSpinner, searchTypeSpinner, searchGroupSpinner, searchSkuSpinner, wipeTagSpinner, setupScanModeSpinner;
    private Spinner stockScopeSpinner, stockGroupSpinner, stockSkuSpinner;
    private Button scanButton, setupTab, inventoryTab, searchTab, setupWriteButton, setupClearButton, setupRescanButton, setupImportButton, setupWipeButton, setupDeleteSkuButton, setupDeleteGroupButton;
    private Button setupLogoutButton;
    private static final int IMPORT_CSV_REQUEST = 73;
    private SensorManager sensorManager;
    private Sensor rotationSensor;
    private SensorEventListener compassListener;
    private float currentHeading = Float.NaN, bestHeading = Float.NaN;
    private int bestTargetRssi = Integer.MIN_VALUE, currentTargetRssi = Integer.MIN_VALUE;
    private long lastBeepAt = 0;
    private SoundPool findSoundPool;
    private int findSoundId;
    private boolean findSoundLoaded;
    private ToneGenerator findToneGenerator;

    private final Runnable poller = new Runnable() {
        @Override public void run() {
            if (!scanning) return;
            readCurrentTags();
            if (setupMode && isSingleSetupScan() && !scanned.isEmpty()) {
                stopScan();
                return;
            }
            renderResults();
            if (searchMode) playSearchFeedback();
            handler.postDelayed(this, 50);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        getWindow().setStatusBarColor(Color.WHITE);
        getWindow().setNavigationBarColor(Color.WHITE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        loadMappings();
        loadRecentSearches();
        buildUi();
        initFindSound();
        initReader();
        registerTrigger();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(18), dp(20), dp(24));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(dp(20), dp(18) + insets.getSystemWindowInsetTop(), dp(20), dp(24) + insets.getSystemWindowInsetBottom());
            return insets;
        });
        root.setBackgroundColor(Color.WHITE);
        scroll.addView(root);
        setContentView(scroll);

        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setImageBitmap(loadBrandLogo());
        brandRow.addView(logo, lp(42, 42));
        TextView brand = text("PIXIES MOTOSUPPLY", 14, DARK, true);
        brand.setLetterSpacing(.06f);
        LinearLayout.LayoutParams brandLp = lp(-1, -2); brandLp.leftMargin = dp(9); brandRow.addView(brand, brandLp);
        root.addView(brandRow, lp(-1, dp(46)));
        TextView title = text("INVENTORY", 27, DARK, true);
        LinearLayout.LayoutParams titleLp = lp(-1, -2); titleLp.topMargin = dp(8); root.addView(title, titleLp);
        status = text("RFID Scanner Status: CONNECTING…", 12, MUTED, false);
        LinearLayout.LayoutParams stLp = lp(-1, -2); stLp.topMargin = dp(5); root.addView(status, stLp);

        LinearLayout tabs = new LinearLayout(this); tabs.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tabLp = lp(-1, -2); tabLp.topMargin = dp(20); root.addView(tabs, tabLp);
        inventoryTab = button("COUNT", true); searchTab = button("HANAPIN", false); setupTab = button("SETUP", false);
        LinearLayout.LayoutParams first = new LinearLayout.LayoutParams(0, dp(42), 1); first.rightMargin = dp(4); tabs.addView(inventoryTab, first);
        LinearLayout.LayoutParams middle = new LinearLayout.LayoutParams(0, dp(42), 1); middle.leftMargin = dp(4); middle.rightMargin = dp(4); tabs.addView(searchTab, middle);
        LinearLayout.LayoutParams last = new LinearLayout.LayoutParams(0, dp(42), 1); last.leftMargin = dp(4); tabs.addView(setupTab, last);
        inventoryTab.setOnClickListener(v -> showInventory()); searchTab.setOnClickListener(v -> showSearch()); setupTab.setOnClickListener(v -> showSetup());

        page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams pageLp = lp(-1, -2); pageLp.topMargin = dp(12); root.addView(page, pageLp);
        showInventory();
    }

    private void showInventory() {
        if (scanning) stopScan();
        setupMode = false; searchMode = false; styleTab(inventoryTab, true); styleTab(searchTab, false); styleTab(setupTab, false); page.removeAllViews();
        cardHeading(page, "STOCK COUNT", "Piliin kung lahat, isang group, o isang SKU lang ang bibilangin.");
        LinearLayout filterPanel = new LinearLayout(this); filterPanel.setOrientation(LinearLayout.VERTICAL); filterPanel.setPadding(dp(14), dp(13), dp(14), dp(13)); decorate(filterPanel, Color.WHITE, LINE, 13);
        LinearLayout.LayoutParams filterLp = lp(-1, -2); filterLp.topMargin = dp(11); page.addView(filterPanel, filterLp);
        label(filterPanel, "COUNT");
        stockScopeSpinner = spinner(new String[] {"ALL STOCKS", "GROUP", "SKU"}); filterPanel.addView(stockScopeSpinner, lp(-1, dp(46)));
        gap(filterPanel, 8); label(filterPanel, "PILIIN ANG GROUP");
        stockGroupSpinner = spinner(inventoryGroupOptions()); filterPanel.addView(stockGroupSpinner, lp(-1, dp(46)));
        stockGroupSpinner.setVisibility(View.GONE);
        gap(filterPanel, 8); label(filterPanel, "PILIIN ANG SKU");
        stockSkuSpinner = new Spinner(this);
        ArrayAdapter<StockSkuOption> stockSkuAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, stockSkuOptions());
        stockSkuAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        stockSkuSpinner.setAdapter(stockSkuAdapter); filterPanel.addView(stockSkuSpinner, lp(-1, dp(46)));
        stockSkuSpinner.setVisibility(View.GONE);
        stockScopeSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                stockGroupSpinner.setVisibility(position == 1 ? View.VISIBLE : View.GONE);
                stockSkuSpinner.setVisibility(position == 2 ? View.VISIBLE : View.GONE);
                renderResults();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        stockGroupSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) { renderResults(); }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        stockSkuSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) { renderResults(); }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        metrics = text("0 tag ang nabasa", 12, MUTED, false);
        addCard(page, metrics);
        scanButton = button("SCAN", true);
        LinearLayout.LayoutParams scanLp = lp(-1, dp(50)); scanLp.topMargin = dp(12); page.addView(scanButton, scanLp);
        scanButton.setOnClickListener(v -> { if (scanning) stopScan(); else startScan(); });
        results = new LinearLayout(this); results.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams resultLp = lp(-1, -2); resultLp.topMargin = dp(12); page.addView(results, resultLp);
        renderResults();
        TextView hint = text("Sasalain ng napiling Group o SKU ang bilang na ipapakita. Puwede ring pindutin ang trigger ng UTouch 2 para magsimula at huminto sa pag-scan.", 11, MUTED, false);
        LinearLayout.LayoutParams hintLp = lp(-1, -2); hintLp.topMargin = dp(12); page.addView(hint, hintLp);
    }

    private void showSearch() {
        if (scanning) stopScan();
        setupMode = false; searchMode = true; styleTab(inventoryTab, false); styleTab(searchTab, true); styleTab(setupTab, false); page.removeAllViews();
        cardHeading(page, "ITEM", "Piliin ang SKU o EPC TAG, saka pindutin ang SEARCH para hanapin.");
        LinearLayout searchPanel = new LinearLayout(this); searchPanel.setOrientation(LinearLayout.VERTICAL); searchPanel.setPadding(dp(15), dp(15), dp(15), dp(15)); decorate(searchPanel, Color.WHITE, LINE, 14);
        LinearLayout.LayoutParams panelLp = lp(-1, -2); panelLp.topMargin = dp(11); page.addView(searchPanel, panelLp);
        label(searchPanel, "HANAPIN GAMIT ANG");
        searchTypeSpinner = spinner(new String[] {"SKU", "EPC TAG"}); searchPanel.addView(searchTypeSpinner, lp(-1, dp(46)));
        gap(searchPanel, 10);
        searchModeLabel = text("SKU", 10, MUTED, true); searchPanel.addView(searchModeLabel);
        LinearLayout searchSkuFields = new LinearLayout(this); searchSkuFields.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams searchFieldsLp = lp(-1, -2); searchFieldsLp.topMargin = dp(5); searchPanel.addView(searchSkuFields, searchFieldsLp);
        searchSkuFields.addView(spinnerLabel("GROUP"));
        searchGroupSpinner = spinner(searchGroupOptions()); searchSkuFields.addView(searchGroupSpinner, lp(-1, dp(46)));
        gap(searchSkuFields, 8); searchSkuFields.addView(spinnerLabel("SKU"));
        searchSkuSpinner = spinner(searchSkuOptionsForGroup(selectedSearchGroup())); searchSkuFields.addView(searchSkuSpinner, lp(-1, dp(46)));
        searchTarget = input("EPC TAG"); searchPanel.addView(searchTarget, lp(-1, dp(48)));
        searchTarget.setVisibility(View.GONE);
        searchChoices = new LinearLayout(this); searchChoices.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams choicesLp = lp(-1, -2); choicesLp.topMargin = dp(8); page.addView(searchChoices, choicesLp);
        searchTypeSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                boolean skuMode = position == 0;
                searchModeLabel.setText(skuMode ? "SKU" : "EPC");
                searchSkuFields.setVisibility(skuMode ? View.VISIBLE : View.GONE);
                searchTarget.setVisibility(skuMode ? View.GONE : View.VISIBLE);
                searchTarget.setHint("Ilagay o i-paste ang EPC TAG number");
                searchTarget.setText(""); resetFindFeedback(); renderSearchChoices();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        searchGroupSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                refreshSearchSkuOptions(null); resetFindFeedback();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        searchSkuSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) { resetFindFeedback(); }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        searchTarget.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { renderSearchChoices(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        renderSearchChoices();
        metrics = text("Handa nang maghanap", 12, MUTED, false);
        addCard(page, metrics);
        LinearLayout signalCard = new LinearLayout(this); signalCard.setGravity(Gravity.CENTER_VERTICAL); signalCard.setOrientation(LinearLayout.HORIZONTAL); signalCard.setPadding(dp(14), dp(10), dp(14), dp(10)); decorate(signalCard, Color.WHITE, LINE, 12);
        LinearLayout.LayoutParams signalLp = lp(-1, dp(86)); signalLp.topMargin = dp(10); page.addView(signalCard, signalLp);
        signalArrow = text("↑", 46, GOLD_DARK, true); signalArrow.setGravity(Gravity.CENTER); signalCard.addView(signalArrow, lp(62, -1));
        signalLevel = text("Signal guide\nHanda nang maghanap", 13, MUTED, false); LinearLayout.LayoutParams signalTextLp = new LinearLayout.LayoutParams(0, -2, 1); signalTextLp.leftMargin = dp(10); signalCard.addView(signalLevel, signalTextLp);
        scanButton = button("SEARCH", true);
        LinearLayout.LayoutParams scanLp = lp(-1, dp(50)); scanLp.topMargin = dp(10); page.addView(scanButton, scanLp);
        scanButton.setOnClickListener(v -> { if (scanning) stopScan(); else startScan(); });
        Button soundTestButton = button("SOUND", false);
        LinearLayout.LayoutParams soundTestLp = lp(-1, dp(42)); soundTestLp.topMargin = dp(7); page.addView(soundTestButton, soundTestLp);
        soundTestButton.setOnClickListener(v -> playSoundPreview());
        results = new LinearLayout(this); results.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams resultLp = lp(-1, -2); resultLp.topMargin = dp(12); page.addView(results, resultLp);
        renderResults();
        TextView hint = text("Kapag may nadetect na RFID TAG, sundan ang tunog at arrow para mahanap ang item.", 11, MUTED, false);
        LinearLayout.LayoutParams hintLp = lp(-1, -2); hintLp.topMargin = dp(12); page.addView(hint, hintLp);
    }

    private void showSetup() {
        if (!hasSetupAccess()) { showSetupLoginDialog(); return; }
        if (scanning) stopScan();
        setupMode = true; searchMode = false; styleTab(inventoryTab, false); styleTab(searchTab, false); styleTab(setupTab, true); page.removeAllViews();
        cardHeading(page, "RFID STICKERS", "Pumili ng group at SKU, saka i-scan ang isa o maraming sticker.");
        setupLogoutButton = button("LOG OUT", false);
        LinearLayout.LayoutParams logoutLp = lp(-1, dp(40)); logoutLp.topMargin = dp(9); page.addView(setupLogoutButton, logoutLp);
        setupLogoutButton.setOnClickListener(v -> {
            getSharedPreferences("stockroom", MODE_PRIVATE).edit().putBoolean("setup_logged_in", false).apply();
            setupMode = false;
            toast("Na-log out sa SETUP.");
            showInventory();
        });
        setupImportButton = button("IMPORT CSV", false);
        LinearLayout.LayoutParams importLp = lp(-1, dp(44)); importLp.topMargin = dp(11); page.addView(setupImportButton, importLp);
        setupImportButton.setOnClickListener(v -> openCatalogCsvPicker());
        setupPanel = new LinearLayout(this); setupPanel.setOrientation(LinearLayout.VERTICAL); setupPanel.setPadding(dp(15), dp(15), dp(15), dp(15));
        decorate(setupPanel, Color.WHITE, LINE, 14);
        LinearLayout.LayoutParams p = lp(-1, -2); p.topMargin = dp(11); page.addView(setupPanel, p);
        label(setupPanel, "GROUP"); groupSpinner = spinner(groupOptions()); setupPanel.addView(groupSpinner, lp(-1, dp(46)));
        groupInput = input("Pangalan ng bagong group"); LinearLayout.LayoutParams newGroupLp = lp(-1, dp(46)); newGroupLp.topMargin = dp(7); setupPanel.addView(groupInput, newGroupLp);
        groupInput.setVisibility(isNewGroupSelected() ? View.VISIBLE : View.GONE);
        gap(setupPanel, 10); label(setupPanel, "SKU");
        skuSpinner = spinner(skuOptionsForGroup(selectedGroup())); setupPanel.addView(skuSpinner, lp(-1, dp(46)));
        skuInput = input("Pangalan ng bagong SKU"); LinearLayout.LayoutParams skuInputLp = lp(-1, dp(46)); skuInputLp.topMargin = dp(7); setupPanel.addView(skuInput, skuInputLp);
        skuInput.setVisibility(isNewSkuSelected() ? View.VISIBLE : View.GONE);
        groupSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                groupInput.setVisibility(isNewGroupSelected() ? View.VISIBLE : View.GONE);
                if (skuInput != null) skuInput.setText("");
                refreshSkuOptions(null);
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        skuSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                skuInput.setVisibility(isNewSkuSelected() ? View.VISIBLE : View.GONE);
                refreshDeleteButtons();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        LinearLayout deleteActions = new LinearLayout(this); deleteActions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams deleteActionsLp = lp(-1, dp(42)); deleteActionsLp.topMargin = dp(8); setupPanel.addView(deleteActions, deleteActionsLp);
        setupDeleteSkuButton = button("Delete SKU", false); LinearLayout.LayoutParams deleteSkuLp = new LinearLayout.LayoutParams(0, -1, 1); deleteSkuLp.rightMargin = dp(4); deleteActions.addView(setupDeleteSkuButton, deleteSkuLp);
        setupDeleteGroupButton = button("Delete Group", false); LinearLayout.LayoutParams deleteGroupLp = new LinearLayout.LayoutParams(0, -1, 1); deleteGroupLp.leftMargin = dp(4); deleteActions.addView(setupDeleteGroupButton, deleteGroupLp);
        setupDeleteSkuButton.setOnClickListener(v -> confirmDeleteSelectedSku());
        setupDeleteGroupButton.setOnClickListener(v -> confirmDeleteSelectedGroup());
        gap(setupPanel, 10); label(setupPanel, "SCAN MODE");
        setupScanModeSpinner = spinner(new String[] {"MULTIPLE", "SINGLE"});
        LinearLayout.LayoutParams scanModeLp = lp(-1, dp(46)); scanModeLp.topMargin = dp(5); setupPanel.addView(setupScanModeSpinner, scanModeLp);
        TextView scanModeHint = text("MULTIPLE scans many stickers. SINGLE stops after the first tag.", 10, MUTED, false);
        LinearLayout.LayoutParams scanModeHintLp = lp(-1, -2); scanModeHintLp.topMargin = dp(5); setupPanel.addView(scanModeHint, scanModeHintLp);
        Button pick = button("SCAN", false); scanButton = pick; LinearLayout.LayoutParams pickLp = lp(-1, dp(46)); pickLp.topMargin = dp(14); setupPanel.addView(pick, pickLp);
        setupTag = text(setupSummary(), 12, MUTED, true); LinearLayout.LayoutParams tagLp = lp(-1, -2); tagLp.topMargin = dp(11); setupPanel.addView(setupTag, tagLp);
        setupEpcList = text(setupEpcSummary(), 11, DARK, false); LinearLayout.LayoutParams epcLp = lp(-1, -2); epcLp.topMargin = dp(7); setupPanel.addView(setupEpcList, epcLp);
        label(setupPanel, "EPC TAG");
        wipeTagSpinner = spinner(wipeTagOptions()); LinearLayout.LayoutParams wipeSpinnerLp = lp(-1, dp(46)); wipeSpinnerLp.topMargin = dp(5); setupPanel.addView(wipeTagSpinner, wipeSpinnerLp);
        setupClearButton = button("CLEAR", false); LinearLayout.LayoutParams clearLp = lp(-1, dp(42)); clearLp.topMargin = dp(10); setupPanel.addView(setupClearButton, clearLp);
        setupWipeButton = button("WIPE", false); LinearLayout.LayoutParams wipeLp = lp(-1, dp(44)); wipeLp.topMargin = dp(8); setupPanel.addView(setupWipeButton, wipeLp);
        setupWriteButton = button("WRITE", true); LinearLayout.LayoutParams writeLp = lp(-1, dp(48)); writeLp.topMargin = dp(14); setupPanel.addView(setupWriteButton, writeLp);
        setupWriteButton.setEnabled(!pendingTags.isEmpty());
        setupClearButton.setEnabled(!observedSetupTags.isEmpty() || !pendingTags.isEmpty());
        setupWipeButton.setEnabled(!observedSetupTags.isEmpty());
        pick.setOnClickListener(v -> { if (scanning) stopScan(); else startScan(); }); setupWriteButton.setOnClickListener(v -> writeAndSave());
        setupClearButton.setOnClickListener(v -> clearSetupTags()); setupWipeButton.setOnClickListener(v -> confirmWipeSelectedTag());
        refreshDeleteButtons();
        TextView note = text("CSV columns: Group,SKU. I-save bilang CSV UTF-8 mula sa Google Sheets o Excel. Ang WIPE ay nag-aalis lang ng SKU link; hindi binabago ang EPC TAG number.", 11, MUTED, false);
        LinearLayout.LayoutParams noteLp = lp(-1, -2); noteLp.topMargin = dp(14); page.addView(note, noteLp);
    }

    private boolean hasSetupAccess() {
        return getSharedPreferences("stockroom", MODE_PRIVATE).getBoolean("setup_logged_in", false);
    }

    private void showSetupLoginDialog() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(4));
        TextView userLabel = text("USERNAME", 10, MUTED, true);
        form.addView(userLabel);
        EditText username = input("Username");
        LinearLayout.LayoutParams usernameLp = lp(-1, dp(48)); usernameLp.topMargin = dp(5); form.addView(username, usernameLp);
        TextView passwordLabel = text("PASSWORD", 10, MUTED, true);
        LinearLayout.LayoutParams passwordLabelLp = lp(-1, -2); passwordLabelLp.topMargin = dp(12); form.addView(passwordLabel, passwordLabelLp);
        EditText password = input("Password");
        password.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout.LayoutParams passwordLp = lp(-1, dp(48)); passwordLp.topMargin = dp(5); form.addView(password, passwordLp);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("SETUP LOGIN")
                .setView(form)
                .setNegativeButton("CANCEL", (d, which) -> { })
                .setPositiveButton("LOG IN", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (SETUP_USERNAME.equals(username.getText().toString().trim())
                    && SETUP_PASSWORD.equals(password.getText().toString())) {
                getSharedPreferences("stockroom", MODE_PRIVATE).edit().putBoolean("setup_logged_in", true).apply();
                dialog.dismiss();
                showSetup();
            } else {
                password.setText("");
                password.setError("Mali ang username o password.");
            }
        }));
        dialog.show();
    }

    private void initReader() {
        try {
            uhf = new UhfBridge(this);
            status.setText("RFID Scanner Status: READY"); status.setTextColor(GOLD_DARK);
        } catch (Exception e) {
            status.setText("RFID Scanner Status: NOT READY");
            status.setTextColor(Color.rgb(176, 78, 49));
            toast("Hindi makita ang UTouch 2 UHF service. Tingnan kung naka-enable ang RFID service.");
        }
    }

    private void registerTrigger() {
        try {
            scanKeys = ScanKeyService.getInstance();
            keyCallback = new IKeyEventCallback.Stub() {
                @Override public void onKeyDown(int code) {
                    if (!triggerHeld && (code == 248 || code == 249 || code == 250)) {
                        triggerHeld = true; runOnUiThread(() -> { if (!scanning) startScan(); });
                    }
                }
                @Override public void onKeyUp(int code) {
                    if (code == 248 || code == 249 || code == 250) {
                        triggerHeld = false; runOnUiThread(() -> { if (scanning) stopScan(); });
                    }
                }
            };
            scanKeys.registerCallback(keyCallback, "248,249,250");
        } catch (Throwable e) {
            // The app can still scan with its on-screen button if the firmware has no ScanKey service.
        }
    }

    private void startScan() {
        if (uhf == null) { toast("Hindi konektado ang UHF reader."); return; }
        if (scanning) return;
        if (setupMode && isSingleSetupScan() && !pendingTags.isEmpty()) {
            toast("Pindutin muna ang WRITE para i-link ang nag-iisang tag bago mag-scan ulit.");
            return;
        }
        if (searchMode && !validateSearchTarget()) return;
        if (searchMode) rememberSearchTarget(new SearchTarget(searchTypeSpinner.getSelectedItemPosition(), currentSearchTarget(), selectedSearchGroup()));
        scanned.clear();
        currentRssiByEpc.clear(); currentTargetRssi = Integer.MIN_VALUE; lastBeepAt = 0;
        if (searchMode) { bestTargetRssi = Integer.MIN_VALUE; bestHeading = Float.NaN; startCompass(); }
        try {
            if (searchMode) initFindSound();
            if (!uhf.start()) { stopCompass(); toast("Hindi nasimulan ang RFID scan."); return; }
            scanning = true;
            if (scanButton != null) scanButton.setText(setupMode ? "STOP SCAN" : (searchMode ? "STOP SEARCH" : "STOP SCAN"));
            if (metrics != null && !setupMode) metrics.setText(searchMode ? "Naghahanap ng mga sticker…" : "Nagbabasa ng RFID tags…");
            if (searchMode) updateFindDisplay();
            handler.post(poller);
        } catch (Exception e) { stopCompass(); toast("RFID scan error: " + safeMessage(e)); }
    }

    private void stopScan() {
        if (!scanning) return;
        try { uhf.stop(); readCurrentTags(); } catch (Exception e) { toast("Hindi malinis na nahinto ang scan."); }
        scanning = false; handler.removeCallbacks(poller);
        if (searchMode) stopCompass();
        if (scanButton != null) scanButton.setText(searchMode ? "SEARCH" : "SCAN");
        renderResults();
        if (setupMode) {
            if (scanned.isEmpty()) toast("Walang tag na nabasa. Ilapit ang sticker at subukan ulit.");
            else {
                observedSetupTags.addAll(scanned);
                for (String epc : scanned) if (!mappings.containsKey(epc)) pendingTags.add(epc);
                refreshSetupTagUi();
                if (pendingTags.isEmpty()) toast("Nabasa ang mga tag pero naka-link na ang lahat.");
                else toast(pendingTags.size() + " sticker ang handa nang i-link sa SKU.");
            }
        } else if (searchMode) toast(scanned.size() + " sticker ang nadetect ngayon.");
        else toast(scanned.size() + " natatanging tag ang nabasa.");
    }

    private void readCurrentTags() {
        if (uhf == null) return;
        try {
            List<DetectedTag> found = uhf.detectedTags();
            if (searchMode) {
                scanned.clear(); currentRssiByEpc.clear(); currentTargetRssi = Integer.MIN_VALUE;
                for (DetectedTag tag : found) {
                    if (!matchesSearchTarget(tag.epc)) continue;
                    scanned.add(tag.epc);
                    if (tag.rssi != null) {
                        currentRssiByEpc.put(tag.epc, tag.rssi);
                        if (isStrongerSignal(tag.rssi, currentTargetRssi)) {
                            currentTargetRssi = tag.rssi;
                            if (isStrongerSignal(tag.rssi, bestTargetRssi)) {
                                bestTargetRssi = tag.rssi;
                                if (!Float.isNaN(currentHeading)) bestHeading = currentHeading;
                            }
                        }
                    } else if (Float.isNaN(bestHeading) && !Float.isNaN(currentHeading)) bestHeading = currentHeading;
                }
                updateFindDisplay();
            } else if (setupMode) {
                if (isSingleSetupScan()) {
                    if (scanned.isEmpty() && !found.isEmpty()) scanned.add(found.get(0).epc);
                } else {
                    for (DetectedTag tag : found) scanned.add(tag.epc);
                }
            } else {
                for (DetectedTag tag : found) scanned.add(tag.epc);
            }
        } catch (Exception ignored) { }
    }

    private boolean isSingleSetupScan() {
        return setupScanModeSpinner != null && setupScanModeSpinner.getSelectedItemPosition() == 1;
    }

    private void renderResults() {
        if (results == null) return;
        results.removeAllViews();
        if (searchMode) { renderSearchResults(); return; }
        Map<String, Map<String, Integer>> counts = new HashMap<>();
        Map<String, String> groupLabels = new HashMap<>();
        Map<String, Map<String, String>> skuLabels = new HashMap<>();
        int unlinked = 0, matchedTags = 0;
        int filterMode = stockScopeSpinner == null ? 0 : stockScopeSpinner.getSelectedItemPosition();
        for (String epc : scanned) {
            TagMap m = mappings.get(epc);
            if (m == null) { if (filterMode == 0) unlinked++; continue; }
            if (!matchesInventoryFilter(m, filterMode)) continue;
            matchedTags++;
            String groupKey = normaliseGroup(m.group), skuKey = normaliseSku(m.sku);
            if (!groupLabels.containsKey(groupKey)) groupLabels.put(groupKey, m.group);
            if (!counts.containsKey(groupKey)) counts.put(groupKey, new HashMap<>());
            Map<String, Integer> bySku = counts.get(groupKey);
            bySku.put(skuKey, bySku.containsKey(skuKey) ? bySku.get(skuKey) + 1 : 1);
            if (!skuLabels.containsKey(groupKey)) skuLabels.put(groupKey, new HashMap<>());
            if (!skuLabels.get(groupKey).containsKey(skuKey)) skuLabels.get(groupKey).put(skuKey, m.sku);
        }
        if (metrics != null && !setupMode) {
            metrics.setText(filterMode == 0
                    ? scanned.size() + " natatanging tag ang nabasa"
                    : matchedTags + " tag ang tugma sa pinili  •  " + scanned.size() + " ang nabasa lahat");
        }
        if (scanned.isEmpty()) {
            TextView empty = text("Wala pang scan. Pindutin ang scan button o ang trigger ng reader.", 12, MUTED, false);
            addCard(results, empty); return;
        }
        if (counts.isEmpty()) {
            String message = filterMode == 0
                    ? "Wala pang naka-link na tag sa mga nabasa." + (unlinked > 0 ? "\n" + unlinked + " tag ang hindi pa naka-set up." : "")
                    : "Walang nabasang naka-link na tag na tugma sa napiling Group o SKU.";
            TextView empty = text(message, 12, MUTED, false);
            addCard(results, empty); return;
        }
        List<String> groups = new ArrayList<>(counts.keySet()); Collections.sort(groups);
        for (String groupKey : groups) {
            LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setPadding(dp(15), dp(13), dp(15), dp(13)); decorate(card, Color.WHITE, LINE, 13);
            LinearLayout.LayoutParams cardLp = lp(-1, -2); cardLp.bottomMargin = dp(9); results.addView(card, cardLp);
            card.addView(text(groupLabels.get(groupKey), 17, DARK, true));
            List<String> skus = new ArrayList<>(counts.get(groupKey).keySet()); Collections.sort(skus);
            for (String skuKey : skus) {
                TextView row = text(skuLabels.get(groupKey).get(skuKey) + "  —  " + counts.get(groupKey).get(skuKey) + " pcs", 14, DARK, false);
                LinearLayout.LayoutParams rowLp = lp(-1, -2); rowLp.topMargin = dp(8); card.addView(row, rowLp);
            }
        }
        if (unlinked > 0) {
            TextView pending = text(unlinked + " hindi pa naka-link na tag. Gamitin ang ‘I-set up ang tag’ para italaga ang SKU.", 11, Color.rgb(161, 102, 32), false);
            LinearLayout.LayoutParams pendingLp = lp(-1, -2); pendingLp.topMargin = dp(3); results.addView(pending, pendingLp);
        }
    }

    private void renderSearchResults() {
        String wanted = searchTarget == null ? "" : searchTarget.getText().toString().trim();
        if (metrics != null) metrics.setText(scanned.isEmpty() ? (scanning ? "Hinahanap: " + wanted : "Pumili ng SKU o EPC para hanapin") : scanned.size() + " target sticker ang nadetect ngayon");
        if (scanned.isEmpty()) {
            TextView empty = text(wanted.isEmpty() ? "Piliin kung SKU o EPC ang hahanapin, saka ilagay ang halaga." : "Wala pang nadetect na " + (searchTypeSpinner != null && searchTypeSpinner.getSelectedItemPosition() == 1 ? "EPC" : "SKU") + " “" + wanted + "”. Itutok at dahan-dahang iikot ang reader.", 12, MUTED, false);
            addCard(results, empty); return;
        }
        Map<String, Map<String, Integer>> counts = new HashMap<>();
        Map<String, String> groupLabels = new HashMap<>();
        Map<String, Map<String, String>> skuLabels = new HashMap<>();
        int unlinked = 0;
        for (String epc : scanned) {
            TagMap m = mappings.get(epc);
            if (m == null) { unlinked++; continue; }
            String groupKey = normaliseGroup(m.group), skuKey = normaliseSku(m.sku);
            if (!groupLabels.containsKey(groupKey)) groupLabels.put(groupKey, m.group);
            if (!counts.containsKey(groupKey)) counts.put(groupKey, new HashMap<>());
            Map<String, Integer> bySku = counts.get(groupKey);
            bySku.put(skuKey, bySku.containsKey(skuKey) ? bySku.get(skuKey) + 1 : 1);
            if (!skuLabels.containsKey(groupKey)) skuLabels.put(groupKey, new HashMap<>());
            if (!skuLabels.get(groupKey).containsKey(skuKey)) skuLabels.get(groupKey).put(skuKey, m.sku);
        }
        if (counts.isEmpty()) {
            TextView empty = text("Nadetect ang target EPC, pero wala itong naka-link na SKU. I-set up muna ang sticker.", 12, MUTED, false);
            addCard(results, empty); return;
        }
        List<String> groups = new ArrayList<>(counts.keySet()); Collections.sort(groups);
        for (String groupKey : groups) {
            LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setPadding(dp(15), dp(13), dp(15), dp(13)); decorate(card, Color.WHITE, LINE, 13);
            LinearLayout.LayoutParams cardLp = lp(-1, -2); cardLp.bottomMargin = dp(9); results.addView(card, cardLp);
            card.addView(text(groupLabels.get(groupKey), 17, DARK, true));
            List<String> skus = new ArrayList<>(counts.get(groupKey).keySet()); Collections.sort(skus);
            for (String skuKey : skus) {
                TextView row = text(skuLabels.get(groupKey).get(skuKey) + "  —  " + counts.get(groupKey).get(skuKey) + " target sticker ang nadetect", 14, DARK, true);
                LinearLayout.LayoutParams rowLp = lp(-1, -2); rowLp.topMargin = dp(8); card.addView(row, rowLp);
            }
            if (searchTypeSpinner != null && searchTypeSpinner.getSelectedItemPosition() == 1) {
                for (String epc : scanned) { TextView epcRow = text("EPC  " + epc, 10, MUTED, false); LinearLayout.LayoutParams epcLp = lp(-1, -2); epcLp.topMargin = dp(6); card.addView(epcRow, epcLp); }
            }
            TextView detected = text("Nadetect ngayon malapit sa RFID reader", 11, GOLD_DARK, false);
            LinearLayout.LayoutParams detectedLp = lp(-1, -2); detectedLp.topMargin = dp(9); card.addView(detected, detectedLp);
        }
        if (unlinked > 0) {
            TextView pending = text(unlinked + " nadetect na sticker ang hindi pa naka-link sa SKU.", 11, Color.rgb(161, 102, 32), false);
            LinearLayout.LayoutParams pendingLp = lp(-1, -2); pendingLp.topMargin = dp(3); results.addView(pending, pendingLp);
        }
    }

    private void renderSearchChoices() {
        if (searchChoices == null || searchTarget == null || searchTypeSpinner == null) return;
        if (searchTypeSpinner.getSelectedItemPosition() == 0) {
            searchChoices.setVisibility(View.GONE);
            return;
        }
        searchChoices.setVisibility(View.VISIBLE);
        searchChoices.removeAllViews();
        int type = searchTypeSpinner.getSelectedItemPosition();
        String query = searchTarget.getText().toString().trim();
        List<SearchTarget> candidates = new ArrayList<>();
        if (query.isEmpty()) {
            for (SearchTarget recent : recentSearches) if (recent.type == type) candidates.add(recent);
            boolean hasRecent = !candidates.isEmpty();
            if (candidates.isEmpty() && type == 0) candidates.addAll(availableSearchTargets(type));
            if (!candidates.isEmpty()) {
                TextView heading = text(hasRecent ? "RECENT SEARCHES" : "AVAILABLE SKU", 10, MUTED, true);
                LinearLayout.LayoutParams headingLp = lp(-1, -2); headingLp.bottomMargin = dp(5); searchChoices.addView(heading, headingLp);
            }
        } else {
            String normalizedQuery = type == 0 ? normaliseSku(query) : normaliseEpc(query);
            if (!normalizedQuery.isEmpty()) {
                for (SearchTarget target : availableSearchTargets(type)) {
                    String searchable = type == 0 ? normaliseSku(target.value) : normaliseEpc(target.value);
                    if (searchable.contains(normalizedQuery)) candidates.add(target);
                    if (candidates.size() >= 20) break;
                }
            }
            TextView heading = text("RESULTS  •  " + candidates.size(), 10, MUTED, true);
            LinearLayout.LayoutParams headingLp = lp(-1, -2); headingLp.bottomMargin = dp(5); searchChoices.addView(heading, headingLp);
            if (candidates.isEmpty()) {
                TextView empty = text(type == 0 ? "Walang SKU na tumutugma." : "Walang EPC na tumutugma.", 12, MUTED, false);
                addCard(searchChoices, empty); return;
            }
        }
        if (candidates.isEmpty()) {
            TextView empty = text(type == 0 ? "Wala pang naka-link na SKU." : "Ilagay ang EPC number para hanapin ang tag.", 12, MUTED, false);
            addCard(searchChoices, empty); return;
        }
        int max = query.isEmpty() ? 7 : 20;
        for (int i = 0; i < candidates.size() && i < max; i++) addSearchChoice(candidates.get(i), query);
    }

    private List<SearchTarget> availableSearchTargets(int type) {
        List<SearchTarget> targets = new ArrayList<>();
        if (type == 1) {
            List<String> epcs = new ArrayList<>(mappings.keySet());
            Collections.sort(epcs, String.CASE_INSENSITIVE_ORDER);
            for (String epc : epcs) targets.add(new SearchTarget(1, epc));
            return targets;
        }
        Map<String, SearchTarget> unique = new HashMap<>();
        for (TagMap mapping : mappings.values()) {
            String sku = mapping.sku == null ? "" : mapping.sku.trim();
            String key = normaliseSku(sku);
            if (!key.isEmpty() && !unique.containsKey(key)) unique.put(key, new SearchTarget(0, sku));
        }
        targets.addAll(unique.values());
        Collections.sort(targets, (a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.value, b.value));
        return targets;
    }

    private void addSearchChoice(SearchTarget target, String query) {
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL); row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(13), dp(9), dp(12), dp(9)); decorate(row, Color.WHITE, LINE, 11);
        LinearLayout.LayoutParams rowLp = lp(-1, -2); rowLp.bottomMargin = dp(6); searchChoices.addView(row, rowLp);
        LinearLayout details = new LinearLayout(this); details.setOrientation(LinearLayout.VERTICAL);
        row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        TextView name = text("", 14, DARK, true); name.setText(highlightSearchMatch(target.value, query)); details.addView(name);
        TextView subtitle = text(searchTargetSubtitle(target), 11, MUTED, false);
        LinearLayout.LayoutParams subLp = lp(-1, -2); subLp.topMargin = dp(3); details.addView(subtitle, subLp);
        TextView arrow = text("›", 25, MUTED, false); arrow.setGravity(Gravity.CENTER); row.addView(arrow, lp(28, dp(34)));
        row.setOnClickListener(v -> {
            searchTarget.setText(target.value);
            searchTarget.setSelection(searchTarget.length());
            rememberSearchTarget(target);
        });
    }

    private String searchTargetSubtitle(SearchTarget target) {
        if (target.type == 1) {
            TagMap mapping = mappings.get(target.value);
            if (mapping == null) return "EPC TAG";
            return "EPC TAG  •  " + mapping.sku + "  •  " + mapping.group;
        }
        Set<String> groups = new LinkedHashSet<>();
        int tagCount = 0;
        for (TagMap mapping : mappings.values()) if (normaliseSku(mapping.sku).equals(normaliseSku(target.value))) {
            groups.add(mapping.group); tagCount++;
        }
        String groupText = groups.isEmpty() ? "SKU" : android.text.TextUtils.join(", ", groups);
        return groupText + "  •  " + tagCount + " sticker";
    }

    private CharSequence highlightSearchMatch(String value, String query) {
        SpannableString styled = new SpannableString(value);
        if (query == null || query.trim().isEmpty()) return styled;
        String haystack = value.toUpperCase(Locale.US);
        String needle = query.trim().toUpperCase(Locale.US);
        if (searchTypeSpinner != null && searchTypeSpinner.getSelectedItemPosition() == 1) {
            haystack = normaliseEpc(value); needle = normaliseEpc(query);
        }
        int start = haystack.indexOf(needle);
        if (start >= 0 && needle.length() > 0 && start + needle.length() <= styled.length()) {
            styled.setSpan(new ForegroundColorSpan(GOLD_DARK), start, start + needle.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            styled.setSpan(new StyleSpan(Typeface.BOLD), start, start + needle.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return styled;
    }

    private void rememberSearchTarget(SearchTarget target) {
        if (target == null || target.value == null || target.value.trim().isEmpty()) return;
        for (int i = recentSearches.size() - 1; i >= 0; i--) {
            SearchTarget old = recentSearches.get(i);
            if (old.type == target.type && old.value.equalsIgnoreCase(target.value)
                    && old.group.equalsIgnoreCase(target.group)) recentSearches.remove(i);
        }
        recentSearches.add(0, new SearchTarget(target.type, target.value.trim(), target.group));
        while (recentSearches.size() > 7) recentSearches.remove(recentSearches.size() - 1);
        JSONArray saved = new JSONArray();
        for (SearchTarget recent : recentSearches) {
            JSONObject value = new JSONObject();
            try { value.put("type", recent.type); value.put("value", recent.value); value.put("group", recent.group); saved.put(value); } catch (Exception ignored) { }
        }
        getSharedPreferences("stockroom", MODE_PRIVATE).edit().putString("recent_searches", saved.toString()).apply();
    }

    private void loadRecentSearches() {
        try {
            JSONArray saved = new JSONArray(getSharedPreferences("stockroom", MODE_PRIVATE).getString("recent_searches", "[]"));
            for (int i = 0; i < saved.length() && recentSearches.size() < 7; i++) {
                JSONObject value = saved.getJSONObject(i);
                int type = value.optInt("type", 0);
                String target = value.optString("value", "").trim();
                if ((type == 0 || type == 1) && !target.isEmpty()) recentSearches.add(new SearchTarget(type, target, value.optString("group", "")));
            }
        } catch (Exception ignored) { }
    }

    private void writeAndSave() {
        if (scanning) stopScan();
        String group = selectedGroup();
        String sku = selectedSku();
        if (pendingTags.isEmpty()) { toast("I-scan muna ang isa o higit pang sticker."); return; }
        if (group.isEmpty() || sku.isEmpty()) { toast("Ilagay muna ang group at SKU."); return; }
        if (uhf == null) { toast("Hindi konektado ang UHF reader."); return; }
        int saved = 0;
        LinkedHashSet<String> failed = new LinkedHashSet<>();
        for (String oldEpc : new ArrayList<>(pendingTags)) {
            String newEpc = "E280" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.US);
            try {
                if (uhf.writeEpc(oldEpc, newEpc)) {
                    mappings.put(newEpc, new TagMap(group, sku, ""));
                    rememberSku(group, sku);
                    observedSetupTags.remove(oldEpc); observedSetupTags.add(newEpc);
                    saveMappings();
                    saved++;
                } else failed.add(oldEpc);
            } catch (Exception e) { failed.add(oldEpc); }
        }
        pendingTags.clear(); pendingTags.addAll(failed);
        refreshGroupOptions(group);
        refreshSkuOptions(sku);
        refreshSetupTagUi();
        if (saved > 0) toast(saved + " sticker ang na-link sa " + sku + (failed.isEmpty() ? "." : "; " + failed.size() + " ang hindi naisulat, subukan ulit."));
        else toast("Walang naisulat na tag. Ilapit ang mga sticker at subukan ulit.");
    }

    private String setupSummary() {
        if (observedSetupTags.isEmpty()) return "Wala pang EPC na na-scan.";
        return observedSetupTags.size() + (observedSetupTags.size() == 1 ? " EPC tag ang na-scan." : " EPC tags ang na-scan.") + "  " + pendingTags.size() + " ang handang i-link.";
    }

    private String setupEpcSummary() {
        if (observedSetupTags.isEmpty()) return "Pagkatapos mag-scan, lalabas dito ang EPC number ng bawat sticker.";
        StringBuilder out = new StringBuilder();
        int i = 1;
        for (String epc : observedSetupTags) {
            if (out.length() > 0) out.append('\n');
            TagMap mapped = mappings.get(epc);
            out.append(i++).append(". ").append(epc);
            if (mapped != null) out.append("  ·  naka-link: ").append(mapped.sku);
            else if (pendingTags.contains(epc)) out.append("  ·  handa i-link");
        }
        return out.toString();
    }

    private void refreshSetupTagUi() {
        if (setupTag != null) setupTag.setText(setupSummary());
        if (setupEpcList != null) setupEpcList.setText(setupEpcSummary());
        if (wipeTagSpinner != null) {
            String selected = String.valueOf(wipeTagSpinner.getSelectedItem());
            List<String> options = wipeTagOptions();
            ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, options);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            wipeTagSpinner.setAdapter(adapter);
            int index = options.indexOf(selected);
            wipeTagSpinner.setSelection(index >= 0 ? index : 0);
        }
        if (setupWriteButton != null) setupWriteButton.setEnabled(!pendingTags.isEmpty());
        if (setupClearButton != null) setupClearButton.setEnabled(!observedSetupTags.isEmpty() || !pendingTags.isEmpty());
        if (setupWipeButton != null) setupWipeButton.setEnabled(!observedSetupTags.isEmpty());
        refreshDeleteButtons();
    }

    private List<String> wipeTagOptions() {
        List<String> options = new ArrayList<>();
        options.add("Pumili ng EPC TAG");
        options.addAll(observedSetupTags);
        return options;
    }

    private void confirmWipeSelectedTag() {
        if (scanning) stopScan();
        if (wipeTagSpinner == null || wipeTagSpinner.getSelectedItemPosition() <= 0) {
            toast("Pumili muna ng EPC TAG."); return;
        }
        String epc = String.valueOf(wipeTagSpinner.getSelectedItem());
        new AlertDialog.Builder(this)
                .setTitle("WIPE SKU LINK?")
                .setMessage("Mawawala lang ang SKU link ng " + epc + ". Mananatili ang EPC TAG number na ito sa RFID sticker.")
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("WIPE", (dialog, which) -> unlinkSkuFromTag(epc))
                .show();
    }

    private void unlinkSkuFromTag(String epc) {
        TagMap current = mappings.get(epc);
        if (current == null || current.sku.isEmpty()) {
            pendingTags.remove(epc);
            refreshSetupTagUi();
            toast("Walang naka-link na SKU. Hindi binago ang EPC TAG number.");
            return;
        }
        mappings.remove(epc);
        pendingTags.remove(epc);
        saveMappings();
        refreshSetupTagUi();
        toast("Naalis ang SKU link. Hindi binago ang EPC TAG number.");
    }

    private void confirmDeleteSelectedSku() {
        if (isNewGroupSelected() || isNewSkuSelected()) { toast("Pumili muna ng existing group at SKU."); return; }
        String group = selectedGroup();
        String sku = selectedSku();
        int linkedTags = 0;
        for (TagMap mapping : mappings.values())
            if (normaliseGroup(mapping.group).equals(normaliseGroup(group)) && normaliseSku(mapping.sku).equals(normaliseSku(sku))) linkedTags++;
        String linkedText = linkedTags == 1 ? "1 sticker" : linkedTags + " sticker";
        new AlertDialog.Builder(this)
                .setTitle("Delete SKU?")
                .setMessage("Tatanggalin ang " + sku + " sa " + group + " at aalisin ang SKU link ng " + linkedText + ". Mananatili ang EPC number ng mga sticker.")
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("DELETE SKU", (dialog, which) -> deleteSku(group, sku))
                .show();
    }

    private void deleteSku(String group, String sku) {
        String groupKey = normaliseGroup(group), skuKey = normaliseSku(sku);
        catalog.removeIf(entry -> normaliseGroup(entry.group).equals(groupKey) && normaliseSku(entry.sku).equals(skuKey));
        int removedTags = removeMappingsFor(groupKey, skuKey);
        if (skuInput != null) skuInput.setText("");
        refreshGroupOptions(group);
        refreshSkuOptions(null);
        refreshSetupTagUi();
        toast("Na-delete ang SKU " + sku + ". Hindi binago ang EPC number ng " + removedTags + " tag.");
    }

    private void confirmDeleteSelectedGroup() {
        if (isNewGroupSelected()) { toast("Pumili muna ng existing group."); return; }
        String group = selectedGroup();
        int skuCount = 0;
        for (SkuEntry entry : catalog) if (normaliseGroup(entry.group).equals(normaliseGroup(group))) skuCount++;
        int linkedTags = 0;
        for (TagMap mapping : mappings.values()) if (normaliseGroup(mapping.group).equals(normaliseGroup(group))) linkedTags++;
        new AlertDialog.Builder(this)
                .setTitle("Delete Group?")
                .setMessage("Tatanggalin ang " + group + ", kasama ang " + skuCount + " SKU at ang SKU link ng " + linkedTags + " sticker. Mananatili ang EPC numbers sa mga sticker.")
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("DELETE GROUP", (dialog, which) -> deleteGroup(group))
                .show();
    }

    private void deleteGroup(String group) {
        String groupKey = normaliseGroup(group);
        catalog.removeIf(entry -> normaliseGroup(entry.group).equals(groupKey));
        int removedTags = removeMappingsFor(groupKey, null);
        if (groupInput != null) groupInput.setText("");
        if (skuInput != null) skuInput.setText("");
        refreshGroupOptions("");
        refreshSkuOptions(null);
        refreshSetupTagUi();
        toast("Na-delete ang Group. Hindi binago ang EPC number ng " + removedTags + " tag.");
    }

    private int removeMappingsFor(String groupKey, String skuKey) {
        int removed = 0;
        Iterator<Map.Entry<String, TagMap>> iterator = mappings.entrySet().iterator();
        while (iterator.hasNext()) {
            TagMap mapping = iterator.next().getValue();
            if (normaliseGroup(mapping.group).equals(groupKey) && (skuKey == null || normaliseSku(mapping.sku).equals(skuKey))) {
                iterator.remove();
                removed++;
            }
        }
        saveMappings();
        return removed;
    }

    private void openCatalogCsvPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"text/csv", "text/comma-separated-values", "application/vnd.ms-excel"});
        startActivityForResult(intent, IMPORT_CSV_REQUEST);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != IMPORT_CSV_REQUEST || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        importCatalogCsv(data.getData());
    }

    private void importCatalogCsv(Uri uri) {
        int added = 0;
        try (InputStream input = getContentResolver().openInputStream(uri);
             BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line = reader.readLine();
            if (line == null) { toast("Walang laman ang CSV file."); return; }
            char delimiter = detectCsvDelimiter(line);
            List<String> header = parseCsvLine(line, delimiter);
            if (!header.isEmpty()) header.set(0, header.get(0).replace("\uFEFF", ""));
            int groupColumn = findColumn(header, "group");
            int skuColumn = findColumn(header, "sku");
            if (groupColumn < 0 || skuColumn < 0) { toast("Kailangan ng CSV columns na Group at SKU."); return; }
            while ((line = reader.readLine()) != null) {
                List<String> row = parseCsvLine(line, delimiter);
                int lastRequired = Math.max(groupColumn, skuColumn);
                if (row.size() <= lastRequired) continue;
                String group = row.get(groupColumn).trim();
                String sku = normaliseSku(row.get(skuColumn));
                if (group.isEmpty() || sku.isEmpty()) continue;
                if (rememberSku(group, sku)) added++;
            }
            saveMappings();
            String selected = selectedGroup();
            if (added > 0 && isNewGroupSelected() && (groupInput == null || groupInput.getText().toString().trim().isEmpty()) && !catalog.isEmpty())
                selected = catalog.get(catalog.size() - added).group;
            refreshGroupOptions(selected);
            refreshSkuOptions(null);
            toast(added + " bagong Group/SKU ang na-import.");
        } catch (Exception e) { toast("Hindi mabasa ang CSV: " + safeMessage(e)); }
    }

    private int findColumn(List<String> header, String name) {
        for (int i = 0; i < header.size(); i++) if (header.get(i).trim().equalsIgnoreCase(name)) return i;
        return -1;
    }

    private char detectCsvDelimiter(String line) {
        int commas = 0, semicolons = 0, tabs = 0;
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') quoted = !quoted;
            else if (!quoted && c == ',') commas++;
            else if (!quoted && c == ';') semicolons++;
            else if (!quoted && c == '\t') tabs++;
        }
        return tabs > commas && tabs >= semicolons ? '\t' : (semicolons > commas ? ';' : ',');
    }

    private List<String> parseCsvLine(String line, char delimiter) {
        List<String> values = new ArrayList<>();
        StringBuilder value = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') { value.append('"'); i++; }
                else quoted = !quoted;
            } else if (c == delimiter && !quoted) { values.add(value.toString()); value.setLength(0); }
            else value.append(c);
        }
        values.add(value.toString());
        return values;
    }

    private void clearSetupTags() {
        pendingTags.clear(); observedSetupTags.clear(); scanned.clear(); refreshSetupTagUi();
        toast("Na-clear ang listahan ng EPC. Puwede ka nang mag-scan ulit.");
    }

    private void rescanSetupTags() {
        if (scanning) return;
        clearSetupTags(); startScan();
    }

    private boolean validateSearchTarget() {
        String target = currentSearchTarget();
        if (target.isEmpty()) { toast("Pumili muna ng group at SKU, o ilagay ang EPC TAG."); return false; }
        if (searchTypeSpinner != null && searchTypeSpinner.getSelectedItemPosition() == 0) {
            String sku = normaliseSku(target);
            String group = normaliseGroup(selectedSearchGroup());
            boolean exists = false;
            for (TagMap mapping : mappings.values()) if (normaliseSku(mapping.sku).equals(sku) && normaliseGroup(mapping.group).equals(group)) { exists = true; break; }
            if (!exists) { toast("Wala pang RFID sticker na naka-link sa napiling SKU."); return false; }
        } else {
            String epc = normaliseEpc(target);
            if (epc.length() < 4 || epc.length() % 2 != 0) { toast("Hindi valid ang EPC TAG. Gumamit ng buong hex EPC."); return false; }
        }
        return true;
    }

    private boolean matchesSearchTarget(String epc) {
        String target = currentSearchTarget();
        if (target.isEmpty()) return false;
        if (searchTypeSpinner != null && searchTypeSpinner.getSelectedItemPosition() == 1) return normaliseEpc(target).equals(normaliseEpc(epc));
        TagMap mapping = mappings.get(epc);
        return mapping != null && normaliseSku(mapping.sku).equals(normaliseSku(target))
                && normaliseGroup(mapping.group).equals(normaliseGroup(selectedSearchGroup()));
    }

    private boolean isStrongerSignal(int candidate, int current) {
        if (current == Integer.MIN_VALUE) return true;
        if (candidate < 0 && current < 0) return candidate > current;
        if (candidate >= 0 && current >= 0) return candidate > current;
        return candidate < 0;
    }

    private void startCompass() {
        try {
            sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
            if (sensorManager == null) return;
            rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
            if (rotationSensor == null) return;
            compassListener = new SensorEventListener() {
                private final float[] rotation = new float[9];
                private final float[] orientation = new float[3];
                @Override public void onSensorChanged(SensorEvent event) {
                    SensorManager.getRotationMatrixFromVector(rotation, event.values);
                    SensorManager.getOrientation(rotation, orientation);
                    currentHeading = (float) Math.toDegrees(orientation[0]);
                    if (currentHeading < 0) currentHeading += 360f;
                    updateFindDisplay();
                }
                @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
            };
            sensorManager.registerListener(compassListener, rotationSensor, SensorManager.SENSOR_DELAY_GAME);
        } catch (Exception ignored) { }
    }

    private void stopCompass() {
        if (sensorManager != null && compassListener != null) sensorManager.unregisterListener(compassListener);
        compassListener = null; rotationSensor = null;
    }

    private void updateFindDisplay() {
        if (signalArrow == null || signalLevel == null) return;
        if (scanned.isEmpty()) {
            signalArrow.setRotation(0f);
            signalLevel.setText("Signal guide\nNaghihintay ng target tag");
            return;
        }
        if (!Float.isNaN(currentHeading) && !Float.isNaN(bestHeading)) {
            float relative = (bestHeading - currentHeading + 540f) % 360f - 180f;
            signalArrow.setRotation(relative);
        } else {
            signalArrow.setRotation(0f);
        }
        if (currentTargetRssi == Integer.MIN_VALUE) {
            signalLevel.setText(Float.isNaN(currentHeading)
                    ? "Nadetect ang target\nWalang RSSI/compass data mula sa reader"
                    : "Nadetect ang target\nSundin ang pinakamalakas na heading");
        } else {
            int strength = signalPercent(currentTargetRssi);
            String level = strength >= 70 ? "Malakas" : (strength >= 40 ? "Katamtaman" : "Mahina");
            signalLevel.setText("RSSI " + currentTargetRssi + "\nSignal: " + level + "  " + strength + "%");
        }
    }

    private int signalPercent(int rssi) {
        float fraction = (80f + rssiAsDbm(rssi)) / 50f;
        return Math.round(Math.max(0f, Math.min(1f, fraction)) * 100f);
    }

    private void playSearchFeedback() {
        if (!scanning || scanned.isEmpty()) {
            lastBeepAt = 0;
            return;
        }

        // Use a clearly audible floor once the selected tag is detected, then
        // increase the sound level as RSSI rises. Some UTouch builds omit RSSI
        // from getTagIDs(); those still get audible locate feedback.
        float volume = currentTargetRssi == Integer.MIN_VALUE
                ? 0.65f
                : Math.max(0f, Math.min(1f, 0.35f + (90f + rssiAsDbm(currentTargetRssi)) / 55f * 0.65f));
        if (currentTargetRssi != Integer.MIN_VALUE && rssiAsDbm(currentTargetRssi) < -90) {
            lastBeepAt = 0;
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBeepAt < FIND_FEEDBACK_INTERVAL_MS) return;
        if (!playLocateSound(volume)) return;
        lastBeepAt = now;
    }

    private void playSoundPreview() {
        initFindSound();
        if (playLocateSound(1f)) toast("Sinusubukan ang tunog.");
        else toast("Hindi makapagpatugtog ng tunog. Tingnan ang media volume ng device.");
    }

    private boolean playLocateSound(float volume) {
        if (findSoundLoaded && findSoundPool != null) {
            int stream = findSoundPool.play(findSoundId, volume, volume, 1, 0, 1f);
            if (stream != 0) return true;
        }
        if (findToneGenerator != null) {
            return findToneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 80);
        }
        return false;
    }

    private int rssiAsDbm(int rssi) {
        return rssi > 0 ? -rssi : rssi;
    }

    private void initFindSound() {
        if (findSoundPool != null) return;
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        findSoundPool = new SoundPool.Builder()
                .setAudioAttributes(attributes)
                .setMaxStreams(8)
                .build();
        findSoundPool.setOnLoadCompleteListener((pool, sampleId, status) -> {
            if (status == 0) findSoundLoaded = true;
        });
        findSoundId = findSoundPool.load(this, R.raw.beep_slight, 1);
        try { findToneGenerator = new ToneGenerator(AudioManager.STREAM_MUSIC, 100); }
        catch (RuntimeException ignored) { findToneGenerator = null; }
    }

    private void resetFindFeedback() {
        scanned.clear(); currentRssiByEpc.clear(); currentTargetRssi = Integer.MIN_VALUE; bestTargetRssi = Integer.MIN_VALUE; bestHeading = Float.NaN;
        updateFindDisplay(); if (results != null && searchMode) renderResults();
    }

    private List<String> groupOptions() {
        Map<String, String> labels = new HashMap<>();
        for (SkuEntry entry : catalog) {
            String group = entry.group.trim();
            if (!group.isEmpty() && !labels.containsKey(normaliseGroup(group))) labels.put(normaliseGroup(group), group);
        }
        for (TagMap mapping : mappings.values()) {
            String group = mapping.group == null ? "" : mapping.group.trim();
            if (!group.isEmpty() && !labels.containsKey(normaliseGroup(group))) labels.put(normaliseGroup(group), group);
        }
        List<String> result = new ArrayList<>(labels.values());
        Collections.sort(result, String.CASE_INSENSITIVE_ORDER);
        result.add("＋ Bagong group");
        return result;
    }

    private List<String> skuOptionsForGroup(String group) {
        Map<String, String> labels = new HashMap<>();
        String groupKey = normaliseGroup(group);
        for (SkuEntry entry : catalog) {
            if (normaliseGroup(entry.group).equals(groupKey) && !entry.sku.isEmpty() && !labels.containsKey(normaliseSku(entry.sku)))
                labels.put(normaliseSku(entry.sku), entry.sku);
        }
        for (TagMap mapping : mappings.values()) {
            if (normaliseGroup(mapping.group).equals(groupKey) && !mapping.sku.isEmpty() && !labels.containsKey(normaliseSku(mapping.sku)))
                labels.put(normaliseSku(mapping.sku), mapping.sku);
        }
        List<String> result = new ArrayList<>(labels.values());
        Collections.sort(result, String.CASE_INSENSITIVE_ORDER);
        result.add(0, "＋ Bagong SKU");
        return result;
    }

    private List<String> searchSkuOptions() {
        Map<String, String> labels = new HashMap<>();
        for (TagMap mapping : mappings.values()) if (!mapping.sku.isEmpty() && !labels.containsKey(normaliseSku(mapping.sku)))
            labels.put(normaliseSku(mapping.sku), mapping.sku);
        List<String> result = new ArrayList<>(labels.values());
        Collections.sort(result, String.CASE_INSENSITIVE_ORDER);
        if (result.isEmpty()) result.add("Wala pang naka-link na SKU");
        return result;
    }

    private List<String> searchGroupOptions() {
        return inventoryGroupOptions();
    }

    private List<String> searchSkuOptionsForGroup(String group) {
        List<String> options = new ArrayList<>();
        if (group == null || group.trim().isEmpty() || group.equalsIgnoreCase("Wala pang group")) {
            options.add("Wala pang SKU");
            return options;
        }
        for (String sku : skuOptionsForGroup(group)) if (!sku.startsWith("＋")) options.add(sku);
        if (options.isEmpty()) options.add("Wala pang SKU");
        return options;
    }

    private void refreshSearchSkuOptions(String selectSku) {
        if (searchSkuSpinner == null) return;
        List<String> options = searchSkuOptionsForGroup(selectedSearchGroup());
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        searchSkuSpinner.setAdapter(adapter);
        int selected = 0;
        if (selectSku != null) for (int i = 0; i < options.size(); i++)
            if (normaliseSku(options.get(i)).equals(normaliseSku(selectSku))) { selected = i; break; }
        searchSkuSpinner.setSelection(selected);
    }

    private List<String> inventoryGroupOptions() {
        List<String> options = groupOptions();
        if (!options.isEmpty() && options.get(options.size() - 1).startsWith("＋")) options.remove(options.size() - 1);
        if (options.isEmpty()) options.add("Wala pang group");
        return options;
    }

    private List<StockSkuOption> stockSkuOptions() {
        Map<String, StockSkuOption> unique = new HashMap<>();
        for (SkuEntry entry : catalog) {
            if (entry.group.trim().isEmpty() || entry.sku.trim().isEmpty()) continue;
            String key = normaliseGroup(entry.group) + "\u0000" + normaliseSku(entry.sku);
            if (!unique.containsKey(key)) unique.put(key, new StockSkuOption(entry.group, entry.sku));
        }
        for (TagMap mapping : mappings.values()) {
            if (mapping.group == null || mapping.sku == null || mapping.group.trim().isEmpty() || mapping.sku.trim().isEmpty()) continue;
            String key = normaliseGroup(mapping.group) + "\u0000" + normaliseSku(mapping.sku);
            if (!unique.containsKey(key)) unique.put(key, new StockSkuOption(mapping.group, mapping.sku));
        }
        List<StockSkuOption> options = new ArrayList<>(unique.values());
        Collections.sort(options, (a, b) -> {
            int groupOrder = String.CASE_INSENSITIVE_ORDER.compare(a.group, b.group);
            return groupOrder != 0 ? groupOrder : String.CASE_INSENSITIVE_ORDER.compare(a.sku, b.sku);
        });
        if (options.isEmpty()) options.add(new StockSkuOption("", "Wala pang SKU"));
        return options;
    }

    private boolean matchesInventoryFilter(TagMap mapping, int filterMode) {
        if (filterMode == 1) {
            String selectedGroup = stockGroupSpinner == null || stockGroupSpinner.getSelectedItem() == null
                    ? "" : String.valueOf(stockGroupSpinner.getSelectedItem());
            return !selectedGroup.isEmpty() && normaliseGroup(mapping.group).equals(normaliseGroup(selectedGroup));
        }
        if (filterMode == 2) {
            Object selected = stockSkuSpinner == null ? null : stockSkuSpinner.getSelectedItem();
            if (!(selected instanceof StockSkuOption)) return false;
            StockSkuOption option = (StockSkuOption) selected;
            return normaliseGroup(mapping.group).equals(normaliseGroup(option.group))
                    && normaliseSku(mapping.sku).equals(normaliseSku(option.sku));
        }
        return true;
    }

    private String currentSearchTarget() {
        if (searchTypeSpinner != null && searchTypeSpinner.getSelectedItemPosition() == 0) {
            Object selected = searchSkuSpinner == null ? null : searchSkuSpinner.getSelectedItem();
            if (selected == null) return "";
            String sku = String.valueOf(selected).trim();
            return sku.toLowerCase(Locale.US).startsWith("wala pang") ? "" : sku;
        }
        return searchTarget == null ? "" : searchTarget.getText().toString().trim();
    }

    private String selectedSearchGroup() {
        if (searchGroupSpinner == null || searchGroupSpinner.getSelectedItem() == null) return "";
        String group = String.valueOf(searchGroupSpinner.getSelectedItem()).trim();
        return group.toLowerCase(Locale.US).startsWith("wala pang") ? "" : group;
    }

    private boolean isNewSkuSelected() {
        return skuSpinner == null || skuSpinner.getSelectedItem() == null || "＋ Bagong SKU".equals(String.valueOf(skuSpinner.getSelectedItem()));
    }

    private String selectedSku() {
        if (isNewSkuSelected()) return skuInput == null ? "" : normaliseSku(skuInput.getText().toString());
        return normaliseSku(String.valueOf(skuSpinner.getSelectedItem()));
    }

    private boolean rememberSku(String group, String sku) {
        String groupKey = normaliseGroup(group), skuKey = normaliseSku(sku);
        if (groupKey.isEmpty() || skuKey.isEmpty()) return false;
        for (SkuEntry entry : catalog) if (normaliseGroup(entry.group).equals(groupKey) && normaliseSku(entry.sku).equals(skuKey)) return false;
        catalog.add(new SkuEntry(group.trim(), skuKey));
        return true;
    }

    private void refreshSkuOptions(String selectSku) {
        if (skuSpinner == null) return;
        List<String> options = skuOptionsForGroup(selectedGroup());
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        skuSpinner.setAdapter(adapter);
        int selected = 0;
        if (selectSku != null) for (int i = 1; i < options.size(); i++)
            if (normaliseSku(options.get(i)).equals(normaliseSku(selectSku))) { selected = i; break; }
        skuSpinner.setSelection(selected);
        if (skuInput != null) skuInput.setVisibility(selected == 0 ? View.VISIBLE : View.GONE);
        refreshDeleteButtons();
    }

    private boolean isNewGroupSelected() {
        if (groupSpinner == null || groupSpinner.getSelectedItem() == null) return true;
        return "＋ Bagong group".equals(String.valueOf(groupSpinner.getSelectedItem()));
    }

    private String selectedGroup() {
        if (isNewGroupSelected()) return groupInput == null ? "" : groupInput.getText().toString().trim();
        return String.valueOf(groupSpinner.getSelectedItem()).trim();
    }

    private void refreshGroupOptions(String selectGroup) {
        if (groupSpinner == null) return;
        List<String> options = groupOptions();
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        groupSpinner.setAdapter(adapter);
        int selected = options.size() - 1;
        for (int i = 0; i < options.size() - 1; i++) if (normaliseGroup(options.get(i)).equals(normaliseGroup(selectGroup))) { selected = i; break; }
        groupSpinner.setSelection(selected);
        refreshDeleteButtons();
    }

    private void refreshDeleteButtons() {
        boolean hasExistingGroup = groupSpinner != null && !isNewGroupSelected() && !selectedGroup().isEmpty();
        if (setupDeleteGroupButton != null) setupDeleteGroupButton.setEnabled(hasExistingGroup);
        boolean hasExistingSku = hasExistingGroup && skuSpinner != null && !isNewSkuSelected() && !selectedSku().isEmpty();
        if (setupDeleteSkuButton != null) setupDeleteSkuButton.setEnabled(hasExistingSku);
    }

    private void loadMappings() {
        try {
            JSONArray savedCatalog = new JSONArray(getSharedPreferences("stockroom", MODE_PRIVATE).getString("catalog", "[]"));
            for (int i = 0; i < savedCatalog.length(); i++) {
                JSONObject value = savedCatalog.getJSONObject(i);
                rememberSku(value.optString("group"), value.optString("sku"));
            }
        } catch (Exception ignored) { }
        try {
            JSONObject obj = new JSONObject(getSharedPreferences("stockroom", MODE_PRIVATE).getString("tags", "{}"));
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) { String epc = keys.next(); JSONObject value = obj.getJSONObject(epc); String group = value.optString("group", "Group 1").trim(); if (group.isEmpty()) group = "Group 1"; String sku = normaliseSku(value.optString("sku")); mappings.put(epc, new TagMap(group, sku, value.optString("location"))); rememberSku(group, sku); }
        } catch (Exception ignored) { }
    }
    private void saveMappings() {
        JSONObject out = new JSONObject();
        try { for (Map.Entry<String, TagMap> e : mappings.entrySet()) { JSONObject m = new JSONObject(); m.put("group", e.getValue().group); m.put("sku", e.getValue().sku); m.put("location", e.getValue().location); out.put(e.getKey(), m); } } catch (Exception ignored) { }
        JSONArray savedCatalog = new JSONArray();
        try { for (SkuEntry entry : catalog) { JSONObject value = new JSONObject(); value.put("group", entry.group); value.put("sku", entry.sku); savedCatalog.put(value); } } catch (Exception ignored) { }
        getSharedPreferences("stockroom", MODE_PRIVATE).edit().putString("tags", out.toString()).putString("catalog", savedCatalog.toString()).apply();
    }

    private void cardHeading(LinearLayout into, String title, String subtitle) {
        TextView h = text(title, 18, DARK, true); into.addView(h);
        TextView s = text(subtitle, 11, MUTED, false); LinearLayout.LayoutParams lp = lp(-1, -2); lp.topMargin = dp(5); into.addView(s, lp);
    }
    private TextView spinnerLabel(String value) {
        TextView view = text(value, 10, MUTED, true);
        LinearLayout.LayoutParams p = lp(-1, -2); p.bottomMargin = dp(5);
        view.setLayoutParams(p);
        return view;
    }
    private void label(LinearLayout into, String s) { TextView t = text(s, 10, MUTED, true); into.addView(t); }
    private Spinner spinner(String[] options) { List<String> values = new ArrayList<>(); Collections.addAll(values, options); return spinner(values); }
    private Spinner spinner(List<String> options) {
        Spinner s = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(adapter); s.setPadding(dp(9), 0, dp(9), 0);
        GradientDrawable bg = new GradientDrawable(); bg.setColor(Color.WHITE); bg.setCornerRadius(dp(8)); bg.setStroke(dp(1), LINE); s.setBackground(bg);
        return s;
    }
    private EditText input(String hint) {
        EditText e = new EditText(this); e.setSingleLine(true); e.setTextSize(13); e.setTextColor(DARK); e.setHintTextColor(Color.rgb(145, 145, 145)); e.setHint(hint); e.setPadding(dp(11), 0, dp(11), 0);
        GradientDrawable bg = new GradientDrawable(); bg.setColor(Color.WHITE); bg.setCornerRadius(dp(8)); bg.setStroke(dp(1), LINE); e.setBackground(bg); return e;
    }
    private Button button(String label, boolean primary) {
        Button b = new Button(this); b.setAllCaps(false); b.setText(label); b.setTextSize(13); b.setTypeface(Typeface.DEFAULT, Typeface.BOLD); b.setPadding(dp(12), 0, dp(12), 0); styleButton(b, primary); return b;
    }
    private void styleButton(Button b, boolean primary) {
        GradientDrawable bg = new GradientDrawable(); bg.setCornerRadius(dp(9)); bg.setColor(primary ? GOLD : Color.WHITE); bg.setStroke(dp(1), primary ? GOLD : LINE); b.setBackground(bg); b.setTextColor(DARK);
    }
    private void styleTab(Button b, boolean active) { styleButton(b, active); }
    private TextView text(String s, int size, int color, boolean bold) { TextView t = new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color); if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD); return t; }
    private void addCard(LinearLayout into, View content) { LinearLayout box = new LinearLayout(this); box.setPadding(dp(14), dp(14), dp(14), dp(14)); box.addView(content); decorate(box, Color.WHITE, LINE, 12); LinearLayout.LayoutParams p = lp(-1, -2); p.topMargin = dp(10); into.addView(box, p); }
    private void decorate(View v, int fill, int stroke, int radius) { GradientDrawable bg = new GradientDrawable(); bg.setColor(fill); bg.setCornerRadius(dp(radius)); bg.setStroke(dp(1), stroke); v.setBackground(bg); }
    private Bitmap loadBrandLogo() {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeResource(getResources(), R.drawable.pixies_logo, bounds);
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / sample > 512) sample *= 2;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeResource(getResources(), R.drawable.pixies_logo, options);
    }
    private void gap(LinearLayout into, int height) { View v = new View(this); into.addView(v, lp(1, dp(height))); }
    private LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w < 0 ? w : dp(w), h < 0 ? h : dp(h)); }
    private int dp(int v) { return (int)(v * getResources().getDisplayMetrics().density + .5f); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    private String safeMessage(Exception e) { String m = e.getMessage(); return m == null ? e.getClass().getSimpleName() : m; }
    private String normaliseSku(String sku) { return sku == null ? "" : sku.trim().toUpperCase(Locale.US); }
    private String normaliseGroup(String group) { return group == null ? "" : group.trim().toUpperCase(Locale.US); }
    private String normaliseEpc(String epc) { return epc == null ? "" : epc.replaceAll("[^0-9A-Fa-f]", "").toUpperCase(Locale.US); }

    @Override protected void onDestroy() {
        if (scanning) { try { uhf.stop(); } catch (Exception ignored) { } }
        stopCompass();
        if (findSoundPool != null) { findSoundPool.release(); findSoundPool = null; findSoundLoaded = false; }
        if (findToneGenerator != null) { findToneGenerator.release(); findToneGenerator = null; }
        if (uhf != null) { try { uhf.close(); } catch (Exception ignored) { } }
        if (scanKeys != null && keyCallback != null) { try { scanKeys.unregisterCallback(keyCallback); } catch (Exception ignored) { } }
        super.onDestroy();
    }

    private static class TagMap { final String group, sku, location; TagMap(String g, String s, String l) { group=g; sku=s; location=l; } }
    private static class SkuEntry { final String group, sku; SkuEntry(String g, String s) { group=g; sku=s; } }
    private static class StockSkuOption {
        final String group, sku;
        StockSkuOption(String g, String s) { group = g; sku = s; }
        @Override public String toString() { return group.isEmpty() ? sku : sku + "  •  " + group; }
    }
    private static class DetectedTag { final String epc; final Integer rssi; DetectedTag(String id, Integer signal) { epc=id; rssi=signal; } }
    private static class SearchTarget {
        final int type; final String value; final String group;
        SearchTarget(int t, String v) { this(t, v, ""); }
        SearchTarget(int t, String v, String g) { type=t; value=v; group=g == null ? "" : g; }
    }

    private static class UhfBridge {
        private final Object service;
        private final Class<?> type;
        UhfBridge(Activity activity) throws Exception {
            type = Class.forName("com.seuic.uhf.UHFService");
            Object instance = null;
            try { instance = type.getMethod("getInstance", android.content.Context.class).invoke(null, activity); }
            catch (NoSuchMethodException ignored) { instance = type.getMethod("getInstance").invoke(null); }
            if (instance == null) throw new IllegalStateException("UHFService.getInstance returned null");
            service = instance;
            Object opened = type.getMethod("open").invoke(service);
            if (opened instanceof Boolean && !((Boolean) opened)) throw new IllegalStateException("UHF open() failed");
            configureFastInventory();
        }
        private void configureFastInventory() {
            try { type.getMethod("setPower", int.class).invoke(service, 33); } catch (Exception ignored) { }
            try { type.getMethod("setParameters", int.class, int.class).invoke(service, 3, 0); } catch (Exception ignored) { }
        }
        boolean start() throws Exception { Object r = type.getMethod("inventoryStart").invoke(service); return !(r instanceof Boolean) || (Boolean)r; }
        void stop() throws Exception { type.getMethod("inventoryStop").invoke(service); }
        void close() throws Exception { type.getMethod("close").invoke(service); }
        List<DetectedTag> detectedTags() throws Exception {
            Object data = type.getMethod("getTagIDs").invoke(service);
            Map<String, DetectedTag> result = new java.util.LinkedHashMap<>();
            if (!(data instanceof Iterable)) return new ArrayList<>();
            for (Object tag : (Iterable<?>) data) {
                if (tag == null) continue;
                Object value = tag.getClass().getMethod("getId").invoke(tag);
                String epc = value instanceof byte[] ? toHex((byte[])value) : normalise(String.valueOf(value));
                if (!epc.isEmpty()) result.put(epc, new DetectedTag(epc, readRssi(tag)));
            }
            return new ArrayList<>(result.values());
        }
        private Integer readRssi(Object tag) {
            String[] methodNames = {"getRssi", "getRSSI", "getRssiValue", "getSignalStrength", "getSignal"};
            for (String name : methodNames) {
                try {
                    Object value = tag.getClass().getMethod(name).invoke(tag);
                    if (value instanceof Number) return ((Number) value).intValue();
                    if (value != null) {
                        String text = String.valueOf(value).trim();
                        try { return Integer.parseInt(text); } catch (NumberFormatException ignored) { }
                        try { return (int) Math.round(Double.parseDouble(text)); } catch (NumberFormatException ignored) { }
                        String numeric = text.replaceAll(".*?([-+]?\\d+(?:\\.\\d+)?).*", "$1");
                        try { return (int) Math.round(Double.parseDouble(numeric)); } catch (NumberFormatException ignored) { }
                    }
                } catch (Exception ignored) { }
            }
            return null;
        }
        boolean writeEpc(String oldId, String newId) throws Exception {
            byte[] oldBytes = fromHex(oldId), newBytes = fromHex(newId);
            byte[] password = new byte[] {0,0,0,0};
            // UTouch2 manual specifies the EPC bank starts at address 4 for writes.
            Object result = type.getMethod("writeTagData", byte[].class, byte[].class, int.class, int.class, int.class, byte[].class)
                    .invoke(service, oldBytes, password, 1, 4, newBytes.length, newBytes);
            return result instanceof Boolean && (Boolean)result;
        }
        private static String normalise(String value) { return value == null ? "" : value.replaceAll("[^0-9A-Fa-f]", "").toUpperCase(Locale.US); }
        private static byte[] fromHex(String s) { String v=normalise(s); if (v.length()%2!=0) throw new IllegalArgumentException("Hindi valid na EPC."); byte[] b=new byte[v.length()/2]; for(int i=0;i<b.length;i++) b[i]=(byte)Integer.parseInt(v.substring(i*2,i*2+2),16); return b; }
        private static String toHex(byte[] b) { StringBuilder s=new StringBuilder(); for(byte x:b) s.append(String.format(Locale.US,"%02X",x & 255)); return s.toString(); }
    }
}
