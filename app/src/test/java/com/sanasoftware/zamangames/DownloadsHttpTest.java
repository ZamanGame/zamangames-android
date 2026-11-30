package com.sanasoftware.zamangames;

import static org.junit.Assert.*;
import java.io.File;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Real HTTP against a local server: redirect, file name from the header, resume with Range, errors. */
public class DownloadsHttpTest {
    File root; byte[] data; List<String> events = new ArrayList<>(); int rangeHits;

    java.net.ServerSocket ss;

    @Before public void up() throws Exception {
        data = new byte[300000]; new java.util.Random(7).nextBytes(data);
        root = Files.createTempDirectory("zg").toFile();
        ss = new java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> {
            while (!ss.isClosed()) {
                try (java.net.Socket so = ss.accept()) { handle(so); } catch (Exception ignored) { }
            }
        });
        t.setDaemon(true); t.start();
    }
    @After public void down() throws Exception { ss.close(); }

    void handle(java.net.Socket so) throws Exception {
        java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(so.getInputStream()));
        String line = r.readLine(); String range = null, h;
        while ((h = r.readLine()) != null && !h.isEmpty()) if (h.toLowerCase().startsWith("range:")) range = h;
        String path = line.split(" ")[1];
        OutputStream o = so.getOutputStream();
        if (path.equals("/go")) { o.write("HTTP/1.1 302 Found\r\nLocation: /file.nes\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes()); return; }
        if (path.equals("/missing")) { o.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes()); return; }
        String disp = path.equals("/dl") ? "Content-Disposition: attachment; filename=\"Hello World.gba\"\r\n" : "";
        int from = 0; String status = "200 OK", cr = "";
        if (range != null) { from = Integer.parseInt(range.replaceAll("\\D", "")); rangeHits++; status = "206 Partial Content"; cr = "Content-Range: bytes " + from + "-" + (data.length - 1) + "/" + data.length + "\r\n"; }
        o.write(("HTTP/1.1 " + status + "\r\n" + disp + cr + "Content-Length: " + (data.length - from) + "\r\nConnection: close\r\n\r\n").getBytes());
        o.write(data, from, data.length - from); o.flush();
    }

    String base() { return "http://127.0.0.1:" + ss.getLocalPort(); }
    Downloads dl() { return new Downloads(root, (n, j) -> events.add(j)); }
    String last() { return events.get(events.size() - 1); }

    @Test public void followsRedirectAndSortsByExtension() throws Exception {
        dl().runSync("t1", base() + "/go", "", "");
        File f = new File(root, "NES/file.nes");
        assertTrue(last(), f.isFile());
        assertArrayEquals(data, Files.readAllBytes(f.toPath()));
        assertTrue(last().contains("\"state\":\"done\""));
    }
    @Test public void nameFromHeaderAndCatalogSystem() throws Exception {
        dl().runSync("t2", base() + "/dl", "", "");
        assertTrue(new File(root, "GBA/Hello World.gba").isFile());
    }
    @Test public void resumesWithRange() throws Exception {
        String url = base() + "/file.nes";
        File part = new File(root, ".partial/" + Integer.toHexString(url.hashCode()) + ".part");
        part.getParentFile().mkdirs();
        Files.write(part.toPath(), java.util.Arrays.copyOf(data, 120000));
        dl().runSync("t3", url, "", "");
        assertEquals(1, rangeHits);
        assertArrayEquals(data, Files.readAllBytes(new File(root, "NES/file.nes").toPath()));
        assertFalse(part.exists());
    }
    @Test public void unknownExtensionAsksForConsole() throws Exception {
        dl().runSync("t4", base() + "/blob", "", "");
        assertTrue(last(), last().contains("need_system"));
        dl().runSync("t5", base() + "/blob", "snes", "");
        assertTrue(new File(root, "SNES/blob").isFile());
    }
    @Test public void http404IsReported() throws Exception {
        dl().runSync("t6", base() + "/missing", "nes", "");
        assertTrue(last(), last().contains("http_404"));
    }
    @Test public void refusesNonHttp() throws Exception {
        dl().runSync("t7", "file:///etc/passwd", "nes", "");
        assertTrue(last(), last().contains("bad_link"));
    }
    @Test public void existingFileIsNotOverwritten() throws Exception {
        dl().runSync("a", base() + "/file.nes", "", ""); dl().runSync("b", base() + "/file.nes", "", "");
        assertTrue(new File(root, "NES/file.nes").isFile()); assertTrue(new File(root, "NES/file (2).nes").isFile());
    }
    @Test public void zipFromLinkEndsUpAsRomInTheRightFolder() throws Exception {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream o = new java.util.zip.ZipOutputStream(bo)) { o.putNextEntry(new java.util.zip.ZipEntry("x/skyhaul.sms")); o.write(data, 0, 5000); o.closeEntry(); }
        data = bo.toByteArray();
        dl().runSync("z1", base() + "/blob.zip", "mastersystem", "");
        assertTrue(last(), last().contains("unzipped"));
        assertEquals(5000, new File(root, "MasterSystem/skyhaul.sms").length());
    }
}
