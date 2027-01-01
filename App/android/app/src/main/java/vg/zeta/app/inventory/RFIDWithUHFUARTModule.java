package vg.zeta.app.inventory;

import static android.content.Context.AUDIO_SERVICE;

import android.media.AudioManager;
import android.media.SoundPool;

import com.facebook.react.bridge.Arguments;
import com.facebook.react.bridge.Promise;
import com.facebook.react.bridge.ReactApplicationContext;
import com.facebook.react.bridge.ReactContextBaseJavaModule;
import com.facebook.react.bridge.ReactMethod;
import com.facebook.react.bridge.ReadableArray;
import com.facebook.react.bridge.WritableArray;
import com.facebook.react.bridge.WritableMap;
import com.facebook.react.modules.core.DeviceEventManagerModule;
import com.seuic.uhf.EPC;
import com.seuic.uhf.UHFService;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** SEUIC (AUTOID UTouch 2) version. Same JS interface as the original Chainway module. */
public class RFIDWithUHFUARTModule extends ReactContextBaseJavaModule {

  private final ReactApplicationContext context;
  private UHFService reader;
  private volatile boolean running;
  private Thread worker;
  private final Set<String> scannedTags = new HashSet<String>();
  private Set<Object> soundOnlyForEpcs = new HashSet<Object>();

  RFIDWithUHFUARTModule(ReactApplicationContext context) {
    super(context);
    this.context = context;
  }

  @Override
  public String getName() {
    return "RFIDWithUHFUARTModule";
  }

  private interface Op {
    Object run() throws Exception;
  }

  /** Runs an operation and settles the promise exactly once. Catches Errors too (missing library). */
  private void run(Promise promise, Op op) {
    try {
      promise.resolve(op.run());
    } catch (Throwable e) {
      promise.reject("SEUIC_UHF", e.getClass().getSimpleName() + ": " + e.getMessage(), e);
    }
  }

  private static void check(boolean ok, String message) throws Exception {
    if (!ok) throw new Exception(message);
  }

  private UHFService reader() throws Exception {
    check(reader != null && reader.isOpen(), "UHF reader is not open");
    return reader;
  }

  @ReactMethod
  public void init(final Promise promise) {
    new Thread(() -> run(promise, () -> {
      synchronized (this) {
        if (reader == null) reader = UHFService.getInstance(context);
        check(reader != null, "UHF service not available");
        if (!reader.isOpen()) check(reader.open(), "UHF reader init failed");
        if (soundPool1 == null) initSound();
      }
      return true;
    })).start();
  }

  @ReactMethod
  public void free(Promise promise) {
    run(promise, () -> {
      stopWorker();
      if (reader != null) reader.close();
      releaseSoundPool();
      return true;
    });
  }

  @ReactMethod
  public void isPowerOn(Promise promise) {
    run(promise, () -> reader != null && reader.isOpen());
  }

  @ReactMethod
  public void isWorking(Promise promise) {
    run(promise, () -> running);
  }

  @ReactMethod
  public void getFrequencyMode(Promise promise) {
    run(promise, () -> -1);
  }

  @ReactMethod
  public void setFrequencyMode(int mode, Promise promise) {
    promise.reject("SEUIC_UHF", "Change the region in the SEUIC settings app instead");
  }

  @ReactMethod
  public void setFeedbackMinimumDelay(int ms) {}

  @ReactMethod
  public void setPower(int power, Promise promise) {
    run(promise, () -> {
      check(reader().setPower(power), "setPower returned false");
      return power;
    });
  }

  private static String hex(byte[] bytes, int length) {
    StringBuilder s = new StringBuilder();
    for (int i = 0; i < length; i++) s.append(String.format(Locale.US, "%02X", bytes[i] & 0xff));
    return s.toString();
  }

  private static byte[] bytes(String hex) throws Exception {
    check(hex.length() % 2 == 0 && hex.matches("[0-9a-fA-F]*"), "Invalid hex data");
    byte[] out = new byte[hex.length() / 2];
    for (int i = 0; i < out.length; i++) {
      out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
    }
    return out;
  }

  /** Only "EPC starts with" filters are supported for now. */
  private static String filterPrefix(boolean enabled, int bank, int ptr, int len, String data)
      throws Exception {
    if (!enabled) return "";
    check(bank == 1 && ptr == 32 && len % 4 == 0 && len / 4 <= data.length(),
        "Only EPC filters are supported on SEUIC for now");
    return data.substring(0, len / 4).toUpperCase(Locale.US);
  }

  private interface TagHandler {
    void tags(List<EPC> newlyRead);
  }

  private synchronized void startWorker(int interval, TagHandler handler) throws Exception {
    stopWorker();
    UHFService r = reader();
    r.setParameters(UHFService.PARAMETER_CLEAR_EPCLIST_WHEN_START_INVENTORY, 1);
    check(r.inventoryStart(), "inventoryStart returned false");
    running = true;
    worker = new Thread(() -> {
      HashMap<String, Integer> counts = new HashMap<String, Integer>();
      while (running) {
        try {
          Thread.sleep(interval);
          List<EPC> fresh = new java.util.ArrayList<EPC>();
          for (EPC tag : r.getTagIDs()) {
            String epc = hex(tag.id, tag.len);
            Integer before = counts.put(epc, tag.count);
            if (before == null || before != tag.count) fresh.add(tag);
          }
          if (running && !fresh.isEmpty()) handler.tags(fresh);
        } catch (InterruptedException e) {
          return;
        } catch (Throwable e) {
          android.util.Log.e("SEUIC_UHF", "inventory loop", e);
        }
      }
    });
    worker.start();
  }

  private synchronized void stopWorker() throws Exception {
    boolean wasRunning = running;
    running = false;
    if (worker != null) {
      worker.interrupt();
      worker.join(1000);
      worker = null;
    }
    if (wasRunning) check(reader().inventoryStop(), "inventoryStop returned false");
  }

  private void emit(String name, Object data) {
    context.getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter.class).emit(name, data);
  }

  @ReactMethod
  public void startScan(int power, boolean enableFilter, int filterBank, int filterPtr,
      int filterLen, String filterData, int rate, int eventRate, boolean isLocate,
      boolean playSound, boolean enableReaderSound, ReadableArray scannedEpcs,
      ReadableArray soundOnly, Promise promise) {
    run(promise, () -> {
      String prefix = filterPrefix(enableFilter, filterBank, filterPtr, filterLen, filterData);
      check(reader().setPower(power), "setPower returned false");
      playSoundFlag = playSound;
      synchronized (scannedTags) {
        for (Object epc : scannedEpcs.toArrayList()) scannedTags.add((String) epc);
      }
      soundOnlyForEpcs = new HashSet<Object>(soundOnly.toArrayList());
      startWorker(Math.max(eventRate, 50), tags -> {
        WritableArray out = Arguments.createArray();
        int sound = 0;
        for (EPC tag : tags) {
          String epc = hex(tag.id, tag.len);
          if (!epc.startsWith(prefix)) continue;
          WritableMap map = Arguments.createMap();
          map.putString("epc", epc);
          map.putString("rssi", String.valueOf(tag.rssi));
          out.pushMap(map);
          boolean isNew;
          synchronized (scannedTags) {
            isNew = !isLocate && scannedTags.add(epc);
          }
          if (soundOnlyForEpcs.isEmpty() || soundOnlyForEpcs.contains(epc)) {
            sound = (isNew || sound == 1) ? 1 : 2;
          }
        }
        if (playSoundFlag && sound != 0) playSound(sound);
        if (out.size() > 0) emit("uhfScanData", out);
      });
      return true;
    });
  }

  @ReactMethod
  public void stopScan(Promise promise) {
    run(promise, () -> {
      stopWorker();
      return true;
    });
  }

  @ReactMethod
  public void clearScannedTags(Promise promise) {
    run(promise, () -> {
      synchronized (scannedTags) {
        scannedTags.clear();
      }
      return true;
    });
  }

  @ReactMethod
  public void startLocate(String epc, int power, boolean playSound, Promise promise) {
    run(promise, () -> {
      check(reader().setPower(power), "setPower returned false");
      playSoundFlag = playSound;
      startWorker(100, tags -> {
        for (EPC tag : tags) {
          if (!hex(tag.id, tag.len).equalsIgnoreCase(epc)) continue;
          // Rough 0-100 "closeness" value. Assumes RSSI in dBm; tune after testing.
          int value = tag.rssi < 0 ? (tag.rssi + 80) * 2 : tag.rssi;
          emit("uhfLocateValue", Math.max(0, Math.min(100, value)));
          if (playSoundFlag) playSound(2);
        }
      });
      return true;
    });
  }

  @ReactMethod
  public void stopLocate(Promise promise) {
    stopScan(promise);
  }

  /** SEUIC selects the tag by its EPC, so without a filter we first find one tag. */
  private byte[] target(boolean enableFilter, int bank, int ptr, int len, String data)
      throws Exception {
    if (enableFilter) {
      String prefix = filterPrefix(true, bank, ptr, len, data);
      return bytes(prefix);
    }
    EPC tag = new EPC();
    check(reader().inventoryOnce(tag, 500), "No tag found");
    byte[] id = new byte[tag.len];
    System.arraycopy(tag.id, 0, id, 0, tag.len);
    return id;
  }

  @ReactMethod
  public void read(int power, int bank, int ptr, int cnt, String pwd, boolean enableFilter,
      int filterBank, int filterPtr, int filterLen, String filterData, boolean playSound,
      Promise promise) {
    run(promise, () -> {
      playSoundFlag = playSound;
      check(reader().setPower(power), "setPower returned false");
      byte[] epc = target(enableFilter, filterBank, filterPtr, filterLen, filterData);
      // SEUIC offsets and lengths are assumed to be in bytes (the app uses 16-bit words).
      byte[] out = new byte[cnt * 2];
      boolean ok = reader().readTagData(epc, bytes(pwd), bank, ptr * 2, cnt * 2, out);
      if (playSound) playSound(ok ? 1 : 3);
      check(ok, "readTagData returned false");
      return hex(out, out.length);
    });
  }

  @ReactMethod
  public void write(int power, int bank, int ptr, int cnt, String pwd, String data,
      boolean enableFilter, int filterBank, int filterPtr, int filterLen, String filterData,
      boolean playSound, Promise promise) {
    run(promise, () -> {
      playSoundFlag = playSound;
      // Safety: no password writes until reading and EPC writing are verified on the device.
      check(bank == 1 || bank == 3, "Writing this memory bank is disabled in this test build");
      byte[] value = bytes(data);
      check(value.length == cnt * 2, "Data length does not match word count");
      check(reader().setPower(power), "setPower returned false");
      byte[] epc = target(enableFilter, filterBank, filterPtr, filterLen, filterData);
      boolean ok = reader().writeTagData(epc, bytes(pwd), bank, ptr * 2, cnt * 2, value);
      if (playSound) playSound(ok ? 1 : 3);
      check(ok, "writeTagData returned false");
      return data;
    });
  }

  @ReactMethod
  public void lock(int power, String pwd, String code, boolean enableFilter, int filterBank,
      int filterPtr, int filterLen, String filterData, boolean playSound, Promise promise) {
    // A wrong lock code can permanently lock a tag, and SEUIC's format is not yet confirmed.
    promise.reject("SEUIC_UHF", "Tag locking is disabled in this test build");
  }

  private boolean playSoundFlag;
  HashMap<Integer, Integer> soundMap = new HashMap<Integer, Integer>();
  private SoundPool soundPool1;
  private SoundPool soundPool2;
  private float volumeRatio;
  private AudioManager am;

  private void initSound() {
    // soundPool = new SoundPool(10, AudioManager.STREAM_MUSIC, 5);
    soundPool1 = new SoundPool.Builder()
            .setMaxStreams(4)
            .build();
    soundPool2 = new SoundPool.Builder()
            .setMaxStreams(4)
            .build();
    soundMap.put(1, soundPool1.load(context, R.raw.beep, 1));
    soundMap.put(2, soundPool2.load(context, R.raw.beep_slight, 1));
    soundMap.put(3, soundPool1.load(context, R.raw.serror, 1));
    am = (AudioManager) context.getSystemService(AUDIO_SERVICE);
  }

  private void releaseSoundPool() {
    if (soundPool1 != null) {
      soundPool1.release();
      soundPool1 = null;
    }
    if (soundPool2 != null) {
      soundPool2.release();
      soundPool2 = null;
    }
  }

  @ReactMethod
  public void playSound(int id) {
    float audioMaxVolume = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
    float audioCurrentVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC);
    volumeRatio = audioCurrentVolume / audioMaxVolume;
    try {
      SoundPool soundPool;

      if (id == 2) {
        soundPool = soundPool2;
      } else {
        soundPool = soundPool1;
      }

      soundPool.play(soundMap.get(id),
              volumeRatio, // Left channel volume
              volumeRatio, // right channel volume
              1, // priority, 0 is highest
              0, // loop count, 0 = no loop, -1 = loop forever
              1 // playback speed
      );
    } catch (Exception e) {
      e.printStackTrace();
    }
  }
}

