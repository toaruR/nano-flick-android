package jp.tenari.flick;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class ApkBuildIdTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void unchangedVersionStillDistinguishesDifferentBuilds() throws IOException {
        String first = apk("first.apk", "classes.dex", "old");
        String copy = apk("copy.apk", "classes.dex", "old");
        String second = apk("second.apk", "classes.dex", "new");
        String firstId = ApkBuildId.from(first, null);
        assertEquals(12, firstId.length());
        assertEquals(firstId, ApkBuildId.from(copy, null));
        assertNotEquals(firstId, ApkBuildId.from(second, null));
    }

    @Test public void changedSplitAlsoUpdatesTheId() throws IOException {
        String base = apk("base.apk", "classes.dex", "code");
        String first = apk("first-split.apk", "resources.arsc", "old");
        String second = apk("second-split.apk", "resources.arsc", "new");
        assertNotEquals(ApkBuildId.from(base, new String[]{first}),
                ApkBuildId.from(base, new String[]{second}));
    }

    private String apk(String name, String entry, String data) throws IOException {
        File file = temp.newFile(name);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file.toPath()))) {
            zip.putNextEntry(new ZipEntry(entry));
            zip.write(data.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return file.getPath();
    }
}
