package com.brumclassics.mobile.emulation;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static com.brumclassics.mobile.emulation.NativePspSaveTransfer.*;

public final class NativePspSaveTransferTest {
    static int checks;
    static final String ID = "classic:psp:sha256:" + String.join("", Collections.nCopies(64, "a"));
    static final String OTHER = "classic:psp:sha256:" + String.join("", Collections.nCopies(64, "b"));
    static final String FOLDER = "ULUS12345DATA", PROFILE = "primary", PIN = "fixture-pc";
    static final String REV = "psp:v1:9c15574e99f7b30216b3bbfc60d2fe272022f545add8fccb3707af59930e25ca";
    static final List<Entry> GOLDEN = Arrays.asList(
        new Entry("PARAM.SFO", 17, "13687e2782b28075b3a8a5b3af87fe4ab40bb8e57907414bb0ecd2adfcc4863f", "QlJVTSBQU1AgZml4dHVyZQo="),
        new Entry("SLOT0/DATA.BIN", 5, "103597c5abb6113da596c18e9d1da69364eafe00a2bfaa8b12e53c44bd6b0429", "AAEC/v8="));
    interface Checked { void run() throws Exception; }
    static void equal(Object a, Object b) { checks++; if (!Objects.equals(a, b)) throw new AssertionError(a + " != " + b); }
    static void rejects(Checked op) throws Exception { checks++; try { op.run(); } catch (Exception expected) { return; } throw new AssertionError("Invalid transfer accepted"); }
    static Bundle bundle(List<Entry> files) throws Exception { return new Bundle(1, FORMAT, ID, PROFILE, FOLDER, revision(FOLDER, files), files); }
    public static void main(String[] args) throws Exception {
        equal(REV, revision(FOLDER, GOLDEN));
        Bundle golden = bundle(GOLDEN); validate(golden, ID, PROFILE, FOLDER); checks++;
        equal(REV, revision(FOLDER, Arrays.asList(GOLDEN.get(1), GOLDEN.get(0))));
        validatePath(".DATA"); checks++;
        for (String folder : new String[]{"", "../x", "C:foo", "A B", "CON", "nul", "LPT1", String.join("", Collections.nCopies(65, "a"))}) rejects(() -> validateFolder(folder));
        for (String path : new String[]{"../x", "/x", "A\\B", "A//B", ".", "x/..", "CON.bin", "a/Lpt9.txt", "a./b", " b", "b ", "a/\u0001", "é.bin", "a/b/c/d/e/f/g/h/i"}) rejects(() -> validatePath(path));
        Entry good = GOLDEN.get(0);
        for (String second : new String[]{"param.sfo", "PARAM.SFO/x"}) rejects(() -> revision(FOLDER, Arrays.asList(good, new Entry(second, good.size, good.sha256, good.dataBase64))));
        rejects(() -> revision(FOLDER, Arrays.asList(new Entry("A/one", good.size, good.sha256, good.dataBase64), new Entry("a/two", good.size, good.sha256, good.dataBase64))));
        rejects(() -> validate(golden, OTHER, PROFILE, FOLDER)); rejects(() -> validate(golden, ID, "other", FOLDER));
        rejects(() -> validate(new Bundle(1, FORMAT, ID, PROFILE, FOLDER, "psp:v1:wrong", GOLDEN), ID, PROFILE, FOLDER));
        rejects(() -> validate(bundle(Arrays.asList(new Entry(good.path, good.size, good.sha256, "AA=="))), ID, PROFILE, FOLDER));
        rejects(() -> validate(bundle(Arrays.asList(new Entry(good.path, good.size, good.sha256, good.dataBase64.replace("=", "")))), ID, PROFILE, FOLDER));
        rejects(() -> revision(FOLDER, Collections.emptyList())); rejects(() -> revision(FOLDER, Collections.nCopies(513, good)));
        rejects(() -> revision(FOLDER, Arrays.asList(new Entry("A", MAX_BYTES, good.sha256, ""), new Entry("B", 1, good.sha256, ""))));
        Path temp = Files.createTempDirectory("brum-psp-fixtures-");
        AtomicBoolean active = new AtomicBoolean(); File root = temp.resolve("PSP/SAVEDATA").toFile();
        NativePspSaveTransfer transfer = new NativePspSaveTransfer(root, active::get);
        try {
            equal(0, transfer.folders().size()); transfer.bind(ID, PROFILE, PIN, FOLDER);
            equal(null, transfer.binding(ID, PROFILE, "other-pc")); rejects(() -> transfer.bind(OTHER, PROFILE, PIN, FOLDER));
            rejects(() -> transfer.bind(OTHER, PROFILE, "other-pc", FOLDER));
            rejects(() -> transfer.bind(OTHER, "other-profile", PIN, FOLDER));
            rejects(() -> transfer.bind(ID, "other-profile", PIN, FOLDER));
            rejects(() -> transfer.bind(ID, PROFILE, "other-pc", FOLDER));
            equal(true, transfer.install(golden, ID, PROFILE, PIN, null)); equal(false, transfer.install(golden, ID, PROFILE, PIN, null));
            equal(REV, transfer.export(ID, PROFILE, PIN).revisionId);
            equal(2, transfer.folders().get(0).fileCount); equal(22L, transfer.folders().get(0).sizeBytes);
            transfer.recordRevision(ID, PROFILE, PIN, FOLDER, REV); equal(REV, transfer.binding(ID, PROFILE, PIN).revisionId);
            File unrelated = new File(root, "OTHERGAME"); unrelated.mkdirs(); Files.write(new File(unrelated, "KEEP.DAT").toPath(), new byte[]{9});
            Entry changed = new Entry("NEW.DAT", 1, digest(new byte[]{5}), "BQ=="); Bundle next = bundle(Arrays.asList(changed));
            rejects(() -> transfer.install(next, ID, PROFILE, PIN, null)); equal(REV, transfer.localRevision(FOLDER));
            rejects(() -> transfer.install(next, OTHER, PROFILE, PIN, REV)); equal(REV, transfer.localRevision(FOLDER));
            try { transfer.install(next, ID, PROFILE, PIN, REV, () -> { throw new AssertionError("simulated process interruption"); }); }
            catch (AssertionError expected) { checks++; }
            NativePspSaveTransfer restarted = new NativePspSaveTransfer(root, active::get); restarted.recover();
            equal(REV, restarted.localRevision(FOLDER)); equal(REV, restarted.export(ID, PROFILE, PIN).revisionId);
            equal(true, restarted.install(next, ID, PROFILE, PIN, REV));
            equal(false, new File(root, FOLDER + "/PARAM.SFO").exists()); equal(true, new File(root, FOLDER + "/NEW.DAT").isFile());
            equal(9, (int) Files.readAllBytes(new File(unrelated, "KEEP.DAT").toPath())[0]);
            File history = temp.resolve("PSP/BRUM-SAVE-SYNC/history").toFile(); boolean backupFound = false;
            for (File transaction : history.listFiles()) if (new File(transaction, "previous/PARAM.SFO").isFile()) backupFound = true;
            equal(true, backupFound);
            active.set(true); rejects(() -> restarted.export(ID, PROFILE, PIN)); rejects(() -> restarted.install(golden, ID, PROFILE, PIN, next.revisionId)); rejects(restarted::folders); active.set(false);
            equal(true, NativePspSaveTransfer.emulatorStarted());
            try { rejects(restarted::folders); rejects(() -> restarted.withClosedEmulators(() -> "unexpected")); }
            finally { NativePspSaveTransfer.emulatorStopped(); }
            equal("closed", restarted.withClosedEmulators(() -> "closed"));
            equal(false, restarted.withClosedEmulators(NativePspSaveTransfer::emulatorStarted));
            equal(true, NativePspSaveTransfer.emulatorStarted()); NativePspSaveTransfer.emulatorStopped();
            Path link = root.toPath().resolve("SYMLINK");
            try { Files.createSymbolicLink(link, unrelated.toPath()); rejects(restarted::folders); checks++; Files.delete(link); }
            catch (FileSystemException | UnsupportedOperationException unavailable) { System.out.println("SKIP symlink fixture: " + unavailable.getClass().getSimpleName()); }
            System.out.println("NativePspSaveTransferTest: " + checks + " checks OK; shared PSP revision " + REV);
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(temp)) {
                for (Path path : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(path);
            }
        }
    }
}
