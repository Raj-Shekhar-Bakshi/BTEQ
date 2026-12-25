package com.example.bteq.profile;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Pure-Java UTF-8 file read and atomic write helpers shared by profile and preset stores.
 */
final class ProfileFileIo {
    private ProfileFileIo() {
    }

    /** Reads a UTF-8 file into a string, or returns null if missing or not a file. */
    static String readUtf8(File file) throws IOException {
        if (file == null || !file.exists() || !file.isFile()) {
            return null;
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
        }
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }

    /** Writes UTF-8 content to a temp file and atomically replaces the target file. */
    static void writeUtf8Atomic(File target, String content) throws IOException {
        if (target == null) {
            throw new IllegalArgumentException("Target file must not be null");
        }
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Failed to create directory: " + parent);
        }
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.getFD().sync();
        }
        try {
            Files.move(tmp.toPath(), target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
