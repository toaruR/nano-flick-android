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
