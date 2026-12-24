package com.altvos;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;

public final class UpdatePolicyTest {
    private static final String APP = UpdatePolicy.APP_ID;
    private static final String CERT = UpdatePolicy.CERT;
    private static final String HASH = "a".repeat(64);
    private interface Checked { void run() throws Exception; }
    private static void rejected(Checked f) throws Exception {
        try { f.run(); }
        catch (UpdatePolicy.UpdateError expected) { return; }
        throw new AssertionError("Invalid update was accepted");
    }
    private static void metadata(Object schema, String app, String signer, long code,
                                 String version, long size, String hash, String url, String changelog) throws Exception {
        UpdatePolicy.validateMetadata(schema, app, signer, code, version, size, hash, url, changelog);
    }
    public static void main(String[] args) throws Exception {
        long code = 25L, size = 125000000L;
        String version = "3.0.1", url = UpdatePolicy.immutableUrl(code);
        metadata(1, APP, CERT, code, version, size, HASH, url, "");
        assert UpdatePolicy.MANIFEST.endsWith("universal-tv-ota-v2/update.json");
        rejected(() -> metadata("1", APP, CERT, code, version, size, HASH, url, ""));
        rejected(() -> metadata(1, "com.altvos", CERT, code, version, size, HASH, url, ""));
        rejected(() -> metadata(1, APP, HASH, code, version, size, HASH, url, ""));
        rejected(() -> metadata(1, APP, CERT, 0, version, size, HASH, url, ""));
        rejected(() -> metadata(1, APP, CERT, code, "", size, HASH, url, ""));
        rejected(() -> metadata(1, APP, CERT, code, version, 0, HASH, url, ""));
        rejected(() -> metadata(1, APP, CERT, code, version, UpdatePolicy.MAX_BYTES + 1, HASH, url, ""));
        rejected(() -> metadata(1, APP, CERT, code, version, size, "bad", url, ""));
        rejected(() -> metadata(1, APP, CERT, code, version, size, HASH, UpdatePolicy.immutableUrl(code + 1), ""));
        rejected(() -> metadata(1, APP, CERT, code, version, size, HASH, url+"?bad", ""));
        rejected(() -> metadata(1, APP, CERT, code, version, size, HASH, url, "x".repeat(8001)));
        rejected(() -> UpdatePolicy.integer("25"));
        rejected(() -> UpdatePolicy.integer(25.0));
        rejected(() -> UpdatePolicy.string(25));
        assert UpdatePolicy.newer(25, 24);
        assert !UpdatePolicy.newer(24, 24);
        assert !UpdatePolicy.newer(23, 24);
        UpdatePolicy.validateInstalled(APP, CERT);
        rejected(() -> UpdatePolicy.validateInstalled(APP, HASH));
        UpdatePolicy.validateArchive(APP, CERT, 25, version, 25, version, 24, 26, 30);
        rejected(() -> UpdatePolicy.validateArchive("com.altvos", CERT, 25, version, 25, version, 24, 26, 30));
        rejected(() -> UpdatePolicy.validateArchive(APP, HASH, 25, version, 25, version, 24, 26, 30));
        rejected(() -> UpdatePolicy.validateArchive(APP, CERT, 23, version, 23, version, 24, 26, 30));
        rejected(() -> UpdatePolicy.validateArchive(APP, CERT, 26, version, 25, version, 24, 26, 30));
        rejected(() -> UpdatePolicy.validateArchive(APP, CERT, 25, "3.2.0", 25, version, 24, 26, 30));
        rejected(() -> UpdatePolicy.validateArchive(APP, CERT, 25, version, 25, version, 24, 31, 30));
        assert UpdatePolicy.trustedHost(new URL(url), url);
        assert UpdatePolicy.trustedHost(new URL("https://release-assets.githubusercontent.com/id?sig=abc"),url);
        for (String invalid : new String[]{"http://release-assets.githubusercontent.com/id",
                "https://example.com/apk","https://release-assets.githubusercontent.com.evil.test/id",
                "https://fake@release-assets.githubusercontent.com/id","https://github.com/google/test",
                "https://release-assets.githubusercontent.com:8443/id","https://objects.githubusercontent.com/id#fragment"})
            assert !UpdatePolicy.trustedHost(new URL(invalid),url) : invalid;
        byte[] bytes = {1,2,3,4,5};
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ArrayList<Integer> progress = new ArrayList<>();
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        UpdatePolicy.copy(new ByteArrayInputStream(bytes), out, bytes.length, progress::add, digest);
        assert Arrays.equals(bytes,out.toByteArray());
        assert progress.get(progress.size()-1) == 100;
        String expected = UpdatePolicy.hex(MessageDigest.getInstance("SHA-256").digest(bytes));
        UpdatePolicy.validateDigest(UpdatePolicy.hex(digest.digest()),expected);
        rejected(() -> UpdatePolicy.validateDigest(HASH, expected));
        rejected(() -> UpdatePolicy.copy(new ByteArrayInputStream(bytes), out, bytes.length-1, i -> {}, digest));
        rejected(() -> UpdatePolicy.copy(new ByteArrayInputStream(bytes), out, bytes.length+1, i -> {}, digest));
        System.out.println("Strict OTA policy accepted exact metadata and rejected all invalid cases");
    }
}
