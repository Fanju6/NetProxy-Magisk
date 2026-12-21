package com.fanjv.netproxy.platform;

import android.content.pm.ComponentInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

// Prefixes and heuristics adapted from concord-net/FlClash dc3f62015919
// (ChinaPackageMatcher and PackageResolver, GPL-3.0).
final class DomesticApp {
    private static final String[] SKIP = {
        "com.google", "com.android.chrome", "com.android.vending", "com.microsoft",
        "com.apple", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.ss.android.ugc.tiktok.lite",
        "com.tiktok.lite.go", "com.mxtech", "com.stubhub",
    };
    private static final String[] KNOWN = {
        "com.tencent", "com.alibaba", "com.umeng", "com.qihoo",
        "com.ali", "com.alipay", "com.amap", "com.sina",
        "com.weibo", "com.vivo", "com.xiaomi", "com.huawei",
        "com.taobao", "com.secneo", "s.h.e.l.l", "com.stub",
        "com.kiwisec", "com.secshell", "com.wrapper", "cn.securitystack",
        "com.mogosec", "com.secoen", "com.netease", "com.mx",
        "com.qq.e", "com.baidu", "com.bytedance", "com.bugly",
        "com.miui", "com.oppo", "com.coloros", "com.iqoo",
        "com.meizu", "com.gionee", "cn.nubia", "com.oplus",
        "andes.oplus", "com.unionpay", "cn.wps",
    };

    static boolean matches(PackageManager manager, String name) {
        for (String root : SKIP) {
            if (name.equals(root) || name.startsWith(root + ".")) return false;
        }
        if (known(name)) return true;
        try {
            PackageInfo info = manager.getPackageInfo(name, PackageManager.GET_ACTIVITIES |
                PackageManager.GET_SERVICES | PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS);
            return known(info.activities) || known(info.services) || known(info.receivers) ||
                known(info.providers) || archive(info.applicationInfo.publicSourceDir);
        } catch (PackageManager.NameNotFoundException | IOException | RuntimeException ignored) {
            return false;
        }
    }

    private static boolean known(ComponentInfo[] components) {
        if (components != null) {
            for (ComponentInfo component : components) if (known(component.name)) return true;
        }
        return false;
    }

    private static boolean known(String name) {
        for (String prefix : KNOWN) if (name.startsWith(prefix)) return true;
        return false;
    }

    static boolean archive(String path) throws IOException {
        try (ZipFile apk = new ZipFile(path)) {
            Enumeration<? extends ZipEntry> entries = apk.entries();
            while (entries.hasMoreElements()) {
                if (entries.nextElement().getName().startsWith("firebase-")) return false;
            }
            entries = apk.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.startsWith("classes") || !name.endsWith(".dex")) continue;
                if (entry.getSize() > 15_000_000L) return true;
                if (entry.getSize() < 112) continue;
                byte[] bytes = new byte[(int) entry.getSize()];
                try (DataInputStream input = new DataInputStream(apk.getInputStream(entry))) {
                    input.readFully(bytes);
                }
                if (dex(bytes)) return true;
            }
        }
        return false;
    }

    // Read only class_defs -> type_ids -> string_ids. Never load application code.
    private static boolean dex(byte[] bytes) {
        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (data.getInt(0) != 0x0a786564) return false;
        int strings = data.getInt(60), types = data.getInt(68), classes = data.getInt(100);
        int count = data.getInt(96);
        if (classes < 0 || count > (bytes.length - classes) / 32) return false;
        for (int i = 0; i < count; i++) {
            int type = data.getInt(classes + i * 32);
            if (type < 0 || type >= data.getInt(64)) return false;
            int index = data.getInt(types + type * 4);
            if (index < 0 || index >= data.getInt(56)) return false;
            int offset = data.getInt(strings + index * 4);
            // Skip ULEB128 length, then inspect only the ASCII prefix of Lpkg/Class;.
            int start = offset;
            while (bytes[start++] < 0) if (start - offset >= 5) return false;
            if (bytes[start++] != 'L') continue;
            int end = start;
            while (end < bytes.length && end - start < 64 && bytes[end] != ';' && bytes[end] != 0) end++;
            String name = new String(bytes, start, end - start, StandardCharsets.US_ASCII);
            if (known(name.replace('/', '.').replace('$', '.'))) return true;
        }
        return false;
    }
}
