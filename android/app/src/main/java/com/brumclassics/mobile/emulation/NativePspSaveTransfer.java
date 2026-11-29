package com.brumclassics.mobile.emulation;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;

/** Manual transfer of one explicitly bound PSP SAVEDATA folder. Never handles SRM or states. */
public final class NativePspSaveTransfer {
    public static final int MAX_FILES = 512, MAX_BYTES = 64 * 1024 * 1024, MAX_BODY = 96 * 1024 * 1024;
    public static final String FORMAT = "psp-savedata-v1";
    private static final Object LOCK = new Object();
    private static final AtomicInteger emulatorSessions = new AtomicInteger();
    private static final AtomicBoolean manualOperation = new AtomicBoolean();
    /** Never blocks the UI thread while a transfer waits on the network. */
    public static boolean emulatorStarted() {
        if (manualOperation.get()) return false;
        emulatorSessions.incrementAndGet();
        if (manualOperation.get()) { emulatorSessions.decrementAndGet(); return false; }
        return true;
    }
    public static void emulatorStopped() { emulatorSessions.decrementAndGet(); }
    public interface ClosedOperation<T> { T run() throws Exception; }
    /** The activity enters the same gate before starting any native core. */
    public <T> T withClosedEmulators(ClosedOperation<T> operation) throws Exception {
        synchronized (LOCK) {
            if (!manualOperation.compareAndSet(false, true)) throw invalid("Outra transferência PSP está em andamento.");
            try { closed(); return operation.run(); } finally { manualOperation.set(false); }
        }
    }
    public static final class Entry {
        public final String path, sha256, dataBase64;
        public final long size;
        public Entry(String path, long size, String sha256, String dataBase64) {
            this.path = path; this.size = size; this.sha256 = sha256; this.dataBase64 = dataBase64;
        }
    }
    public static final class Bundle {
        public final int schemaVersion;
        public final String format, canonicalGameId, profileId, folder, revisionId;
        public final List<Entry> files;
        public Bundle(int schemaVersion, String format, String canonicalGameId, String profileId,
                      String folder, String revisionId, List<Entry> files) {
            this.schemaVersion = schemaVersion; this.format = format; this.canonicalGameId = canonicalGameId;
            this.profileId = profileId; this.folder = folder; this.revisionId = revisionId;
            this.files = Collections.unmodifiableList(new ArrayList<>(files));
        }
    }
    public static final class Folder {
        public final String name;
        public final int fileCount;
        public final long sizeBytes;
        Folder(String name, int count, long size) { this.name = name; fileCount = count; sizeBytes = size; }
    }
    public static final class Binding {
        public final String folder, revisionId;
        Binding(String folder, String revisionId) { this.folder = folder; this.revisionId = revisionId; }
    }
    private final File root, metadata;
    private final BooleanSupplier sessionActive;
    public NativePspSaveTransfer(File savedataRoot, BooleanSupplier sessionActive) {
        this.root = savedataRoot.getAbsoluteFile();
        this.metadata = new File(root.getParentFile(), "BRUM-SAVE-SYNC");
        this.sessionActive = sessionActive;
    }
    private void closed() throws IOException {
        if (emulatorSessions.get() > 0 || sessionActive.getAsBoolean()) throw new IOException("Feche todos os emuladores e mantenha o PC pareado antes de sincronizar saves PSP.");
        safe(root); safe(metadata);
    }
    public static void validateFolder(String value) throws IOException {
        if (value == null || !value.matches("[A-Za-z0-9_-]{1,64}")) throw invalid("Pasta PSP inválida.");
        reserved(value);
    }
    public static void validatePath(String value) throws IOException {
        if (value == null || value.length() > 240 || value.isEmpty()) throw invalid("Caminho PSP inválido.");
        String[] parts = value.split("/", -1);
        if (parts.length > 8) throw invalid("Caminho PSP profundo demais.");
        for (String part : parts) {
            if (!part.matches("[A-Za-z0-9_. -]{1,100}") || part.startsWith(" ") || part.endsWith(" ") ||
                part.equals(".") || part.equals("..") || part.endsWith(".")) throw invalid("Segmento PSP inválido.");
            reserved(part);
        }
    }
    private static void reserved(String part) throws IOException {
        String base = part.split("\\.", 2)[0].toUpperCase(Locale.ROOT);
        if (base.matches("CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]")) throw invalid("Nome reservado recusado.");
    }
    public static void validateIdentity(String identity, String profile) throws IOException {
        if (identity == null || !identity.matches("classic:psp:sha256:[0-9a-f]{64}")) throw invalid("ROM PSP inválida.");
        if (profile == null || profile.isEmpty() || profile.length() > 128 || profile.chars().anyMatch(c -> c < 32 || c == 127))
            throw invalid("Perfil inválido.");
    }
    public static String revision(String folder, List<Entry> files) throws Exception {
        validateFolder(folder);
        if (files.isEmpty() || files.size() > MAX_FILES) throw invalid("Quantidade de arquivos PSP inválida.");
        List<Entry> sorted = new ArrayList<>(files);
        sorted.sort(Comparator.comparing(e -> e.path));
        Set<String> names = new HashSet<>(); Map<String, String> spellings = new HashMap<>();
        long total = 0;
        for (Entry e : sorted) {
            validatePath(e.path);
            if (e.size < 0 || e.size > MAX_BYTES || (total += e.size) > MAX_BYTES ||
                e.sha256 == null || !e.sha256.matches("[0-9a-f]{64}")) throw invalid("Tamanho ou hash PSP inválido.");
            if (!names.add(e.path.toLowerCase(Locale.ROOT))) throw invalid("Arquivos PSP duplicados.");
            String[] parts = e.path.split("/"); String prefix = "";
            for (String part : parts) {
                prefix = prefix.isEmpty() ? part : prefix + "/" + part;
                String old = spellings.putIfAbsent(prefix.toLowerCase(Locale.ROOT), prefix);
                if (old != null && !old.equals(prefix)) throw invalid("Colisão de maiúsculas/minúsculas em diretório PSP.");
            }
        }
        for (String name : names) {
            for (int i = name.indexOf('/'); i >= 0; i = name.indexOf('/', i + 1))
                if (names.contains(name.substring(0, i))) throw invalid("Conflito de arquivo e diretório.");
        }
        StringBuilder frame = new StringBuilder("BRUM-PSP-SAVEDATA-V1\n").append(folder).append('\n');
        for (Entry e : sorted) frame.append(e.path).append('|').append(e.size).append('|').append(e.sha256).append('\n');
        return "psp:v1:" + digest(frame.toString().getBytes(StandardCharsets.UTF_8));
    }
    public static void validate(Bundle bundle, String identity, String profile, String folder) throws Exception {
        validateIdentity(identity, profile); validateFolder(folder);
        if (bundle.schemaVersion != 1 || !FORMAT.equals(bundle.format) || !identity.equals(bundle.canonicalGameId) ||
            !profile.equals(bundle.profileId) || !folder.equals(bundle.folder) ||
            !revision(folder, bundle.files).equals(bundle.revisionId)) throw invalid("Pacote PSP não corresponde à ROM, perfil ou revisão.");
        for (Entry e : bundle.files) {
            if (e.dataBase64 == null || e.dataBase64.length() > ((e.size + 2) / 3) * 4) throw invalid("Base64 PSP inválido.");
            byte[] bytes;
            try { bytes = Base64.getDecoder().decode(e.dataBase64); } catch (IllegalArgumentException error) { throw invalid("Base64 PSP inválido."); }
            if (bytes.length != e.size || !Base64.getEncoder().encodeToString(bytes).equals(e.dataBase64) || !digest(bytes).equals(e.sha256))
                throw invalid("Integridade do save PSP inválida.");
        }
    }
    public static String digest(byte[] bytes) throws Exception {
        StringBuilder result = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) result.append(String.format(Locale.ROOT, "%02x", b & 255));
        return result.toString();
    }
    private static IOException invalid(String message) { return new IOException(message); }
    /** Reject links/reparse aliases in all existing ancestors, including the trusted root. */
    private static void safe(File file) throws IOException {
        Path path = file.toPath().toAbsolutePath().normalize();
        for (Path current = path; current != null; current = current.getParent()) {
            if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) continue;
            BasicFileAttributes a = Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (a.isSymbolicLink() || a.isOther() || !current.toRealPath().equals(current)) throw invalid("Links e caminhos indiretos não são permitidos.");
        }
    }
    private static void directory(File file) throws IOException {
        safe(file); Files.createDirectories(file.toPath()); safe(file);
        if (!file.isDirectory()) throw invalid("Diretório PSP inválido.");
    }
    private static List<Entry> snapshot(File folder, boolean payload) throws Exception {
        safe(folder);
        if (!folder.isDirectory()) return Collections.emptyList();
        List<Entry> entries = new ArrayList<>();
        walk(folder, folder, entries, payload, new long[]{0, 0});
        if (!entries.isEmpty()) revision(folder.getName(), entries);
        return entries;
    }
    private static void walk(File base, File dir, List<Entry> entries, boolean payload, long[] budget) throws Exception {
        safe(dir); File[] children = dir.listFiles();
        if (children == null) throw invalid("Não foi possível ler a pasta PSP.");
        Arrays.sort(children, Comparator.comparing(File::getName));
        for (File child : children) {
            if (++budget[1] > 1024) throw invalid("Pasta PSP excede limite de varredura.");
            safe(child);
            String path = base.toPath().relativize(child.toPath()).toString().replace(File.separatorChar, '/');
            validatePath(path);
            if (child.isDirectory()) { walk(base, child, entries, payload, budget); continue; }
            BasicFileAttributes before = Files.readAttributes(child.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!before.isRegularFile() || entries.size() >= MAX_FILES || before.size() > MAX_BYTES || (budget[0] += before.size()) > MAX_BYTES)
                throw invalid("Pasta PSP muito grande ou contém arquivo especial.");
            byte[] bytes = payload ? readBounded(child, before.size()) : null;
            BasicFileAttributes after = Files.readAttributes(child.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!after.isRegularFile() || before.size() != after.size() || !before.lastModifiedTime().equals(after.lastModifiedTime()) ||
                !Objects.equals(before.fileKey(), after.fileKey())) throw invalid("Save PSP mudou durante a leitura.");
            entries.add(new Entry(path, before.size(), payload ? digest(bytes) : String.join("", Collections.nCopies(64, "0")),
                payload ? Base64.getEncoder().encodeToString(bytes) : ""));
        }
    }
    private static byte[] readBounded(File file, long expected) throws IOException {
        if (expected > MAX_BYTES) throw invalid("Arquivo PSP muito grande.");
        try (InputStream input = new FileInputStream(file); ByteArrayOutputStream out = new ByteArrayOutputStream((int) expected)) {
            byte[] buffer = new byte[65536]; int n;
            while ((n = input.read(buffer)) != -1) { if ((long)out.size() + n > expected) throw invalid("Save PSP mudou durante leitura."); out.write(buffer, 0, n); }
            if (out.size() != expected) throw invalid("Save PSP mudou durante leitura.");
            return out.toByteArray();
        }
    }
    public List<Folder> folders() throws Exception {
        synchronized (LOCK) {
            closed(); recover();
            if (!root.exists()) return Collections.emptyList();
            if (!root.isDirectory()) throw invalid("Raiz SAVEDATA inválida.");
            File[] children = root.listFiles();
            if (children == null || children.length > 128) throw invalid("Lista SAVEDATA excede 128 pastas.");
            List<Folder> result = new ArrayList<>(); Set<String> names = new HashSet<>();
            for (File child : children) {
                safe(child); validateFolder(child.getName());
                if (!child.isDirectory() || !names.add(child.getName().toLowerCase(Locale.ROOT))) throw invalid("Pasta SAVEDATA inválida ou ambígua.");
                List<Entry> files = snapshot(child, false); long total = 0;
                for (Entry file : files) total += file.size;
                result.add(new Folder(child.getName(), files.size(), total));
            }
            result.sort(Comparator.comparing(f -> f.name)); return result;
        }
    }
    private File bindingFile(String identity, String profile, String pin) throws Exception {
        validateIdentity(identity, profile);
        if (pin == null || pin.isEmpty() || pin.length() > 256 || pin.contains("\n")) throw invalid("PC pareado inválido.");
        return new File(new File(metadata, "bindings"), digest((identity + "\n" + profile + "\n" + pin).getBytes(StandardCharsets.UTF_8)) + ".properties");
    }
    public Binding binding(String identity, String profile, String pin) throws Exception {
        synchronized (LOCK) {
            closed(); File file = bindingFile(identity, profile, pin);
            if (!file.exists()) return null;
            Properties p = properties(file);
            if (!identity.equals(p.getProperty("identity")) || !profile.equals(p.getProperty("profile")) || !pin.equals(p.getProperty("pin"))) throw invalid("Vínculo PSP inválido.");
            String folder = p.getProperty("folder"); validateFolder(folder);
            String revision = p.getProperty("revision", "");
            if (!revision.isEmpty() && !revision.matches("psp:v1:[0-9a-f]{64}")) throw invalid("Revisão do vínculo inválida.");
            return new Binding(folder, revision.isEmpty() ? null : revision);
        }
    }
    public void bind(String identity, String profile, String pin, String folder) throws Exception {
        synchronized (LOCK) {
            closed(); recover(); validateFolder(folder);
            File destination = bindingFile(identity, profile, pin); directory(destination.getParentFile());
            File[] files = destination.getParentFile().listFiles();
            if (files == null || files.length > 1024) throw invalid("Limite de vínculos PSP excedido.");
            for (File file : files) {
                Properties p = properties(file);
                if (folder.equalsIgnoreCase(p.getProperty("folder", "")) &&
                    (!identity.equals(p.getProperty("identity")) || !profile.equals(p.getProperty("profile")) || !pin.equals(p.getProperty("pin"))))
                    throw invalid("Esta pasta PSP já pertence a outro jogo, perfil ou PC. O vínculo anterior foi preservado.");
            }
            // Also refuse aliases differing only by case on case-sensitive Android storage.
            for (Folder f : folders()) if (folder.equalsIgnoreCase(f.name) && !folder.equals(f.name)) throw invalid("Nome de pasta ambíguo por maiúsculas/minúsculas.");
            Binding previous = binding(identity, profile, pin);
            Properties p = new Properties(); p.setProperty("identity", identity); p.setProperty("profile", profile);
            p.setProperty("pin", pin); p.setProperty("folder", folder);
            if (previous != null && folder.equals(previous.folder) && previous.revisionId != null) p.setProperty("revision", previous.revisionId);
            writeProperties(destination, p);
        }
    }
    public void recordRevision(String identity, String profile, String pin, String folder, String revision) throws Exception {
        synchronized (LOCK) {
            closed(); Binding b = binding(identity, profile, pin);
            if (b == null || !folder.equals(b.folder) || !revision.matches("psp:v1:[0-9a-f]{64}")) throw invalid("Vínculo PSP mudou durante transferência.");
            File file = bindingFile(identity, profile, pin); Properties p = properties(file); p.setProperty("revision", revision); writeProperties(file, p);
        }
    }
    public Bundle export(String identity, String profile, String pin) throws Exception {
        synchronized (LOCK) {
            closed(); recover(); Binding b = binding(identity, profile, pin);
            if (b == null) throw invalid("Escolha e associe uma pasta PSP primeiro.");
            File source = new File(root, b.folder);
            List<Entry> files = snapshot(source, true);
            String revision = revision(b.folder, files);
            if (!revision.equals(revision(b.folder, snapshot(source, true)))) throw invalid("Save PSP mudou durante leitura.");
            closed();
            return new Bundle(1, FORMAT, identity, profile, b.folder, revision, files);
        }
    }
    public String localRevision(String folder) throws Exception {
        synchronized (LOCK) { closed(); recover(); validateFolder(folder); return currentRevision(new File(root, folder), folder); }
    }
    private static String currentRevision(File target, String folder) throws Exception {
        if (!target.exists()) { safe(target); return null; }
        if (!target.isDirectory()) throw invalid("Destino PSP não é uma pasta.");
        List<Entry> entries = snapshot(target, true);
        return entries.isEmpty() ? null : revision(folder, entries);
    }
    /** expectedLocalRevision is captured before the user's confirmation. */
    public boolean install(Bundle bundle, String identity, String profile, String pin, String expectedLocalRevision) throws Exception {
        return install(bundle, identity, profile, pin, expectedLocalRevision, () -> {});
    }
    boolean install(Bundle bundle, String identity, String profile, String pin, String expectedLocalRevision, Runnable afterBackup) throws Exception {
        synchronized (LOCK) {
            closed(); recover(); Binding binding = binding(identity, profile, pin);
            if (binding == null) throw invalid("Associe uma pasta PSP antes de receber.");
            validate(bundle, identity, profile, binding.folder);
            directory(root);
            for (Folder f : folders()) if (f.name.equalsIgnoreCase(bundle.folder) && !f.name.equals(bundle.folder)) throw invalid("Destino PSP ambíguo.");
            File target = new File(root, bundle.folder);
            String previous = currentRevision(target, bundle.folder);
            if (bundle.revisionId.equals(previous)) return false;
            if (!Objects.equals(previous, expectedLocalRevision)) throw invalid("Conflito: save local mudou após a confirmação. Nenhum save substituído.");
            String id = UUID.randomUUID().toString(); File transaction = new File(new File(metadata, "history"), id);
            File stage = new File(transaction, "incoming"), backup = new File(transaction, "previous");
            directory(stage);
            for (Entry entry : bundle.files) {
                File file = new File(stage, entry.path); directory(file.getParentFile());
                try (FileOutputStream out = new FileOutputStream(file)) { out.write(Base64.getDecoder().decode(entry.dataBase64)); out.getFD().sync(); }
            }
            if (!bundle.revisionId.equals(currentRevision(stage, bundle.folder))) throw invalid("Staging PSP falhou na verificação.");
            closed();
            if (!Objects.equals(previous, currentRevision(target, bundle.folder))) throw invalid("Save PSP mudou durante preparação.");
            Properties journal = new Properties(); journal.setProperty("folder", bundle.folder); journal.setProperty("id", id);
            journal.setProperty("incoming", bundle.revisionId); journal.setProperty("previous", previous == null ? "" : previous);
            journal.setProperty("hadTarget", Boolean.toString(target.exists()));
            writeProperties(new File(metadata, "journal.properties"), journal);
            try {
                if (target.exists()) {
                    Files.move(target.toPath(), backup.toPath());
                    if (!Objects.equals(previous, currentRevision(backup, bundle.folder))) throw invalid("Backup PSP falhou na verificação.");
                }
                afterBackup.run(); closed();
                Files.move(stage.toPath(), target.toPath());
                if (!bundle.revisionId.equals(currentRevision(target, bundle.folder))) throw invalid("Save PSP aplicado falhou na verificação.");
                Files.delete(new File(metadata, "journal.properties").toPath());
                return true;
            } catch (Exception error) { recover(); throw error; }
        }
    }
    /** Recovery only accepts the old or the fully verified new tree; unknown bytes are never deleted. */
    public void recover() throws Exception {
        synchronized (LOCK) {
            closed(); File file = new File(metadata, "journal.properties");
            if (!file.exists()) return;
            Properties p = properties(file); String folder = p.getProperty("folder"), id = p.getProperty("id"); validateFolder(folder);
            if (id == null || !UUID.fromString(id).toString().equals(id)) throw invalid("Journal PSP inválido.");
            String incoming = p.getProperty("incoming"), previous = p.getProperty("previous", "");
            if (incoming == null || !incoming.matches("psp:v1:[0-9a-f]{64}") || (!previous.isEmpty() && !previous.matches("psp:v1:[0-9a-f]{64}"))) throw invalid("Journal PSP inválido.");
            File target = new File(root, folder), backup = new File(new File(new File(metadata, "history"), id), "previous");
            safe(target); safe(backup);
            String current = currentRevision(target, folder), prior = previous.isEmpty() ? null : previous;
            if (backup.exists() && !Objects.equals(prior, currentRevision(backup, folder))) throw invalid("Backup PSP alterado; recuperação suspensa.");
            if (incoming.equals(current)) {
                if (Boolean.parseBoolean(p.getProperty("hadTarget")) && !backup.exists()) throw invalid("Backup PSP ausente; recuperação suspensa.");
            } else if (!target.exists() && backup.exists()) {
                directory(target); copyTree(backup, target);
                if (!Objects.equals(prior, currentRevision(target, folder))) throw invalid("Restauração PSP falhou; backup preservado.");
            } else if (!Objects.equals(prior, current)) throw invalid("Destino PSP mudou; recuperação manual necessária, backup preservado.");
            Files.delete(file.toPath());
        }
    }
    private static void copyTree(File from, File to) throws Exception {
        safe(from); directory(to); File[] children = from.listFiles();
        if (children == null) throw invalid("Backup PSP ilegível.");
        for (File child : children) {
            safe(child); File output = new File(to, child.getName());
            if (child.isDirectory()) copyTree(child, output); else Files.copy(child.toPath(), output.toPath());
        }
    }
    private static Properties properties(File file) throws IOException {
        safe(file); if (!file.isFile() || file.length() > 65536) throw invalid("Metadados PSP inválidos.");
        Properties p = new Properties(); try (InputStream in = new FileInputStream(file)) { p.load(in); } return p;
    }
    private static void writeProperties(File file, Properties properties) throws IOException {
        directory(file.getParentFile()); safe(file); File temp = new File(file.getParentFile(), UUID.randomUUID() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) { properties.store(out, "BRUM PSP Save Sync"); out.getFD().sync(); }
        try { Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException ignored) { Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING); }
    }
}
