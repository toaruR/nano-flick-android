package jp.tenari.flick;

import java.nio.file.*;
import java.util.*;

/** Scores thresholds on validation data only. */
public final class CalibrateReadingModel {
    public static void main(String[] args) throws Exception {
        Path root=Paths.get("build/reading-bench");
        List<String> lines=Files.readAllLines(root.resolve("validation.tsv"));
        for (int penalty:new int[]{0,128,256,384,512}) {
            for (int margin:new int[]{0,128,256,512}) {
                ReadingModel model=new ReadingModel(Files.newInputStream(root.resolve("kana-trigram.bin")),penalty,margin);
                int hits=0, falsePositives=0;
                for (String line:lines) {
                    String[] fields=line.split("\t");
                    List<String> readings=model.candidates(fields[1]);
                    if (fields[0].equals("typo") && readings.contains(fields[2])) hits++;
                    if (fields[0].equals("clean") && !readings.isEmpty()) falsePositives++;
                }
                System.out.printf(Locale.ROOT,"%d %d %d %d %s %s%n",penalty,margin,hits,falsePositives,
                        model.candidates("つくつて"),model.candidates("かつこう"));
            }
        }
    }
}
