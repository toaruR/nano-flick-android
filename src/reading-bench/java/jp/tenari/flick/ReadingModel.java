package jp.tenari.flick;

import java.io.*;
import java.util.*;

/** A quantized character language model over correct readings. */
final class ReadingModel {
    private static final int BEAM = 12;
    private static final int LIMIT = 3;
    private final int editPenalty, margin;
    private final int size;
    private final char[] chars;
    private final short[] weights;
    private final char[][] variants;

    ReadingModel(InputStream stream, int editPenalty, int margin) throws IOException {
        this.editPenalty=editPenalty;
        this.margin=margin;
        try (DataInputStream in=new DataInputStream(new BufferedInputStream(stream))) {
            size=in.readUnsignedShort();
            chars=new char[size];
            for (int i=1;i<size;i++) chars[i]=in.readChar();
            weights=new short[size*size*size];
            for (int i=0;i<weights.length;i++) weights[i]=in.readShort();
        }
        variants=new char[size][];
        for (int i=1;i<size;i++) {
            StringBuilder allowed=new StringBuilder().append(chars[i]);
            for (int j=1;j<size;j++)
                if (j!=i && Engine.baseKana(chars[j])==chars[i]) allowed.append(chars[j]);
            variants[i]=allowed.toString().toCharArray();
        }
    }

    private int index(char c) {
        int found=Arrays.binarySearch(chars,c);
        return Math.max(0,found);
    }

    private int score(int a,int b,int c) {
        return weights[(a*size+b)*size+c];
    }

    private static final class Path {
        final String text;
        final int previous,current,score;

        Path(String text,int previous,int current,int score) {
            this.text=text;
            this.previous=previous;
            this.current=current;
            this.score=score;
        }
    }

    List<String> candidates(String typed) {
        if (typed.length()<2 || typed.length()>24) return Collections.emptyList();
        List<Path> paths=Collections.singletonList(new Path("",0,0,0));
        int original=0, previous=0, current=0;
        for (int i=0;i<typed.length();i++) {
            char key=typed.charAt(i);
            int exact=index(key);
            if (exact==0) return Collections.emptyList();
            original+=score(previous,current,exact);
            previous=current;
            current=exact;
            boolean last=i==typed.length()-1;
            List<Path> next=new ArrayList<>();
            for (Path path:paths) for (char option:variants[exact]) {
                int id=index(option);
                int cost=path.score+score(path.previous,path.current,id);
                if (option!=key) cost-=editPenalty;
                if (last) cost+=score(path.current,id,0);
                next.add(new Path(path.text+option,path.current,id,cost));
            }
            next.sort(Comparator.comparingInt((Path p) -> p.score).reversed());
            paths=next.subList(0,Math.min(BEAM,next.size()));
        }
        original+=score(previous,current,0);
        List<String> result=new ArrayList<>();
        for (Path path:paths) {
            if (path.score<=original+margin || result.size()==LIMIT) break;
            if (!path.text.equals(typed)) result.add(path.text);
        }
        return result;
    }
}
