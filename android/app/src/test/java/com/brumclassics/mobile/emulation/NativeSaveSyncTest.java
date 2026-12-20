package com.brumclassics.mobile.emulation;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;

public final class NativeSaveSyncTest {
    public static void main(String[] args) throws Exception {
        // Cross-platform vector matching PC (native-save-revision.js) and iOS (NativeSaveTransfer.revision)
        String expectedVectorRev = "native:v2:f6a38b604731f64c1f5648b461fb78aafe65139426cab5e9d682d920e371d149";
        String saveASha256 = "ecb10d6167fd4cca49af084b27578db864c7c995068f558f785225f289d6f1ec";
        assertEquals(expectedVectorRev, NativeSaveSync.revisionForBatterySave("game.srm", saveASha256, 6));
        assertEquals(expectedVectorRev, NativeSaveSync.revisionForBatterySave(saveASha256 + ".srm", saveASha256, 6));

        // Classification matrix
        assertAction(NativeSaveSync.Action.IN_SYNC, NativeSaveSync.classifySync("", "", ""));
        assertAction(NativeSaveSync.Action.IN_SYNC, NativeSaveSync.classifySync("rev-1", "rev-1", ""));
        assertAction(NativeSaveSync.Action.DOWNLOAD, NativeSaveSync.classifySync("", "rev-2", ""));
        assertAction(NativeSaveSync.Action.UPLOAD, NativeSaveSync.classifySync("rev-1", "", ""));
        assertAction(NativeSaveSync.Action.DOWNLOAD, NativeSaveSync.classifySync("rev-1", "rev-2", "rev-1"));
        assertAction(NativeSaveSync.Action.UPLOAD, NativeSaveSync.classifySync("rev-2", "rev-1", "rev-1"));
        assertAction(NativeSaveSync.Action.CONFLICT, NativeSaveSync.classifySync("rev-2", "rev-3", "rev-1"));
        assertAction(NativeSaveSync.Action.CONFLICT, NativeSaveSync.classifySync("rev-a", "rev-b", ""));

        // Atomic installation + previous save backup preservation + hash mismatch protection
        File dir = Files.createTempDirectory("brum-android-save-sync-").toFile();
        try {
            File target = new File(dir, "test.srm");
            File inA = new File(dir, "inA.bin");
            try (FileOutputStream out = new FileOutputStream(inA)) {
                out.write("SAVE-A".getBytes(StandardCharsets.UTF_8));
            }
            if (!NativeSaveSync.installBatterySaveAtomically(inA, saveASha256, target)) {
                throw new AssertionError("Esperado retorno true ao instalar save inicial.");
            }
            assertEquals("SAVE-A", new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8));
            if (NativeSaveSync.installBatterySaveAtomically(inA, saveASha256, target)) {
                throw new AssertionError("Esperado retorno false para instalação idempotente.");
            }

            File inB = new File(dir, "inB.bin");
            try (FileOutputStream out = new FileOutputStream(inB)) {
                out.write("SAVE-B-NEXT".getBytes(StandardCharsets.UTF_8));
            }
            String hashB = NativeSaveSync.sha256Hex(inB);
            if (!NativeSaveSync.installBatterySaveAtomically(inB, hashB, target)) {
                throw new AssertionError("Esperado retorno true ao atualizar save.");
            }
            assertEquals("SAVE-B-NEXT", new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8));
            File backup = new File(dir, "test.srm.previous");
            if (!backup.isFile()) throw new AssertionError("Backup anterior não foi preservado.");
            assertEquals("SAVE-A", new String(Files.readAllBytes(backup.toPath()), StandardCharsets.UTF_8));

            boolean failed = false;
            try {
                String zeroHash = String.join("", Collections.nCopies(64, "0"));
                NativeSaveSync.installBatterySaveAtomically(inA, zeroHash, target);
            } catch (IllegalStateException expected) {
                failed = true;
            }
            if (!failed) throw new AssertionError("Hash divergente deveria ter falhado.");
            assertEquals("SAVE-B-NEXT", new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8));
        } finally {
            File[] children = dir.listFiles();
            if (children != null) for (File child : children) child.delete();
            dir.delete();
        }

        // Bounded backoff helper (30s -> 60s -> 120s -> 300s)
        assertLongEquals(30_000L, NativeSaveSync.retryBackoffMs(0));
        assertLongEquals(30_000L, NativeSaveSync.retryBackoffMs(1));
        assertLongEquals(60_000L, NativeSaveSync.retryBackoffMs(2));
        assertLongEquals(120_000L, NativeSaveSync.retryBackoffMs(3));
        assertLongEquals(300_000L, NativeSaveSync.retryBackoffMs(4));
        assertLongEquals(300_000L, NativeSaveSync.retryBackoffMs(5));
        assertLongEquals(300_000L, NativeSaveSync.retryBackoffMs(99));

        // LAN save_synced auto-pull guard: idle vs active emulator
        String fireRedId = "classic:gba:sha256:" + String.join("", Collections.nCopies(64, "a"));
        String platinumId = "classic:nds:sha256:" + String.join("", Collections.nCopies(64, "b"));
        if (!NativeSaveSync.shouldAutoPullOnLanEvent(fireRedId, "", false, true)) {
            throw new AssertionError("Auto-pull LAN deveria executar quando emulador está ocioso.");
        }
        if (NativeSaveSync.shouldAutoPullOnLanEvent(fireRedId, fireRedId.toUpperCase(), true, true)) {
            throw new AssertionError("Auto-pull LAN deve ser bloqueado quando o mesmo jogo está ativo no emulador.");
        }
        if (NativeSaveSync.shouldAutoPullOnLanEvent("", fireRedId, true, true)) {
            throw new AssertionError("Auto-pull LAN genérico deve ser bloqueado enquanto qualquer jogo estiver ativo.");
        }
        if (!NativeSaveSync.shouldAutoPullOnLanEvent(platinumId, fireRedId, true, true)) {
            throw new AssertionError("Auto-pull LAN de outro jogo distinto não deve ser bloqueado.");
        }
        if (NativeSaveSync.shouldAutoPullOnLanEvent(fireRedId, "", false, false)) {
            throw new AssertionError("Auto-pull LAN deve respeitar auto_save_sync=false.");
        }

        System.out.println("NativeSaveSyncTest: OK");
    }

    private static void assertLongEquals(long expected, long actual) {
        if (expected != actual) {
            throw new AssertionError("Esperado " + expected + ", recebido " + actual);
        }
    }

    private static void assertEquals(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("Esperado [" + expected + "], recebido [" + actual + "]");
        }
    }

    private static void assertAction(NativeSaveSync.Action expected, NativeSaveSync.Action actual) {
        if (expected != actual) {
            throw new AssertionError("Esperado " + expected + ", recebido " + actual);
        }
    }
}
