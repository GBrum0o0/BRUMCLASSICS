package com.brumclassics.mobile.emulation;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/** Pure-JVM reader for PSP ISO/CSO disc metadata (PSP_GAME/PARAM.SFO). */
public final class PspDiscIdentityReader {
    private static final int SECTOR_SIZE = 2048;

    public static final class PspDiscIdentity {
        public final String format;
        public final String discId;
        public final String discVersion;
        public final String title;
        public final String category;

        public PspDiscIdentity(String format, String discId, String discVersion, String title, String category) {
            this.format = format == null ? "" : format;
            this.discId = discId == null ? "" : discId;
            this.discVersion = discVersion == null ? "" : discVersion;
            this.title = title == null ? "" : title;
            this.category = category == null ? "" : category;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PspDiscIdentity)) return false;
            PspDiscIdentity that = (PspDiscIdentity) o;
            return format.equals(that.format)
                && discId.equals(that.discId)
                && discVersion.equals(that.discVersion)
                && title.equals(that.title)
                && category.equals(that.category);
        }

        @Override
        public int hashCode() {
            return Objects.hash(format, discId, discVersion, title, category);
        }
    }

    private interface RangeReader {
        byte[] read(long offset, int length) throws IOException;
    }

    private static final class IsoDirEntry {
        final long lba;
        final int size;
        final boolean isDir;

        IsoDirEntry(long lba, int size, boolean isDir) {
            this.lba = lba;
            this.size = size;
            this.isDir = isDir;
        }
    }

    private PspDiscIdentityReader() {}

    public static String normalizeDiscId(String raw) {
        if (raw == null) return "";
        StringBuilder cleaned = new StringBuilder(16);
        String trimmed = raw.trim().toUpperCase(Locale.ROOT);
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
                cleaned.append(c);
            }
        }
        if (cleaned.length() != 9) return "";
        for (int i = 0; i < 4; i++) {
            char c = cleaned.charAt(i);
            if (c < 'A' || c > 'Z') return "";
        }
        for (int i = 4; i < 9; i++) {
            char c = cleaned.charAt(i);
            if (c < '0' || c > '9') return "";
        }
        return cleaned.toString();
    }

    public static PspDiscIdentity inspect(File romFile) {
        if (romFile == null || !romFile.isFile() || Files.isSymbolicLink(romFile.toPath())) return null;
        String name = romFile.getName().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".iso") && !name.endsWith(".cso")) return null;
        long fileSize = romFile.length();
        if (fileSize < 24) return null;

        try (RandomAccessFile raf = new RandomAccessFile(romFile, "r")) {
            byte[] magicBytes = readExactOrPrefix(raf, 0L, 4);
            if (magicBytes == null || magicBytes.length < 4) return null;
            String magic = new String(magicBytes, StandardCharsets.US_ASCII);
            boolean isCso = "CISO".equals(magic);

            RangeReader reader;
            if (isCso) {
                reader = makeCsoReader(raf, fileSize);
                if (reader == null) return null;
            } else {
                reader = (offset, length) -> {
                    if (offset < 0 || offset >= fileSize || length <= 0) return null;
                    int toRead = (int) Math.min(length, fileSize - offset);
                    return readExactOrPrefix(raf, offset, toRead);
                };
            }

            byte[] pvd = reader.read(16L * SECTOR_SIZE, SECTOR_SIZE);
            if (pvd == null || pvd.length < 190) return null;
            if (!"CD001".equals(new String(pvd, 1, 5, StandardCharsets.US_ASCII))) return null;

            long rootLba = readUInt32LE(pvd, 156 + 2);
            int rootSize = (int) Math.min(256L * 1024L, readUInt32LE(pvd, 156 + 10));
            if (rootLba <= 0 || rootSize <= 0) return null;

            byte[] rootBuf = reader.read(rootLba * SECTOR_SIZE, rootSize);
            if (rootBuf == null) return null;
            Map<String, IsoDirEntry> rootEntries = parseIsoDirectoryEntries(rootBuf);
            IsoDirEntry pspGame = rootEntries.get("PSP_GAME");
            if (pspGame == null || !pspGame.isDir || pspGame.size <= 0) return null;

            byte[] pspDirBuf = reader.read(pspGame.lba * SECTOR_SIZE, Math.min(256 * 1024, pspGame.size));
            if (pspDirBuf == null) return null;
            Map<String, IsoDirEntry> pspEntries = parseIsoDirectoryEntries(pspDirBuf);
            IsoDirEntry sfoEntry = pspEntries.get("PARAM.SFO");
            if (sfoEntry == null || sfoEntry.isDir || sfoEntry.size <= 0 || sfoEntry.size > 1024 * 1024) return null;

            byte[] sfoBuf = reader.read(sfoEntry.lba * SECTOR_SIZE, sfoEntry.size);
            if (sfoBuf == null) return null;
            Map<String, String> fields = parseParamSfo(sfoBuf);
            if (fields == null) return null;

            String discId = normalizeDiscId(fields.get("DISC_ID"));
            if (discId.isEmpty()) return null;

            String version = fields.get("DISC_VERSION");
            String title = fields.get("TITLE");
            String category = fields.get("CATEGORY");
            return new PspDiscIdentity(
                isCso ? "cso" : "iso",
                discId,
                version == null ? "" : version.trim(),
                title == null ? "" : title.trim(),
                category == null ? "" : category.trim()
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    public static Map<String, String> parseParamSfo(byte[] data) {
        if (data == null || data.length < 20) return null;
        if (data[0] != 0x00 || data[1] != 'P' || data[2] != 'S' || data[3] != 'F') return null;

        int keyTableOffset = (int) readUInt32LE(data, 8);
        int dataTableOffset = (int) readUInt32LE(data, 12);
        long entryCountLong = readUInt32LE(data, 16);
        if (entryCountLong < 0 || entryCountLong > 512) return null;
        int entryCount = (int) entryCountLong;
        if (20 + entryCount * 16 > data.length) return null;

        Map<String, String> fields = new LinkedHashMap<>();
        for (int i = 0; i < entryCount; i++) {
            int base = 20 + i * 16;
            int keyRel = readUInt16LE(data, base);
            int fmt = readUInt16LE(data, base + 2);
            long dataLenLong = readUInt32LE(data, base + 4);
            long dataRelLong = readUInt32LE(data, base + 12);

            int keyStart = keyTableOffset + keyRel;
            if (keyStart < 0 || keyStart >= data.length) continue;
            int keyEnd = keyStart;
            while (keyEnd < data.length && data[keyEnd] != 0) keyEnd++;
            String key = new String(data, keyStart, keyEnd - keyStart, StandardCharsets.UTF_8);
            if (key.isEmpty()) continue;

            if (dataLenLong < 0 || dataLenLong > data.length || dataRelLong < 0) continue;
            long valStartLong = (long) dataTableOffset + dataRelLong;
            if (valStartLong < 0 || valStartLong + dataLenLong > data.length) continue;
            int valStart = (int) valStartLong;
            int dataLen = (int) dataLenLong;

            if (fmt == 0x0204 || fmt == 0x0004) {
                String raw = new String(data, valStart, dataLen, StandardCharsets.UTF_8);
                fields.put(key, trimNullsAndWhitespace(raw));
            } else if (fmt == 0x0404 && dataLen >= 4) {
                fields.put(key, String.valueOf(readUInt32LE(data, valStart)));
            }
        }
        return fields;
    }

    private static String trimNullsAndWhitespace(String s) {
        int start = 0;
        int end = s.length();
        while (start < end && (s.charAt(start) == '\0' || Character.isWhitespace(s.charAt(start)))) start++;
        while (end > start && (s.charAt(end - 1) == '\0' || Character.isWhitespace(s.charAt(end - 1)))) end--;
        return s.substring(start, end);
    }

    private static Map<String, IsoDirEntry> parseIsoDirectoryEntries(byte[] dirBuf) {
        Map<String, IsoDirEntry> out = new LinkedHashMap<>();
        int pos = 0;
        while (pos < dirBuf.length) {
            int recLen = dirBuf[pos] & 0xFF;
            if (recLen == 0) {
                int nextSector = ((pos / SECTOR_SIZE) + 1) * SECTOR_SIZE;
                if (nextSector <= pos) break;
                pos = nextSector;
                continue;
            }
            if (pos + recLen > dirBuf.length || recLen < 33) break;
            long lba = readUInt32LE(dirBuf, pos + 2);
            long sizeLong = readUInt32LE(dirBuf, pos + 10);
            int flags = dirBuf[pos + 25] & 0xFF;
            int nameLen = dirBuf[pos + 32] & 0xFF;
            if (33 + nameLen <= recLen && sizeLong <= Integer.MAX_VALUE) {
                String rawName = new String(dirBuf, pos + 33, nameLen, StandardCharsets.US_ASCII);
                int semi = rawName.indexOf(';');
                String clean = (semi >= 0 ? rawName.substring(0, semi) : rawName).trim().toUpperCase(Locale.ROOT);
                if (!clean.isEmpty() && !"\u0000".equals(clean) && !"\u0001".equals(clean)) {
                    out.put(clean, new IsoDirEntry(lba, (int) sizeLong, (flags & 0x02) != 0));
                }
            }
            pos += recLen;
        }
        return out;
    }

    private static RangeReader makeCsoReader(RandomAccessFile raf, long fileSize) throws IOException {
        byte[] header = readExactOrPrefix(raf, 0L, 24);
        if (header == null || header.length < 24) return null;
        long totalBytes = readUInt64LE(header, 8);
        long blockSizeLong = readUInt32LE(header, 16);
        int align = header[21] & 0xFF;
        if (blockSizeLong <= 0 || blockSizeLong > 1024L * 1024L || (blockSizeLong % SECTOR_SIZE) != 0) return null;
        if (totalBytes <= 0 || totalBytes > 8L * 1024L * 1024L * 1024L || align >= 31) return null;
        int blockSize = (int) blockSizeLong;
        long totalBlocksLong = (totalBytes + blockSize - 1L) / blockSize;
        if (totalBlocksLong <= 0 || totalBlocksLong > 4_194_304L) return null;
        int totalBlocks = (int) totalBlocksLong;
        int indexBytes = (totalBlocks + 1) * 4;
        if (24L + indexBytes > fileSize) return null;
        byte[] indexBuf = readExactOrPrefix(raf, 24L, indexBytes);
        if (indexBuf == null || indexBuf.length < indexBytes) return null;

        final Map<Integer, byte[]> cache = new LinkedHashMap<>();
        return (offset, length) -> {
            if (offset < 0 || offset >= totalBytes || length <= 0) return null;
            int maxLen = (int) Math.min(length, totalBytes - offset);
            byte[] out = new byte[maxLen];
            int outPos = 0;
            while (outPos < maxLen) {
                long cur = offset + outPos;
                int blkIdx = (int) (cur / blockSize);
                int inBlk = (int) (cur % blockSize);
                byte[] blk = readCsoBlock(raf, fileSize, indexBuf, totalBlocks, blockSize, align, blkIdx, cache);
                if (blk == null || blk.length == 0 || inBlk >= blk.length) break;
                int take = Math.min(maxLen - outPos, blk.length - inBlk);
                System.arraycopy(blk, inBlk, out, outPos, take);
                outPos += take;
            }
            return outPos == 0 ? null : (outPos == maxLen ? out : Arrays.copyOf(out, outPos));
        };
    }

    private static byte[] readCsoBlock(RandomAccessFile raf,
                                       long fileSize,
                                       byte[] indexBuf,
                                       int totalBlocks,
                                       int blockSize,
                                       int align,
                                       int index,
                                       Map<Integer, byte[]> cache) throws IOException {
        if (index < 0 || index >= totalBlocks) return null;
        byte[] hit = cache.get(index);
        if (hit != null) return hit;

        long rawPos = readUInt32LE(indexBuf, index * 4);
        long rawNext = readUInt32LE(indexBuf, (index + 1) * 4);
        boolean uncompressed = (rawPos & 0x80000000L) != 0;
        long startOffset = (rawPos & 0x7FFFFFFFL) << align;
        long endOffset = (rawNext & 0x7FFFFFFFL) << align;
        byte[] block;
        if (endOffset <= startOffset) {
            block = new byte[blockSize];
        } else {
            int readLen = (int) Math.min(endOffset - startOffset, blockSize * 2L);
            if (startOffset + readLen > fileSize) return null;
            byte[] raw = readExactOrPrefix(raf, startOffset, readLen);
            if (raw == null) return null;
            if (uncompressed) {
                block = raw.length <= blockSize ? raw : Arrays.copyOf(raw, blockSize);
            } else {
                block = inflateCsoBlock(raw, blockSize);
                if (block == null) return null;
            }
        }
        if (cache.size() >= 32) cache.clear();
        cache.put(index, block);
        return block;
    }

    private static byte[] inflateCsoBlock(byte[] raw, int blockSize) {
        byte[] out = inflateWithMode(raw, blockSize, true);
        if (out != null) return out;
        return inflateWithMode(raw, blockSize, false);
    }

    private static byte[] inflateWithMode(byte[] raw, int blockSize, boolean nowrap) {
        Inflater inflater = new Inflater(nowrap);
        try {
            inflater.setInput(raw);
            byte[] dst = new byte[blockSize];
            int total = 0;
            while (!inflater.finished() && total < blockSize) {
                int n = inflater.inflate(dst, total, blockSize - total);
                if (n == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break;
                }
                total += n;
            }
            if (total <= 0) return null;
            return total == blockSize ? dst : Arrays.copyOf(dst, total);
        } catch (DataFormatException ignored) {
            return null;
        } finally {
            inflater.end();
        }
    }

    private static byte[] readExactOrPrefix(RandomAccessFile raf, long offset, int length) throws IOException {
        if (offset < 0 || length <= 0) return null;
        raf.seek(offset);
        byte[] buf = new byte[length];
        int total = 0;
        while (total < length) {
            int n = raf.read(buf, total, length - total);
            if (n < 0) break;
            total += n;
        }
        if (total == 0) return null;
        return total == length ? buf : Arrays.copyOf(buf, total);
    }

    private static int readUInt16LE(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
    }

    private static long readUInt32LE(byte[] data, int offset) {
        return (data[offset] & 0xFFL)
            | ((data[offset + 1] & 0xFFL) << 8)
            | ((data[offset + 2] & 0xFFL) << 16)
            | ((data[offset + 3] & 0xFFL) << 24);
    }

    private static long readUInt64LE(byte[] data, int offset) {
        return readUInt32LE(data, offset) | (readUInt32LE(data, offset + 4) << 32);
    }
}
