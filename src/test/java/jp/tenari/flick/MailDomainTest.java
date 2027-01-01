package jp.tenari.flick;

import java.util.*;
import java.util.stream.Collectors;
import org.junit.Test;
import static org.junit.Assert.*;

public class MailDomainTest {
    private static List<String> learned(String reading,String text,String context) {
        Learning learning=new Learning();
        learning.useDomains(reading,text,context);
        return learning.predictions("x@","x@").stream().map(word -> word.text.substring(1)).collect(Collectors.toList());
    }

    private static List<String> learned(String reading) { return learned(reading,reading,""); }

    private static List<String> predict(Learning learning,String reading,String shown,String context) {
        return learning.predictions(reading,shown,context).stream().map(word -> word.text).collect(Collectors.toList());
    }

    private static String repeat(int count) { return String.join("",Collections.nCopies(count,"a")); }

    @Test public void onlyWholeMailDomainsAreLearned() {
        assertEquals(Arrays.asList("@mail.example.co.jp"),learned("taro.yamada@mail.example.co.jp"));
        assertEquals(Arrays.asList("@example.com"),learned("れんらくはtaro@example.comへ","連絡はtaro@example.comへ",""));
        assertEquals(Arrays.asList("@example.com"),learned("@example.com","@example.com","taro"));
        assertEquals(Arrays.asList("@example.com"),learned("taro@example.com."));
        assertEquals(Arrays.asList("@example.com"),learned("taro@Example.com"));
        // SNS の ID、打ちかけ、変換で変わったもの
        for (String text:new String[]{"@taro","@taro.yamada","よろしく@taro","よろしく@taro.yamada",
                "taro@example","taro@example.c","taro@example.c1","taro@example..com","taro@"})
            assertTrue(text,learned(text).isEmpty());
        assertTrue(learned("taro@example.com","taro＠example.com","").isEmpty());
        // 「@」の後ろは 24 字まで
        assertEquals(1,learned("taro@"+repeat(20)+".com").size());
        assertTrue(learned("taro@"+repeat(21)+".com").isEmpty());
    }

    @Test public void domainsFollowTheConvertedTextNewestFirst() {
        Learning learning=new Learning();
        for (String domain:new String[]{"a.example","b.example","c.example","d.example","b.example"})
            learning.useDomains("x@"+domain,"x@"+domain,"");
        assertEquals(Arrays.asList("連絡はy@b.example","連絡はy@d.example","連絡はy@c.example"),
                predict(learning,"れんらくはy@","連絡はy@",""));
        assertEquals(Arrays.asList("y@a.example"),predict(learning,"y@a","y@a",""));
        assertEquals(Arrays.asList("y@a.example"),predict(learning,"y@A","y@A",""));
        assertTrue(predict(learning,"y@a.example","y@a.example","").isEmpty());
        assertTrue(predict(learning,"y@","y＠","").isEmpty());
        // 名前を先に確定していれば、「@」だけでも出す
        assertEquals(3,predict(learning,"@","@","taro").size());
        assertTrue(predict(learning,"@","@","").isEmpty());
        assertTrue(predict(learning,"@","@","よろしく").isEmpty());
        assertTrue(predict(learning,"よろしく@","よろしく@","").isEmpty());
    }

    @Test public void addressIsNotLearnedInPieces() {
        Learning learning=new Learning();
        String address="taro@example.com";
        List<Learning.Word> parts=Arrays.asList(new Learning.Word("taro","taro","taro",false,false),
                new Learning.Word("@example.com","@example.com","@example.com",false,false));
        Learning.Commit commit=learning.commit(address,address,address,false,true,parts);
        learning.addParts(address,address,parts,commit,learning.generation());
        assertTrue(learning.known("taro","taro").isEmpty());
        assertFalse(learning.known(address,address).isEmpty());
        assertTrue(learning.known("@example.com","@example.com").isEmpty());
        learning.useDomains(address,address,"");
        assertEquals(1,learning.known("@example.com","@example.com").size());
        // 候補から選んで確定しても、ドメインは 1 件のまま
        learning.commit("@example.com","@example.com","@example.com",true,false,Collections.emptyList());
        learning.useDomains("@example.com","@example.com","hanako");
        assertEquals(1,learning.known("@example.com","@example.com").size());
        assertFalse(learning.known("@example.com","@example.com").get(0).chosen);
    }

    @Test public void accountNameIsNotLearnedFromPieces() {
        Learning learning=new Learning();
        learning.commit("よろしく@taro","よろしく@taro","よろしく@taro",false,false,Arrays.asList(
                new Learning.Word("よろしく","よろしく","よろしく",false,false),
                new Learning.Word("@taro","@taro","@taro",false,false)));
        assertTrue(learning.known("@taro","@taro").isEmpty());
        assertTrue(predict(learning,"hanako@","hanako@","").isEmpty());
    }

    @Test public void domainCanBeForgotten() {
        Learning learning=new Learning();
        learning.useDomains("taro@example.com","taro@example.com","");
        Learning.Word prediction=learning.predictions("hanako@","hanako@").get(0);
        assertEquals("hanako@example.com",prediction.reading);
        LearnedCandidate candidate=learning.learnedWord(prediction.text,prediction);
        assertNotNull(candidate);
        assertEquals(Collections.singletonList("@example.com"),candidate.words());
        learning.forget(candidate);
        assertTrue(learning.isEmpty());

        learning.useDomains("taro@example.com","taro@example.com","");
        learning.clear();
        assertTrue(predict(learning,"hanako@","hanako@","").isEmpty());
    }

    @Test public void domainsShareTheLimitWithUnchosenWords() {
        Learning learning=new Learning();
        for (int i=0;i<501;i++) learning.useDomains("x@d"+i+".example","x@d"+i+".example","");
        assertTrue(learning.known("@d0.example","@d0.example").isEmpty());
        assertEquals(1,learning.known("@d1.example","@d1.example").size());
        assertEquals(1,learning.known("@d500.example","@d500.example").size());
    }

    @Test public void typedAddressStaysFirst() {
        List<String> merged=Engine.merge("taro@ex",Collections.emptyMap(),
                new String[]{"taro@example.com","taro@ex"},Collections.singletonList("taro@ex"));
        assertEquals("taro@ex",merged.get(0));
    }
}
