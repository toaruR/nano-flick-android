package jp.tenari.flick;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Nano {
    private static native long open(byte[] path);
    private static native byte[] convert(long handle, byte[] context, byte[] reading, boolean reset);
    private static native void close(long handle);

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile int generation;
    private long handle;
    private String previous;

    Nano(Context app, Consumer<Boolean> ready) {
        worker.execute(() -> {
            try {
                System.loadLibrary("nano");
                File dir = new File(app.getNoBackupFilesDir(),"nano-1033a602");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException();
                for (String name : new String[]{"config.json","model.safetensors","lexicon.dict","vocab.json"}) {
                    File dest = new File(dir,name);
                    if (dest.isFile()) continue;
                    File tmp = new File(dir,name+".tmp");
                    try (InputStream in = app.getAssets().open(name);
                         OutputStream out = new FileOutputStream(tmp)) {
                        byte[] buffer = new byte[65536];
                        int n;
                        while ((n=in.read(buffer))!=-1) out.write(buffer,0,n);
                    }
                    if (!tmp.renameTo(dest)) throw new IOException();
                }
                handle=open(dir.getAbsolutePath().getBytes(UTF_8));
            } catch (IOException | LinkageError e) {
                android.util.Log.w("Nano","Model unavailable",e);
            }
            boolean ok=handle!=0;
            main.post(() -> ready.accept(ok));
        });
    }

    void cancel() { generation++; }

    void request(String context, String reading, Consumer<String[]> receive) {
        int id=++generation;
        worker.execute(() -> {
            if (id!=generation || handle==0) return;
            byte[] bytes=convert(handle,context.getBytes(UTF_8),reading.getBytes(UTF_8),
                    !context.equals(previous));
            previous=context;
            if (bytes!=null && bytes.length>0) main.post(() -> {
                if (id==generation) receive.accept(new String(bytes,UTF_8).split("\n"));
            });
        });
    }

    void destroy() {
        cancel();
        worker.execute(() -> { if (handle!=0) close(handle); });
        worker.shutdown();
    }
}
