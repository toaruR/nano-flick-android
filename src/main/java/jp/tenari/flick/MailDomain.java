package jp.tenari.flick;

import java.util.*;

/** メールアドレスの「@」から後ろ。名前に続かない「@」は SNS の ID などとみなし、扱わない。 */
final class MailDomain {
    private MailDomain() {}

    /** 名前に使う字。 */
    static boolean isName(char c) { return Engine.isAsciiAlphanumeric(c) || "._%+-".indexOf(c)>=0; }

    static boolean endsWithName(String text) {
        return !text.isEmpty() && isName(text.charAt(text.length()-1));
    }

    /** 「@」を含み、ASCII だけでできている。 */
    static boolean isPlainAddress(String text) {
        return text.indexOf('@')>=0 && text.chars().allMatch(c -> c<0x80);
    }

    /** 打ち終えたドメイン。「@」から始まる。context は text の前にある文字。 */
    static List<String> domains(String text,String context) {
        List<String> found=new ArrayList<>();
        for (int at=text.indexOf('@');at>=0;at=text.indexOf('@',at+1)) {
            if (!followsName(at,text,context)) continue;
            int end=at+1;
            while (end<text.length() && isBody(text.charAt(end))) end++;
            while (end>at+1 && ".-".indexOf(text.charAt(end-1))>=0) end--;
            if (isWhole(text.substring(at+1,end))) found.add(text.substring(at,end));
        }
        return found;
    }

    /** 末尾の打ちかけのドメイン。「@」だけのときも返す。なければ null。 */
    static String typing(String text,String context) {
        int at=text.lastIndexOf('@');
        if (at<0 || !followsName(at,text,context)) return null;
        for (int i=at+1;i<text.length();i++) if (!isBody(text.charAt(i))) return null;
        return text.substring(at);
    }

    private static boolean isBody(char c) { return Engine.isAsciiAlphanumeric(c) || c=='.' || c=='-'; }

    private static boolean followsName(int at,String text,String context) {
        return endsWithName(at>0 ? text.substring(0,at) : context);
    }

    /** 「.」で 2 つ以上に分かれ、最後が英字 2 字以上。 */
    private static boolean isWhole(String body) {
        String[] labels=body.split("\\.",-1);
        if (labels.length<2) return false;
        for (String label:labels) if (label.isEmpty()) return false;
        String last=labels[labels.length-1];
        return last.length()>=2 && last.chars().allMatch(c -> c>='A' && c<='Z' || c>='a' && c<='z');
    }
}
