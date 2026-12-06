package com.trinhduyet;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Chặn quảng cáo theo tên miền: chặn cả tên miền con.
 * Ba nguồn:
 * - BUILTIN: bộ cơ bản, chặn cả tên miền con.
 * - hostsVN (assets/hostsvn.bin): mỗi tên miền nén còn 8 byte, so khớp đúng tên như file hosts.
 * - Danh sách riêng của người dùng: chặn vĩnh viễn, kể cả khi tắt chặn quảng cáo.
 */
final class AdBlock {

    private static final String[] BUILTIN = {
            // Google / DoubleClick
            "doubleclick.net", "googlesyndication.com", "googleadservices.com",
            "adservice.google.com", "googletagservices.com", "2mdn.net",
            "google-analytics.com", "admob.com",
            // Sàn quảng cáo lớn
            "adnxs.com", "appnexus.com", "adsrvr.org", "advertising.com", "adform.net",
            "amazon-adsystem.com", "criteo.com", "criteo.net", "taboola.com", "outbrain.com",
            "revcontent.com", "mgid.com", "adskeeper.com", "rubiconproject.com",
            "pubmatic.com", "openx.net", "casalemedia.com", "smartadserver.com",
            "moatads.com", "adsafeprotected.com", "serving-sys.com", "yieldmo.com",
            "teads.tv", "33across.com", "sharethrough.com", "indexww.com",
            "contextweb.com", "lijit.com", "sovrn.com", "media.net", "bidswitch.net",
            "rlcdn.com", "demdex.net", "krxd.net", "everesttech.net", "adroll.com",
            "adblade.com", "adtelligent.com", "admixer.net", "adition.com",
            "ads.yahoo.com", "adtech.com", "bat.bing.com", "ads-twitter.com",
            "applovin.com", "adcolony.com", "unityads.unity3d.com",
            "mopub.com", "inmobi.com", "vungle.com", "chartboost.com", "ironsrc.com",
            "tapjoy.com", "smaato.net", "zedo.com", "adzerk.net", "ad.atdmt.com",
            "ad-delivery.net", "adsco.re", "a-ads.com", "acscdn.com", "bidgear.com",
            "tapad.com", "adnetworkperformance.com", "adskeeper.co.uk", "trafficstars.com",
            "clickaine.com", "pushnami.com", "mondiad.com", "richpush.co", "evadav.com",
            "dolohen.com", "profitablegatecpm.com", "highperformanceformat.com",
            "effectivegatecpm.com", "displayvertising.com", "go.oclasrv.com",
            "oclasrv.com", "ad.admitad.com", "adx.adsmeta.com", "ads.pubmatic.com",
            // Mạng popup / popunder / push hay gặp ở web phim
            "popads.net", "popcash.net", "propellerads.com", "propellerclick.com",
            "onclickads.net", "onclkds.com", "adsterra.com", "exoclick.com",
            "exosrv.com", "exdynsrv.com", "juicyads.com", "trafficjunky.net",
            "trafficfactory.biz", "clickadu.com", "hilltopads.net", "hilltopads.com",
            "adcash.com", "ad-maven.com", "admaven.com", "popunder.net", "richads.com",
            "monetag.com", "yllix.com", "bidvertiser.com", "ero-advertising.com",
            "tsyndicate.com", "adtng.com",
            // Theo dõi / thống kê
            "scorecardresearch.com", "quantserve.com", "hotjar.com", "mouseflow.com",
            "clarity.ms", "mc.yandex.ru", "an.yandex.ru", "histats.com"
    };

    private final Set<String> builtin = ConcurrentHashMap.newKeySet();
    private final Set<String> custom = ConcurrentHashMap.newKeySet();
    private final File file;

    private volatile long[] hosts = new long[0];

    AdBlock(File dir) {
        file = new File(dir, "blocklist.txt");
        builtin.addAll(Arrays.asList(BUILTIN));
        load();
    }

    /** Đọc danh sách nén (các số 64 bit đã sắp xếp). Lỗi thì chỉ dùng danh sách còn lại. */
    void loadHosts(InputStream in) {
        try (InputStream d = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream(160 * 1024);
            byte[] buf = new byte[8192];
            int n;
            while ((n = d.read(buf)) > 0) bo.write(buf, 0, n);
            LongBuffer lb = ByteBuffer.wrap(bo.toByteArray()).asLongBuffer();
            long[] a = new long[lb.remaining()];
            lb.get(a);
            hosts = a;
        } catch (IOException ignored) {
            // thiếu file: bỏ qua
        }
    }

    static long hash(String s) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i) & 0xff; // tên miền trong yêu cầu mạng là ASCII
            h *= 0x100000001b3L;
        }
        return h;
    }

    private static String clean(String host) {
        String h = host.toLowerCase(Locale.ROOT);
        return h.endsWith(".") ? h.substring(0, h.length() - 1) : h;
    }

    private static boolean matchesSuffix(Set<String> set, String h) {
        while (true) {
            if (set.contains(h)) return true;
            int dot = h.indexOf('.');
            if (dot < 0) return false;
            h = h.substring(dot + 1);
        }
    }

    /**
     * Gọi được từ luồng nền (shouldInterceptRequest).
     * listsOn = false: chỉ còn danh sách người dùng tự chặn.
     */
    boolean isBlocked(String host, boolean listsOn) {
        if (host == null) return false;
        String h = clean(host);
        if (matchesSuffix(custom, h)) return true;
        return listsOn && (Arrays.binarySearch(hosts, hash(h)) >= 0 || matchesSuffix(builtin, h));
    }

    /** Mẫu đường dẫn quảng cáo hay gặp (chỉ dùng cho tài nguyên phụ, không dùng cho trang chính). */
    private static final String[] PATH_PARTS = {
            "/pagead/", "/adserver/", "/adsense/", "/adsbygoogle", "/ads/", "/advert/",
            "/adverts/", "/banner-ads/", "/popunder", "/pop-under", "/popads", "/adframe",
            "/ad-manager/", "/doubleclick/", "/adview/", "/adx/", "/prebid", "/gpt.js",
            "/show_ads", "/ads.js", "/ads.min.js", "/adsbygoogle.js", "/quangcao/"
    };

    static boolean blockedPath(String path) {
        if (path == null || path.length() < 4) return false;
        String p = path.toLowerCase(Locale.ROOT);
        for (String part : PATH_PARTS) {
            if (p.contains(part)) return true;
        }
        return false;
    }

    /** Trả về true nếu thêm được. */
    boolean addCustom(String raw) {
        String h = normalize(raw);
        if (h == null) return false;
        custom.add(h);
        save();
        return true;
    }

    static String normalize(String raw) {
        if (raw == null) return null;
        String h = raw.trim().toLowerCase(Locale.ROOT);
        int i = h.indexOf("://");
        if (i >= 0) h = h.substring(i + 3);
        int s = h.indexOf('/');
        if (s >= 0) h = h.substring(0, s);
        int c = h.indexOf(':');
        if (c >= 0) h = h.substring(0, c);
        if (h.startsWith("*.")) h = h.substring(2);
        if (h.startsWith("www.")) h = h.substring(4);
        if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        if (h.isEmpty() || h.indexOf('.') < 0 || h.indexOf(' ') >= 0) return null;
        return h;
    }

    private void load() {
        if (!file.exists()) return;
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                String h = normalize(line);
                if (h != null) custom.add(h);
            }
        } catch (IOException ignored) {
        }
    }

    /** Ghi ra file tạm rồi đổi tên, để văng giữa chừng không mất danh sách cũ. */
    private void save() {
        File tmp = new File(file.getPath() + ".tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), "UTF-8")) {
            for (String h : custom) {
                w.write(h);
                w.write('\n');
            }
        } catch (IOException e) {
            return;
        }
        if (!tmp.renameTo(file)) tmp.delete();
    }

    /** Tên miền gốc (vd: a.b.example.com.vn -> example.com.vn), đoán theo độ dài phần đuôi. */
    static String site(String host) {
        if (host == null) return "";
        String h = clean(host);
        String[] p = h.split("\\.");
        int n = p.length;
        if (n <= 2 || p[n - 1].matches("\\d+")) return h;
        int keep = p[n - 1].length() == 2 && p[n - 2].length() <= 3 ? 3 : 2;
        StringBuilder b = new StringBuilder(p[n - keep]);
        for (int i = n - keep + 1; i < n; i++) b.append('.').append(p[i]);
        return b.toString();
    }
}
