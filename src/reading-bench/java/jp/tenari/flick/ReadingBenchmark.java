package jp.tenari.flick;

import android.app.*;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.os.*;
import java.io.*;
import java.nio.channels.FileChannel;
import java.util.*;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Isolated instrumentation. It uses no input field, saved learning or UI. */
public final class ReadingBenchmark extends Instrumentation {
    private Bundle arguments;
    private Engine engine;
    private Nano nano;
    private ReadingModel model;
    private final Learning learning=new Learning();

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        arguments=args;
        start();
    }

    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            result.putString("stream","\n"+runBenchmark());
            finish(Activity.RESULT_OK,result);
        } catch (Exception e) {
            result.putString("stream","\n"+android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,result);
        } finally {
            if (nano!=null) nano.destroy(engine);
            else if (engine!=null) { try { engine.close(); } catch (IOException ignored) {} }
        }
    }

    private static final class Conversion {
        final List<String> choices;
        final Map<String,Learning.Word> corrections;

        Conversion(List<String> choices,Map<String,Learning.Word> corrections) {
            this.choices=choices;
            this.corrections=corrections;
        }
    }

    private Conversion convert(String reading) throws Exception {
        List<String> choices=normalConversion(reading);
        ReadingCorrections found;
        if (model==null) {
            found=ReadingCorrections.forConversion(engine,learning,reading,choices.get(0));
        } else {
            found=new ReadingCorrections();
            found.likely.addAll(learning.wholeCorrections(reading));
            Set<String> learned=new HashSet<>();
            for (Learning.Word word:found.likely) learned.add(word.reading);
            for (String candidate:model.candidates(reading)) {
                if (learned.contains(candidate)) continue;
                StringBuilder kana=new StringBuilder();
                for (char c:candidate.toCharArray()) kana.append(c>='ぁ' && c<='ゖ' ? (char)(c+96) : c);
                for (String text:normalConversion(candidate)) {
                    if (text.equals(candidate) || text.contentEquals(kana)) continue;
                    found.likely.add(new Learning.Word(candidate,text,text,false,false));
                    break;
                }
            }
        }
        return new Conversion(choices,found.addTo(choices,1));
    }

    private List<String> normalConversion(String reading) throws Exception {
        CompletableFuture<String[]> response=new CompletableFuture<>();
        nano.request("",reading,response::complete);
        return Engine.merge(reading,Collections.emptyMap(),response.get(55,TimeUnit.SECONDS),
                engine.candidates(reading,Collections.emptyMap()));
    }

    private static int pss() {
        Debug.MemoryInfo memory=new Debug.MemoryInfo();
        Debug.getMemoryInfo(memory);
        return memory.getTotalPss();
    }

    private String runBenchmark() throws Exception {
        Context app=getTargetContext();
        boolean useModel=app.getPackageName().endsWith(".model");
        AssetFileDescriptor fd=app.getAssets().openFd("words.mmap");
        FileInputStream file=fd.createInputStream();
        try {
            engine=new Engine(BlockDictionary.open(file.getChannel(),fd.getStartOffset(),fd.getLength(),file));
        } catch (IOException | RuntimeException e) {
            try { file.close(); } catch (IOException ignored) {}
            throw e;
        }
        if (useModel) {
            model=new ReadingModel(app.getAssets().open("kana-trigram.bin"),
                    Integer.parseInt(arguments.getString("penalty","128")),
                    Integer.parseInt(arguments.getString("margin","128")));
            nano=new Nano(app);
        } else {
            CompletableFuture<File> lexiconReady=new CompletableFuture<>();
            nano=new Nano(app,lexiconReady::complete);
            File lexicon=lexiconReady.get(60,TimeUnit.SECONDS);
            engine.buildAndAttachReadingIndex(lexicon,new File(lexicon.getParentFile(),ReadingIndex.FILE_NAME));
        }
        learning.commit("ちゅっぱちゃっぷす","チュッパチャップス","チュッパチャップス",
                true,false,Collections.emptyList());
        String[][] smoke={
                {"つくつて","つくって","作って"},
                {"かつこう","がっこう","学校"},
                {"ちゆつはちやつふす","ちゅっぱちゃっぷす","チュッパチャップス"}
        };
        StringBuilder log=new StringBuilder("variant="+(useModel ? "model" : "dictionary")+"\n");
        for (String[] item:smoke) {
            Conversion converted=convert(item[0]);
            Learning.Word correction=converted.corrections.get(item[2]);
            log.append("smoke=").append(item[0]).append("\t").append(item[2]).append("\t")
                    .append(converted.choices.indexOf(item[2])).append("\t")
                    .append(correction==null ? "" : correction.reading).append("\t")
                    .append(converted.corrections.keySet()).append("\n");
        }

        List<String[]> cases=new ArrayList<>();
        try (BufferedReader reader=new BufferedReader(new InputStreamReader(
                app.getAssets().open("reading-bench-test.tsv"),UTF_8))) {
            String line;
            while ((line=reader.readLine())!=null) cases.add(line.split("\t",4));
        }
        Collections.shuffle(cases,new Random(519));
        for (int i=0;i<24;i++) convert(cases.get(i)[1]);
        Thread.sleep(250);
        log.append("pss_warm_idle_kib=").append(pss()).append("\n");
        List<Long> timings=new ArrayList<>(), typoTimings=new ArrayList<>(), cleanTimings=new ArrayList<>();
        List<Integer> memory=new ArrayList<>();
        int typo=0, clean=0, readHit=0, textHit=0, falsePositive=0;
        for (int i=0;i<cases.size();i++) {
            String[] item=cases.get(i);
            long start=System.nanoTime();
            Conversion converted=convert(item[1]);
            long elapsed=System.nanoTime()-start;
            timings.add(elapsed);
            if (item[0].equals("typo")) {
                typo++;
                typoTimings.add(elapsed);
                if (converted.corrections.values().stream().anyMatch(word -> word.reading.equals(item[2]))) readHit++;
                if (converted.choices.contains(item[3])) textHit++;
            } else {
                clean++;
                cleanTimings.add(elapsed);
                if (!converted.corrections.isEmpty()) falsePositive++;
            }
            if (i%40==39) memory.add(pss());
        }
        log.append("counts=").append(typo).append(",").append(clean).append("\n");
        log.append("hits_reading=").append(readHit).append("\n");
        log.append("hits_surface=").append(textHit).append("\n");
        log.append("false_positive=").append(falsePositive).append("\n");
        log.append(stats("all",timings)).append(stats("typo",typoTimings)).append(stats("clean",cleanTimings));
        log.append("pss_samples_kib=").append(memory).append("\n");
        return log.toString();
    }

    private static String stats(String name,List<Long> values) {
        Collections.sort(values);
        return String.format(Locale.ROOT,"%s_p50_ms=%.3f%n%s_p95_ms=%.3f%n",name,
                values.get(values.size()/2)/1e6,name,
                values.get((int)Math.ceil(.95*values.size())-1)/1e6);
    }
}
