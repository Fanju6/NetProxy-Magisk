package com.fanjv.netproxy.platform;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class DomesticAppTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void looseMatchesAndExcludedRoots() {
        assertTrue(DomesticApp.matches(null, "com.aliyun.drive"));
        assertTrue(DomesticApp.matches(null, "com.mx.browser"));
        assertFalse(DomesticApp.matches(null, "com.mxtech.player"));
        assertTrue(DomesticApp.matches(null, "com.mxtechnology"));
    }

    @Test public void classDefinitionsAndFirebasePriority() throws Exception {
        ByteBuffer dex = ByteBuffer.allocate(200).order(ByteOrder.LITTLE_ENDIAN);
        dex.putInt(0, 0x0a786564).putInt(56, 1).putInt(60, 112).putInt(64, 1)
            .putInt(68, 116).putInt(96, 1).putInt(100, 120).putInt(112, 152);
        dex.position(152);
        dex.put((byte) 15).put("Lcom/tencent/A;".getBytes(StandardCharsets.US_ASCII));
        assertTrue(scan(dex.array(), false));
        assertFalse(scan(dex.array(), true));
        dex.putInt(96, 0);
        assertFalse(scan(dex.array(), false));
        assertTrue(scan(new byte[15_000_001], false));
    }

    private boolean scan(byte[] dex, boolean firebase) throws Exception {
        File apk = tmp.newFile();
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(apk))) {
            zip.putNextEntry(new ZipEntry("classes2.dex"));
            zip.write(dex);
            if (firebase) zip.putNextEntry(new ZipEntry("firebase-core.properties"));
        }
        return DomesticApp.archive(apk.getPath());
    }
}
