package jp.tenari.flick;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Nano {
    static final String MODEL_DIR = "nano-1033a602";
    private static native long open(byte[] path);
    private static native byte[] convert(long handle, byte[] context, byte[] reading, boolean reset);
    private static native void close(long handle);
    private static native long openClauses(long handle, byte[] context, byte[] reading, byte[] shown);
    private static native void freeClauses(long clauses);
    private static native byte[][] segments(long handle, long clauses, int index, int delta);
    private static native byte[][] options(long handle, long clauses, int index);

    static final class ClauseResult {
        final int index;
        final String[] segments, options;

        ClauseResult(int index, byte[][] segments, byte[][] options) {
            this.index=index;
            this.segments=decode(segments);
            this.options=decode(options);
        }
    }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile int generation;
    private long handle;
    private long clauses;
    private String previous;

    Nano(Context app) {
        this(app, null);
    }

    Nano(Context app, Consumer<File> onLexiconReady) {
        worker.execute(() -> {
            try {
                System.loadLibrary("nano");
                File dir = new File(app.getNoBackupFilesDir(), MODEL_DIR);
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
                if (onLexiconReady != null) onLexiconReady.accept(new File(dir, "lexicon.dict"));
                handle=open(dir.getAbsolutePath().getBytes(UTF_8));
            } catch (IOException | LinkageError e) {
                android.util.Log.w("Nano","Model unavailable",e);
            }
        });
    }

    void cancel() { generation++; }

    private static String[] decode(byte[][] data) {
        if (data==null) return new String[0];
        String[] texts=new String[data.length];
        for (int i=0;i<data.length;i++) texts[i]=new String(data[i],UTF_8);
        return texts;
    }

    void editClauses(String context,String reading,String shown,int index,int delta,boolean move,
            Consumer<ClauseResult> receive) {
        int id=++generation;
        worker.execute(() -> {
            if (id!=generation) return;
            int focus=index;
            byte[][] parts=null;
            if (handle!=0) {
                previous=null;
                if (index<0) {
                    freeClauses(clauses);
                    clauses=openClauses(handle,context.getBytes(UTF_8),reading.getBytes(UTF_8),shown.getBytes(UTF_8));
                }
                if (clauses!=0) {
                    parts=segments(handle,clauses,0,0);
                    if (parts!=null && parts.length>0) {
                        int count=parts.length/2;
                        focus=move ? Math.max(0,Math.min(count-1,index<0 ? (delta<0 ? count-1 : 0) : index+delta))
                                   : Math.max(0,index);
                        int resize=delta;
                        if (!move && index<0 && delta<0)
                            resize=reading.length()-1-Integer.parseInt(new String(parts[0],UTF_8));
                        if (!move && resize!=0) {
                            byte[][] changed=segments(handle,clauses,focus,resize);
                            if (changed!=null) parts=changed;
                        }
                    }
                }
            }
            ClauseResult result=parts==null || parts.length==0 ? null :
                    new ClauseResult(focus,parts,options(handle,clauses,focus));
            main.post(() -> { if (id==generation) receive.accept(result); });
        });
    }

    void allOptions(String context,String reading,String shown,Consumer<String[]> receive) {
        int id=++generation;
        worker.execute(() -> {
            if (id!=generation || handle==0) return;
            long temporary=openClauses(handle,context.getBytes(UTF_8),reading.getBytes(UTF_8),shown.getBytes(UTF_8));
            previous=null;
            if (temporary==0) return;
            String[] texts=decode(options(handle,temporary,-1));
            freeClauses(temporary);
            main.post(() -> { if (id==generation) receive.accept(texts); });
        });
    }

    void clearClauses() {
        cancel();
        worker.execute(() -> {
            if (clauses!=0) freeClauses(clauses);
            clauses=0;
        });
    }

    void splitClauses(String context,String reading,String text,boolean composing,Consumer<String[]> receive) {
        int id=generation;
        worker.execute(() -> {
            if (handle==0 || composing && id!=generation) return;
            long temporary=openClauses(handle,context.getBytes(UTF_8),reading.getBytes(UTF_8),text.getBytes(UTF_8));
            previous=null;
            if (temporary==0) return;
            try {
                String[] parts=decode(segments(handle,temporary,0,0));
                main.post(() -> { if (!composing || id==generation) receive.accept(parts); });
            } finally {
                freeClauses(temporary);
            }
        });
    }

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
        destroy(null);
    }

    void destroy(Closeable afterClose) {
        cancel();
        worker.execute(() -> {
            if (clauses!=0) freeClauses(clauses);
            if (handle!=0) close(handle);
            if (afterClose!=null) {
                try { afterClose.close(); } catch (IOException ignored) {}
            }
        });
        worker.shutdown();
    }
}
