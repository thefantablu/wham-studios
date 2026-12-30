package io.github.thefantablu.wham;

import android.Manifest;
import android.content.Context;
import android.media.*;
import com.getcapacitor.*;
import com.getcapacitor.annotation.*;
import java.io.*;
import java.nio.*;

@CapacitorPlugin(name = "WhamMic", permissions = { @Permission(alias = "mic", strings = { Manifest.permission.RECORD_AUDIO }) })
public class WhamMicPlugin extends Plugin {
    private volatile boolean on;
    private volatile float peak;
    private Thread thread;
    private AudioRecord rec;
    private File file;

    private AudioManager am() { return (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE); }

    private String label(AudioDeviceInfo d) {
        switch (d.getType()) {
            case AudioDeviceInfo.TYPE_BUILTIN_MIC: return "Phone mic " + d.getAddress();
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return "Phone speaker";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: return "Bluetooth: " + d.getProductName();
            case AudioDeviceInfo.TYPE_WIRED_HEADSET: return "Wired headset";
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES: return "Wired headphones";
            case AudioDeviceInfo.TYPE_USB_DEVICE:
            case AudioDeviceInfo.TYPE_USB_HEADSET: return "USB: " + d.getProductName();
            default: return null;
        }
    }

    private JSArray list(int flag) {
        JSArray a = new JSArray();
        for (AudioDeviceInfo d : am().getDevices(flag)) {
            String n = label(d);
            if (n == null) continue;
            JSObject o = new JSObject();
            o.put("id", d.getId());
            o.put("name", n.trim());
            a.put(o);
        }
        return a;
    }

    @PluginMethod
    public void devices(PluginCall call) {
        JSObject r = new JSObject();
        r.put("inputs", list(AudioManager.GET_DEVICES_INPUTS));
        r.put("outputs", list(AudioManager.GET_DEVICES_OUTPUTS));
        call.resolve(r);
    }

    @PluginMethod
    public void start(PluginCall call) {
        if (getPermissionState("mic") != PermissionState.GRANTED) requestPermissionForAlias("mic", call, "allowed");
        else begin(call);
    }

    @PermissionCallback
    private void allowed(PluginCall call) {
        if (getPermissionState("mic") == PermissionState.GRANTED) begin(call);
        else call.reject("Microphone permission denied");
    }

    private void begin(PluginCall call) {
        try {
            if (on) { call.reject("Already recording"); return; }
            String mode = call.getString("mode", "raw");
            boolean raw = "true".equals(am().getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
            AudioFormat format = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build();
            rec = new AudioRecord.Builder()
                .setAudioSource("camera".equals(mode) ? MediaRecorder.AudioSource.CAMCORDER
                    : raw && !"voice".equals(mode) ? MediaRecorder.AudioSource.UNPROCESSED : MediaRecorder.AudioSource.VOICE_RECOGNITION)
                .setAudioFormat(format).setBufferSizeInBytes(192000).build();
            int want = call.getInt("id", 0);
            AudioDeviceInfo pick = null;
            for (AudioDeviceInfo d : am().getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                if (d.getId() == want) { pick = d; break; }
                if (pick == null && d.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) pick = d;
            }
            if (pick != null) rec.setPreferredDevice(pick);
            file = new File(getContext().getCacheDir(), "take.wav");
            final OutputStream out = new BufferedOutputStream(new FileOutputStream(file));
            out.write(new byte[44]);
            rec.startRecording();
            on = true;
            thread = new Thread(() -> {
                float[] in = new float[960];
                ByteBuffer bytes = ByteBuffer.allocate(3840).order(ByteOrder.LITTLE_ENDIAN);
                try {
                    while (on) {
                        int n = rec.read(in, 0, in.length, AudioRecord.READ_BLOCKING);
                        if (n <= 0) continue;
                        bytes.clear();
                        float top = 0;
                        for (int i = 0; i < n; i++) { bytes.putFloat(in[i]); top = Math.max(top, Math.abs(in[i])); }
                        peak = top;
                        out.write(bytes.array(), 0, n * 4);
                    }
                    out.close();
                } catch (IOException e) { on = false; }
            });
            thread.start();
            JSObject r = new JSObject();
            r.put("device", pick == null ? "Phone mic" : label(pick));
            call.resolve(r);
        } catch (Exception e) { call.reject("Could not start the mic: " + e.getMessage()); }
    }

    @PluginMethod
    public void level(PluginCall call) {
        JSObject r = new JSObject();
        r.put("peak", peak);
        call.resolve(r);
    }

    @PluginMethod
    public void stop(PluginCall call) {
        try {
            on = false;
            thread.join();
            rec.stop();
            rec.release();
            int n = (int) file.length() - 44;
            ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            h.put("RIFF".getBytes()).putInt(36 + n).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 3).putShort((short) 1)
                .putInt(48000).putInt(192000).putShort((short) 4).putShort((short) 32).put("data".getBytes()).putInt(n);
            RandomAccessFile f = new RandomAccessFile(file, "rw");
            f.write(h.array());
            f.close();
            JSObject r = new JSObject();
            r.put("path", file.getAbsolutePath());
            call.resolve(r);
        } catch (Exception e) { call.reject("Could not save the take: " + e.getMessage()); }
    }
}
