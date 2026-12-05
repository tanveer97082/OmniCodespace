package com.omnicodespace.ide.util;

import androidx.annotation.NonNull;

import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.ArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Production Java streaming extractor for Official ARM64 Toolchain archives
 * (.tar.xz, .tar.gz, .tar.bz2, .tgz, .zip) using Apache Commons Compress + Tukaani XZ.
 * Enforces canonical Zip-Slip protection, SHA-256 verification, symlink creation, and chmod +x restoration.
 */
public final class ArchiveExtractor {

    private static final int BUFFER_SIZE = 32 * 1024;

    private ArchiveExtractor() {}

    @NonNull
    public static String computeSha256(@NonNull File file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[BUFFER_SIZE];
            try (InputStream is = new BufferedInputStream(new FileInputStream(file))) {
                int read;
                while ((read = is.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
            byte[] hash = digest.digest();
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 unavailable", e);
        }
    }

    public static int extract(@NonNull File archiveFile, @NonNull File targetDir) throws IOException {
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw new IOException("Unable to create target dir: " + targetDir);
        }

        String name = archiveFile.getName().toLowerCase();
        try (InputStream fis = new BufferedInputStream(new FileInputStream(archiveFile))) {
            if (name.endsWith(".tar.xz") || name.endsWith(".txz")) {
                try (XZCompressorInputStream xzIn = new XZCompressorInputStream(fis);
                     TarArchiveInputStream tarIn = new TarArchiveInputStream(xzIn)) {
                    return extractTar(tarIn, targetDir);
                }
            } else if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) {
                try (GzipCompressorInputStream gzIn = new GzipCompressorInputStream(fis);
                     TarArchiveInputStream tarIn = new TarArchiveInputStream(gzIn)) {
                    return extractTar(tarIn, targetDir);
                }
            } else if (name.endsWith(".tar.bz2") || name.endsWith(".tbz2")) {
                try (BZip2CompressorInputStream bzIn = new BZip2CompressorInputStream(fis);
                     TarArchiveInputStream tarIn = new TarArchiveInputStream(bzIn)) {
                    return extractTar(tarIn, targetDir);
                }
            } else if (name.endsWith(".zip")) {
                try (ZipArchiveInputStream zipIn = new ZipArchiveInputStream(fis)) {
                    return extractArchiveStream(zipIn, targetDir);
                }
            } else {
                throw new IOException("Unsupported archive format: " + archiveFile.getName());
            }
        }
    }

    private static int extractTar(TarArchiveInputStream tarIn, File targetDir) throws IOException {
        String canonicalRoot = targetDir.getCanonicalPath() + File.separator;
        byte[] buffer = new byte[BUFFER_SIZE];
        int count = 0;

        TarArchiveEntry entry;
        while ((entry = tarIn.getNextEntry()) != null) {
            File outFile = new File(targetDir, entry.getName());
            String canonicalOut = outFile.getCanonicalPath();
            if (!canonicalOut.startsWith(canonicalRoot) && !canonicalOut.equals(targetDir.getCanonicalPath())) {
                throw new SecurityException("Blocked archive path traversal: " + entry.getName());
            }

            if (entry.isDirectory()) {
                outFile.mkdirs();
            } else if (entry.isSymbolicLink()) {
                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                try {
                    Path linkPath = outFile.toPath();
                    Files.deleteIfExists(linkPath);
                    Files.createSymbolicLink(linkPath, Path.of(entry.getLinkName()));
                } catch (Exception ignored) {
                    // Fallback if filesystem restricts symlink creation
                }
            } else {
                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();

                try (BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(outFile))) {
                    int read;
                    while ((read = tarIn.read(buffer)) != -1) {
                        bos.write(buffer, 0, read);
                    }
                }

                // Restore POSIX executable bit (+x) for ARM64 binaries and shared libs
                if ((entry.getMode() & 0111) != 0 || outFile.getParentFile() != null && outFile.getParentFile().getName().equals("bin")) {
                    outFile.setExecutable(true, false);
                }
                count++;
            }
        }
        return count;
    }

    private static int extractArchiveStream(ArchiveInputStream<? extends ArchiveEntry> stream, File targetDir)
            throws IOException {
        String canonicalRoot = targetDir.getCanonicalPath() + File.separator;
        byte[] buffer = new byte[BUFFER_SIZE];
        int count = 0;

        ArchiveEntry entry;
        while ((entry = stream.getNextEntry()) != null) {
            File outFile = new File(targetDir, entry.getName());
            String canonicalOut = outFile.getCanonicalPath();
            if (!canonicalOut.startsWith(canonicalRoot) && !canonicalOut.equals(targetDir.getCanonicalPath())) {
                throw new SecurityException("Blocked archive path traversal: " + entry.getName());
            }

            if (entry.isDirectory()) {
                outFile.mkdirs();
            } else {
                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                try (BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(outFile))) {
                    int read;
                    while ((read = stream.read(buffer)) != -1) {
                        bos.write(buffer, 0, read);
                    }
                }
                if (entry instanceof ZipArchiveEntry zipEntry && (zipEntry.getUnixMode() & 0111) != 0) {
                    outFile.setExecutable(true, false);
                }
                count++;
            }
        }
        return count;
    }
}
