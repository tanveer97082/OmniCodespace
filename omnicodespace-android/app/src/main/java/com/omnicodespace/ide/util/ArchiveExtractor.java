package com.omnicodespace.ide.util;

import android.system.ErrnoException;
import android.system.Os;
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
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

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
        Path root = targetDir.getCanonicalFile().toPath();
        byte[] buffer = new byte[BUFFER_SIZE];
        int count = 0;
        List<File> directories = new ArrayList<>();
        List<Integer> directoryModes = new ArrayList<>();

        TarArchiveEntry entry;
        while ((entry = tarIn.getNextEntry()) != null) {
            Path archivePath = Paths.get(entry.getName());
            if (archivePath.isAbsolute()) {
                throw new SecurityException("Blocked archive path traversal: " + entry.getName());
            }
            File outFile = root.resolve(archivePath).normalize().toFile();
            Path output = outFile.getCanonicalFile().toPath();
            if (!output.equals(root) && !output.startsWith(root)) {
                throw new SecurityException("Blocked archive path traversal: " + entry.getName());
            }

            if (entry.isDirectory()) {
                if (!outFile.isDirectory() && !outFile.mkdirs()) {
                    throw new IOException("Unable to create archive directory: " + entry.getName());
                }
                directories.add(outFile);
                directoryModes.add(entry.getMode());
            } else if (entry.isSymbolicLink()) {
                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    throw new IOException("Unable to create symlink parent for " + entry.getName());
                }
                Path linkTarget = Paths.get(entry.getLinkName());
                Path resolvedTarget = linkTarget.isAbsolute()
                        ? linkTarget
                        : outFile.toPath().getParent().resolve(linkTarget).normalize().toAbsolutePath();
                if (linkTarget.isAbsolute() || !resolvedTarget.startsWith(root) ||
                        !resolvedTarget.toFile().getCanonicalFile().toPath().startsWith(root)) {
                    throw new SecurityException("Blocked archive symlink outside target directory: " + entry.getName());
                }
                Files.deleteIfExists(outFile.toPath());
                try {
                    Os.symlink(entry.getLinkName(), outFile.getAbsolutePath());
                } catch (ErrnoException error) {
                    throw new IOException("Could not recreate archive symlink " + entry.getName(), error);
                }
            } else {
                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    throw new IOException("Unable to create archive parent for " + entry.getName());
                }

                try (BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(outFile))) {
                    int read;
                    while ((read = tarIn.read(buffer)) != -1) {
                        bos.write(buffer, 0, read);
                    }
                }

                chmod(outFile, entry.getMode());
                count++;
            }
        }
        for (int index = directories.size() - 1; index >= 0; index--) {
            chmod(directories.get(index), directoryModes.get(index));
        }
        return count;
    }

    private static void chmod(File file, int archiveMode) throws IOException {
        int mode = archiveMode & 0777;
        if (mode == 0) mode = 0755;
        try {
            Os.chmod(file.getAbsolutePath(), mode);
        } catch (ErrnoException error) {
            throw new IOException("Could not restore file permissions for " + file.getName(), error);
        }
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
