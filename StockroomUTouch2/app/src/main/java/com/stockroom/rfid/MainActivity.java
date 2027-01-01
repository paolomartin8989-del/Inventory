package com.stockroom.rfid;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.seuic.scankey.IKeyEventCallback;
import com.seuic.scankey.ScanKeyService;

import org.json.JSONObject;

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

public class MainActivity extends Activity {
    private static final int GREEN = Color.rgb(20, 125, 88);
    private static final int DARK = Color.rgb(25, 39, 32);
    private static final int MUTED = Color.rgb(111, 126, 116);
    private static final int LINE = Color.rgb(226, 233, 228);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LinkedHashSet<String> scanned = new LinkedHashSet<>();
    private final Map<String, TagMap> mappings = new HashMap<>();
    private UhfBridge uhf;
    private ScanKeyService scanKeys;
    private IKeyEventCallback keyCallback;
    private boolean scanning = false;
    private boolean setupMode = false;
    private boolean triggerHeld = false;
    private String pendingTag = "";
    private LinearLayout root, page, results, setupPanel;
    private TextView status, metrics, setupTag;
    private EditText skuInput, locationInput;
    private Button scanButton, setupTab, inventoryTab;

    private final Runnable poller = new Runnable() {
        @Override public void run() {
            if (!scanning) return;
            readCurrentTags();
            renderResults();
            handler.postDelayed(this, 300);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(245, 248, 245));
        getWindow().setNavigationBarColor(Color.rgb(245, 248, 245));
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        loadMappings();
        buildUi();
        initReader();
        registerTrigger();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(18), dp(20), dp(24));
        root.setBackgroundColor(Color.rgb(245, 248, 245));
        scroll.addView(root);
        setContentView(scroll);

        TextView brand = text("▦  STOCKROOM", 13, GREEN, true);
        brand.setLetterSpacing(.08f);
        root.addView(brand);
        TextView title = text("RFID Inventory", 27, DARK, true);
        LinearLayout.LayoutParams titleLp = lp(-1, -2); titleLp.topMargin = dp(8); root.addView(title, titleLp);
        status = text("Sinusubukan buksan ang UTouch 2 RFID…", 12, MUTED, false);
        LinearLayout.LayoutParams stLp = lp(-1, -2); stLp.topMargin = dp(5); root.addView(status, stLp);

        LinearLayout tabs = new LinearLayout(this); tabs.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tabLp = lp(-1, -2); tabLp.topMargin = dp(20); root.addView(tabs, tabLp);
        inventoryTab = button("Inventory", true); setupTab = button("I-set up ang tag", false);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, dp(42), 1); half.rightMargin = dp(5); tabs.addView(inventoryTab, half);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, dp(42), 1); half2.leftMargin = dp(5); tabs.addView(setupTab, half2);
        inventoryTab.setOnClickListener(v -> showInventory()); setupTab.setOnClickListener(v -> showSetup());

        page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams pageLp = lp(-1, -2); pageLp.topMargin = dp(12); root.addView(page, pageLp);
        showInventory();
    }

    private void showInventory() {
        setupMode = false; styleTab(inventoryTab, true); styleTab(setupTab, false); page.removeAllViews();
        cardHeading(page, "Stock count", "Bilang ang mga RFID tag na nabasa sa kasalukuyang scan.");
        metrics = text("0 tag ang nabasa", 12, MUTED, false);
        addCard(page, metrics);
        scanButton = button("▶  Simulan ang scan", true);
        LinearLayout.LayoutParams scanLp = lp(-1, dp(50)); scanLp.topMargin = dp(12); page.addView(scanButton, scanLp);
        scanButton.setOnClickListener(v -> { if (scanning) stopScan(); else startScan(); });
        results = new LinearLayout(this); results.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams resultLp = lp(-1, -2); resultLp.topMargin = dp(12); page.addView(results, resultLp);
        renderResults();
        TextView hint = text("Puwede ring pindutin ang trigger ng UTouch 2 para magsimula at huminto sa pag-scan.", 11, MUTED, false);
        LinearLayout.LayoutParams hintLp = lp(-1, -2); hintLp.topMargin = dp(12); page.addView(hint, hintLp);
    }

    private void showSetup() {
        setupMode = true; styleTab(inventoryTab, false); styleTab(setupTab, true); page.removeAllViews();
        cardHeading(page, "I-set up ang RFID tag", "I-scan ang sticker, ilagay ang SKU at lokasyon, pagkatapos isulat ang bagong EPC.");
        setupPanel = new LinearLayout(this); setupPanel.setOrientation(LinearLayout.VERTICAL); setupPanel.setPadding(dp(15), dp(15), dp(15), dp(15));
        decorate(setupPanel, Color.WHITE, LINE, 14);
        LinearLayout.LayoutParams p = lp(-1, -2); p.topMargin = dp(11); page.addView(setupPanel, p);
        label(setupPanel, "SKU / PANGALAN NG PRODUKTO"); skuInput = input("Hal. SKU 1"); setupPanel.addView(skuInput, lp(-1, dp(46)));
        gap(setupPanel, 12); label(setupPanel, "LOKASYON"); locationInput = input("Hal. Shelf A · Bin 03"); setupPanel.addView(locationInput, lp(-1, dp(46)));
        Button pick = button("⌁  I-scan ang sticker", false); scanButton = pick; LinearLayout.LayoutParams pickLp = lp(-1, dp(46)); pickLp.topMargin = dp(14); setupPanel.addView(pick, pickLp);
        setupTag = text(pendingTag.isEmpty() ? "Wala pang napipiling tag" : "Nabasa: " + pendingTag, 11, MUTED, false); LinearLayout.LayoutParams tagLp = lp(-1, -2); tagLp.topMargin = dp(9); setupPanel.addView(setupTag, tagLp);
        Button write = button("✎  Isulat ang EPC at i-save", true); LinearLayout.LayoutParams writeLp = lp(-1, dp(48)); writeLp.topMargin = dp(14); setupPanel.addView(write, writeLp);
        pick.setOnClickListener(v -> { if (scanning) stopScan(); else startScan(); }); write.setOnClickListener(v -> writeAndSave());
        TextView note = text("Ang app ay magbibigay ng natatanging EPC sa sticker at iuugnay ito sa SKU at lokasyon. I-scan nang isang sticker lang habang nagse-setup.", 11, MUTED, false);
        LinearLayout.LayoutParams noteLp = lp(-1, -2); noteLp.topMargin = dp(14); page.addView(note, noteLp);
    }

    private void initReader() {
        try {
            uhf = new UhfBridge(this);
            status.setText("UTouch 2 RFID reader: handa na"); status.setTextColor(GREEN);
        } catch (Exception e) {
            status.setText("Hindi mabuksan ang UHF service ng UTouch 2");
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
        scanned.clear();
        try {
            if (!uhf.start()) { toast("Hindi nasimulan ang RFID scan."); return; }
            scanning = true;
            if (scanButton != null) scanButton.setText(setupMode ? "■  Ihinto at piliin ang tag" : "■  Ihinto ang scan");
            if (metrics != null && !setupMode) metrics.setText("Nagbabasa ng RFID tags…");
            handler.post(poller);
        } catch (Exception e) { toast("RFID scan error: " + safeMessage(e)); }
    }

    private void stopScan() {
        if (!scanning) return;
        try { uhf.stop(); readCurrentTags(); } catch (Exception e) { toast("Hindi malinis na nahinto ang scan."); }
        scanning = false; handler.removeCallbacks(poller);
        if (scanButton != null) scanButton.setText(setupMode ? "⌁  I-scan ang sticker" : "▶  Simulan ang scan");
        renderResults();
        if (setupMode) {
            if (scanned.isEmpty()) toast("Walang tag na nabasa. Ilapit ang sticker at subukan ulit.");
            else {
                pendingTag = scanned.iterator().next();
                if (setupTag != null) setupTag.setText("Nabasa: " + pendingTag);
                toast("Nabasa ang sticker. I-save para ma-link sa SKU.");
            }
        } else toast(scanned.size() + " natatanging tag ang nabasa.");
    }

    private void readCurrentTags() {
        if (uhf == null) return;
        try { scanned.addAll(uhf.tags()); } catch (Exception ignored) { }
    }

    private void renderResults() {
        if (results == null) return;
        results.removeAllViews();
        if (metrics != null && !setupMode) metrics.setText(scanned.size() + (scanned.size() == 1 ? " natatanging tag ang nabasa" : " natatanging tag ang nabasa"));
        Map<String, Integer> counts = new HashMap<>();
        Map<String, Map<String, Integer>> places = new HashMap<>();
        int unlinked = 0;
        for (String epc : scanned) {
            TagMap m = mappings.get(epc);
            if (m == null) { unlinked++; continue; }
            counts.put(m.sku, counts.containsKey(m.sku) ? counts.get(m.sku) + 1 : 1);
            if (!places.containsKey(m.sku)) places.put(m.sku, new HashMap<>());
            Map<String, Integer> l = places.get(m.sku); l.put(m.location, l.containsKey(m.location) ? l.get(m.location) + 1 : 1);
        }
        if (scanned.isEmpty()) {
            TextView empty = text("Wala pang scan. Pindutin ang scan button o ang trigger ng reader.", 12, MUTED, false);
            addCard(results, empty); return;
        }
        if (counts.isEmpty()) {
            TextView empty = text("Wala pang naka-link na tag sa mga nabasa." + (unlinked > 0 ? "\n" + unlinked + " tag ang hindi pa naka-set up." : ""), 12, MUTED, false);
            addCard(results, empty); return;
        }
        List<String> skus = new ArrayList<>(counts.keySet()); Collections.sort(skus);
        for (String sku : skus) {
            LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setPadding(dp(15), dp(13), dp(15), dp(13)); decorate(card, Color.WHITE, LINE, 13);
            LinearLayout.LayoutParams cardLp = lp(-1, -2); cardLp.bottomMargin = dp(9); results.addView(card, cardLp);
            TextView top = text(sku + "  —  " + counts.get(sku) + " pcs", 17, DARK, true); card.addView(top);
            Map<String, Integer> locations = places.get(sku);
            for (String loc : locations.keySet()) {
                TextView line = text("⌖  " + loc + " · " + locations.get(loc) + " pcs", 11, MUTED, false);
                LinearLayout.LayoutParams lineLp = lp(-1, -2); lineLp.topMargin = dp(7); card.addView(line, lineLp);
            }
        }
        if (unlinked > 0) {
            TextView pending = text(unlinked + " hindi pa naka-link na tag. Gamitin ang ‘I-set up ang tag’ para italaga ang SKU at lokasyon.", 11, Color.rgb(161, 102, 32), false);
            LinearLayout.LayoutParams pendingLp = lp(-1, -2); pendingLp.topMargin = dp(3); results.addView(pending, pendingLp);
        }
    }

    private void writeAndSave() {
        String sku = skuInput.getText().toString().trim();
        String location = locationInput.getText().toString().trim();
        if (pendingTag.isEmpty()) { toast("I-scan muna ang isang sticker."); return; }
        if (sku.isEmpty() || location.isEmpty()) { toast("Ilagay ang SKU at lokasyon."); return; }
        if (uhf == null) { toast("Hindi konektado ang UHF reader."); return; }
        String newEpc = "E280" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.US);
        try {
            boolean ok = uhf.writeEpc(pendingTag, newEpc);
            if (!ok) { toast("Hindi naisulat ang tag. Ilapit ang isang sticker at subukan ulit."); return; }
            mappings.put(newEpc, new TagMap(sku, location)); saveMappings();
            pendingTag = ""; setupTag.setText("Walang napipiling tag");
            skuInput.setText(""); locationInput.setText("");
            toast("Naisulat at naka-link na ang sticker sa " + sku + ".");
        } catch (Exception e) { toast("Hindi naisulat ang RFID tag: " + safeMessage(e)); }
    }

    private void loadMappings() {
        try {
            JSONObject obj = new JSONObject(getSharedPreferences("stockroom", MODE_PRIVATE).getString("tags", "{}"));
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) { String epc = keys.next(); JSONObject value = obj.getJSONObject(epc); mappings.put(epc, new TagMap(value.optString("sku"), value.optString("location"))); }
        } catch (Exception ignored) { }
    }
    private void saveMappings() {
        JSONObject out = new JSONObject();
        try { for (Map.Entry<String, TagMap> e : mappings.entrySet()) { JSONObject m = new JSONObject(); m.put("sku", e.getValue().sku); m.put("location", e.getValue().location); out.put(e.getKey(), m); } } catch (Exception ignored) { }
        getSharedPreferences("stockroom", MODE_PRIVATE).edit().putString("tags", out.toString()).apply();
    }

    private void cardHeading(LinearLayout into, String title, String subtitle) {
        TextView h = text(title, 18, DARK, true); into.addView(h);
        TextView s = text(subtitle, 11, MUTED, false); LinearLayout.LayoutParams lp = lp(-1, -2); lp.topMargin = dp(5); into.addView(s, lp);
    }
    private void label(LinearLayout into, String s) { TextView t = text(s, 10, MUTED, true); into.addView(t); }
    private EditText input(String hint) {
        EditText e = new EditText(this); e.setSingleLine(true); e.setTextSize(13); e.setTextColor(DARK); e.setHintTextColor(Color.rgb(157, 168, 160)); e.setHint(hint); e.setPadding(dp(11), 0, dp(11), 0);
        GradientDrawable bg = new GradientDrawable(); bg.setColor(Color.WHITE); bg.setCornerRadius(dp(8)); bg.setStroke(dp(1), LINE); e.setBackground(bg); return e;
    }
    private Button button(String label, boolean primary) {
        Button b = new Button(this); b.setAllCaps(false); b.setText(label); b.setTextSize(13); b.setTypeface(Typeface.DEFAULT, Typeface.BOLD); b.setPadding(dp(12), 0, dp(12), 0); styleButton(b, primary); return b;
    }
    private void styleButton(Button b, boolean primary) {
        GradientDrawable bg = new GradientDrawable(); bg.setCornerRadius(dp(9)); bg.setColor(primary ? GREEN : Color.WHITE); bg.setStroke(dp(1), primary ? GREEN : LINE); b.setBackground(bg); b.setTextColor(primary ? Color.WHITE : DARK);
    }
    private void styleTab(Button b, boolean active) { styleButton(b, active); }
    private TextView text(String s, int size, int color, boolean bold) { TextView t = new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color); if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD); return t; }
    private void addCard(LinearLayout into, View content) { LinearLayout box = new LinearLayout(this); box.setPadding(dp(14), dp(14), dp(14), dp(14)); box.addView(content); decorate(box, Color.WHITE, LINE, 12); LinearLayout.LayoutParams p = lp(-1, -2); p.topMargin = dp(10); into.addView(box, p); }
    private void decorate(View v, int fill, int stroke, int radius) { GradientDrawable bg = new GradientDrawable(); bg.setColor(fill); bg.setCornerRadius(dp(radius)); bg.setStroke(dp(1), stroke); v.setBackground(bg); }
    private void gap(LinearLayout into, int height) { View v = new View(this); into.addView(v, lp(1, dp(height))); }
    private LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w < 0 ? w : dp(w), h < 0 ? h : dp(h)); }
    private int dp(int v) { return (int)(v * getResources().getDisplayMetrics().density + .5f); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    private String safeMessage(Exception e) { String m = e.getMessage(); return m == null ? e.getClass().getSimpleName() : m; }

    @Override protected void onDestroy() {
        if (scanning) { try { uhf.stop(); } catch (Exception ignored) { } }
        if (uhf != null) { try { uhf.close(); } catch (Exception ignored) { } }
        if (scanKeys != null && keyCallback != null) { try { scanKeys.unregisterCallback(keyCallback); } catch (Exception ignored) { } }
        super.onDestroy();
    }

    private static class TagMap { final String sku, location; TagMap(String s, String l) { sku=s; location=l; } }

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
        }
        boolean start() throws Exception { Object r = type.getMethod("inventoryStart").invoke(service); return !(r instanceof Boolean) || (Boolean)r; }
        void stop() throws Exception { type.getMethod("inventoryStop").invoke(service); }
        void close() throws Exception { type.getMethod("close").invoke(service); }
        List<String> tags() throws Exception {
            Object data = type.getMethod("getTagIDs").invoke(service);
            List<String> result = new ArrayList<>();
            if (!(data instanceof Iterable)) return result;
            for (Object tag : (Iterable<?>) data) {
                if (tag == null) continue;
                Object value = tag.getClass().getMethod("getId").invoke(tag);
                String epc = value instanceof byte[] ? toHex((byte[])value) : normalise(String.valueOf(value));
                if (!epc.isEmpty() && !result.contains(epc)) result.add(epc);
            }
            return result;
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
