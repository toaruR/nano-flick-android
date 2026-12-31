package jp.tenari.flick;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

final class ApkBuildId {
    static String from(String baseApk, String[] splitApks) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
        include(digest, baseApk);
        if (splitApks != null) {
            for (String split : splitApks) include(digest, split);
        }
        byte[] hash = digest.digest();
        StringBuilder id = new StringBuilder(12);
        for (int i = 0; i < 6; i++) id.append(String.format(Locale.ROOT, "%02x", hash[i] & 0xff));
        return id.toString();
    }

    private static void include(MessageDigest digest, String apkPath) throws IOException {
        try (ZipFile apk = new ZipFile(apkPath)) {
            // 辞書やモデルを展開せずに、APK の目録から格納された内容を区別する。
            digest.update((byte) 0);
            Enumeration<? extends ZipEntry> entries = apk.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String record = entry.getName() + "\0" + entry.getSize() + "\0" + entry.getCrc() + "\0";
                digest.update(record.getBytes(StandardCharsets.UTF_8));
            }
        }
    }
}
