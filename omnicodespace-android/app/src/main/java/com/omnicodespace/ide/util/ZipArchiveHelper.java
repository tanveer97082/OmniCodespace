package com.omnicodespace.ide.util;

import androidx.annotation.NonNull;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Production Java utility for workspace ZIP Import & Export.
 * Includes canonical path verification to prevent Zip-Slip traversal attacks.
 */
public final class ZipArchiveHelper {

    private static final int BUFFER_SIZE = 8192;

    private ZipArchiveHelper() {}

    public static void exportDirectoryToZip(@NonNull File sourceDir, @NonNull File destinationZip) throws IOException {
        File parent = destinationZip.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }

        try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(destinationZip)))) {
            String basePath = sourceDir.getCanonicalPath();
            zipRecursive(sourceDir, basePath, zos);
        }
    }

    private static void zipRecursive(File current, String basePath, ZipOutputStream zos) throws IOException {
        File[] children = current.listFiles();
        if (children == null) return;

        byte[] buffer = new byte[BUFFER_SIZE];
        for (File child : children) {
            if (child.getName().equals(".git")) continue;

            String entryName = child.getCanonicalPath()
                    .substring(basePath.length() + 1)
                    .replace(File.separatorChar, '/');

            if (child.isDirectory()) {
                zos.putNextEntry(new ZipEntry(entryName + "/"));
                zos.closeEntry();
                zipRecursive(child, basePath, zos);
            } else {
                zos.putNextEntry(new ZipEntry(entryName));
                try (BufferedInputStream bis = new BufferedInputStream(new FileInputStream(child))) {
                    int read;
                    while ((read = bis.read(buffer)) != -1) {
                        zos.write(buffer, 0, read);
                    }
                }
                zos.closeEntry();
            }
        }
    }

    public static int importZipToDirectory(@NonNull InputStream zipStream, @NonNull File targetDir) throws IOException {
        if (!targetDir.exists()) {
            targetDir.mkdirs();
        }
        String canonicalDestDir = targetDir.getCanonicalPath() + File.separator;
        int extractedFiles = 0;
        byte[] buffer = new byte[BUFFER_SIZE];

        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(zipStream))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                File outFile = new File(targetDir, entry.getName());
                String canonicalOutPath = outFile.getCanonicalPath();

                if (!canonicalOutPath.startsWith(canonicalDestDir)) {
                    throw new SecurityException("Blocked unsafe ZIP path traversal: " + entry.getName());
                }

                if (entry.isDirectory()) {
                    outFile.mkdirs();
                } else {
                    File parent = outFile.getParentFile();
                    if (parent != null && !parent.exists()) {
                        parent.mkdirs();
                    }
                    try (BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(outFile))) {
                        int read;
                        while ((read = zis.read(buffer)) != -1) {
                            bos.write(buffer, 0, read);
                        }
                    }
                    extractedFiles++;
                }
                zis.closeEntry();
            }
        }
        return extractedFiles;
    }
}
