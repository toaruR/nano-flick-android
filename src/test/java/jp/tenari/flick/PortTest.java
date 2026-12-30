package jp.tenari.flick;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class PortTest {
    @Test public void dictionaryReadingIsNormalizedAndValidated() {
        UserDictionary.Word word=UserDictionary.Word.create(" ガｯｺｳ ", " 学校 ");
        assertNotNull(word);
        assertEquals("がっこう",word.reading);
        assertEquals("学校",word.text);
        assertNull(UserDictionary.Word.create("ーと","語"));
        assertNull(UserDictionary.Word.create("東京","語"));
        assertNull(UserDictionary.Word.create("とうきょう"," "));
        assertEquals('ば',Engine.modified('は',1));
        assertEquals('ぱ',Engine.modified('は',3));
        assertEquals('っ',Engine.modified('つ',0));
    }

    @Test public void controlsAndSharedEdges() {
        Mesh mesh=new Mesh();
        for (int i=0;i<=10;i++) {
            float x=i/10f;
            assertEquals(x,mesh.at(x,.25f,0),.00001f);
            assertEquals(.25f,mesh.at(x,.25f,1),.00001f);
        }
        mesh.move(4,.66f,.43f);
        assertEquals(.66f,mesh.at(.5f,.5f,0),.00001f);
        assertEquals(.62f,mesh.at(.5f,.25f,0),.00001f);
        mesh.move(4,1,1);
        assertTrue(mesh.valid());
        assertEquals(.66f,mesh.at(.5f,.5f,0),.00001f);
        mesh.reset();
        assertEquals(.5f,mesh.at(.5f,.5f,0),.00001f);
    }

    @Test public void roundsEveryCornerAndUsesMoreTrimOnSharperCorners() {
        assertEquals(20,cornerTrim(30),.0001);
        assertEquals(20,cornerTrim(40),.0001);
        assertEquals(19.52,cornerTrim(42),.0001);
        assertEquals(14,cornerTrim(65),.0001);
        assertEquals(8,cornerTrim(90),.0001);
        assertEquals(8,cornerTrim(120),.0001);
        assertEquals(8,Board.cornerTrimDp(1,0,1,.1),.0001);
        assertEquals(0,Board.cornerTrimDp(0,0,1,-1),.0001);
        assertEquals(0,Board.cornerTrimDp(1,0,-1,0),.0001);
    }

    private static float cornerTrim(double degrees) {
        double angle=Math.toRadians(degrees);
        return Board.cornerTrimDp(1,0,Math.cos(angle),-Math.sin(angle));
    }

    @Test public void warpedCornersCanMoveFurtherInwardWithoutCollapsing() {
        float[] warped={
                .225f,.142f, .516f,.117f, .793f,.223f,
                .184f,.412f, .511f,.460f, .797f,.486f,
                .221f,.703f, .481f,.806f, .749f,.765f
        };
        for (int corner : new int[]{0,2,6,8}) {
            Mesh mesh=new Mesh();
            System.arraycopy(warped,0,mesh.p,0,warped.length);
            int index=2*corner;
            float x=warped[index]+(corner%3==0 ? .025f : -.025f);
            float y=warped[index+1]+(corner<3 ? .025f : -.025f);
            mesh.move(corner,x,y);
            assertEquals(x,mesh.p[index],.00001f);
            assertEquals(y,mesh.p[index+1],.00001f);

            int rowEdge=corner<3 ? 1 : 7;
            int columnEdge=corner%3==0 ? 3 : 5;
            for (int i=0;i<9;i++) {
                if (i==corner) continue;
                float factor=i==rowEdge || i==columnEdge ? .5f : 0;
                assertEquals(warped[2*i]+(x-warped[index])*factor,mesh.p[2*i],.00001f);
                assertEquals(warped[2*i+1]+(y-warped[index+1])*factor,mesh.p[2*i+1],.00001f);
            }
        }
    }

    @Test public void cornerStopsBeforeCollapsingAndEdgesFollowTheActualMovement() {
        Mesh mesh=new Mesh();
        mesh.move(0,1,1);
        assertTrue(mesh.valid());
        assertTrue(mesh.p[0]>0 && mesh.p[0]<1);
        assertEquals(.5f+mesh.p[0]*.5f,mesh.p[2],.00001f);
        assertEquals(mesh.p[1]*.5f,mesh.p[3],.00001f);
        assertEquals(mesh.p[0]*.5f,mesh.p[6],.00001f);
        assertEquals(.5f+mesh.p[1]*.5f,mesh.p[7],.00001f);
    }

    @Test public void learnedThenModelThenRemainingDictionary() {
        List<String> dict=Arrays.asList("橋","はし","箸");
        String[] ai={"箸","端","橋"};
        assertEquals(Arrays.asList("箸","端","橋","はし"),
                Engine.merge("はし",Collections.emptyMap(),ai,dict));
        assertEquals(Arrays.asList("橋","箸","端","はし"),
                Engine.merge("はし",Collections.singletonMap("はし","橋"),ai,dict));
        assertEquals("い",Engine.merge("い",Collections.emptyMap(),new String[]{"伊"},
                Collections.singletonList("い")).get(0));
    }

    @Test public void movingTheBoardPreservesItsShapeUntilItReachesAnEdge() {
        Mesh mesh=new Mesh();
        float[] size=mesh.moveAll(mesh.p.clone(),.20f,0,0,0,1,1);
        assertEquals(.8f,size[0],.00001f);
        assertEquals(.20f,mesh.at(0,0,0),.00001f);
        assertEquals(1,mesh.at(1,1,0),.00001f);
        size=mesh.moveAll(mesh.p.clone(),-.10f,0,.2f,0,1,1);
        assertEquals(1,size[0],.00001f);
        assertEquals(.10f,mesh.at(0,0,0),.00001f);
        assertEquals(.90f,mesh.at(1,1,0),.00001f);
        mesh.moveAll(mesh.p.clone(),-1,1,.1f,0,.9f,1);
        assertTrue(mesh.valid());
    }
}
