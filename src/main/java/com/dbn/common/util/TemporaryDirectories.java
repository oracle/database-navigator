/*
 * Copyright 2026 Oracle and/or its affiliates
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.dbn.common.util;

import com.dbn.common.thread.Background;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.PathManager;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.dbn.diagnostics.Diagnostics.conditionallyLog;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

/** Creates private temporary directories with persistent tracking and cleanup after interrupted shutdowns. */
@Slf4j
@UtilityClass
public class TemporaryDirectories {
    private static final String DIRECTORY_PREFIX = "dbn-temp-";
    private static final String ENTRY_SUFFIX = ".entry";
    private static final String HEADER = "DBN temporary directory v1\n";
    private static final int MAX_ENTRY_BYTES = 16 * 1024;
    private static final AtomicBoolean INITIALIZED = new AtomicBoolean();
    private static final Object JOURNAL_LOCK = new Object();
    private static final Set<Path> ACTIVE_ENTRIES = ConcurrentHashMap.newKeySet();

    public static void initialize() {
        if (INITIALIZED.compareAndSet(false, true)) Background.run(() -> cleanupAbandoned());
    }

    /**
     * Creates and journals a locked directory. Performs filesystem I/O; call from a background thread.
     * Keep the returned handle until its contents are no longer in use, then dispose it.
     */
    public static Directory create(String purpose) throws IOException {
        if (purpose == null || !purpose.matches("[a-z][a-z0-9-]{0,63}")) {
            throw new IllegalArgumentException("Invalid temporary directory purpose");
        }
        initialize();
        Path temporaryRoot = new File(System.getProperty("java.io.tmpdir")).getCanonicalFile().toPath();
        Path directory = FilePermissions.createOwnerOnlyTempDirectory(temporaryRoot, DIRECTORY_PREFIX + purpose + "-");
        try {
            return register(directory);
        } catch (IOException | RuntimeException | Error e) {
            try {
                LinkRejectingFiles.deleteTreeNoFollow(directory);
            } catch (Throwable cleanupFailure) {
                e.addSuppressed(cleanupFailure);
            }
            throw e;
        }
    }

    private static Directory register(Path directory) throws IOException {
        synchronized (JOURNAL_LOCK) {
            Path journal = getJournalDirectory();
            try (FileChannel lockChannel = openJournalLock(journal);
                 FileLock ignored = lockChannel.lock()) {
                Path path = journal.resolve(directory.getFileName() + ENTRY_SUFFIX);
                FileChannel channel = FileChannel.open(path, CREATE_NEW, READ, WRITE, NOFOLLOW_LINKS);
                try {
                    FileLock lock = channel.lock();
                    FilePermissions.restrictToOwner(path);
                    ByteBuffer contents = UTF_8.encode(HEADER + directory);
                    if (contents.remaining() > MAX_ENTRY_BYTES) throw new IOException("Temporary directory path exceeds journal entry limit");
                    while (contents.hasRemaining()) channel.write(contents);
                    channel.force(true);
                    ACTIVE_ENTRIES.add(path);
                    return new Directory(directory, path, lock);
                } catch (IOException | RuntimeException | Error e) {
                    try {
                        channel.close();
                        LinkRejectingFiles.deleteIfExistsNoFollow(path);
                    } catch (Throwable cleanupFailure) {
                        e.addSuppressed(cleanupFailure);
                    }
                    throw e;
                }
            }
        }
    }

    private static void cleanupAbandoned() {
        synchronized (JOURNAL_LOCK) {
            try {
                Path journal = getJournalDirectory();
                try (FileChannel lockChannel = openJournalLock(journal);
                     FileLock ignored = lockChannel.lock();
                     DirectoryStream<Path> entries = Files.newDirectoryStream(journal, DIRECTORY_PREFIX + "*" + ENTRY_SUFFIX)) {
                    for (Path path : entries) {
                        // Avoid opening our own locked files: closing another channel can release process-wide locks on some systems.
                        if (ACTIVE_ENTRIES.contains(path)) continue;
                        cleanupAbandonedEntry(path);
                    }
                }
            } catch (Exception e) {
                conditionallyLog(e);
                log.warn("Failed to clean up abandoned temporary directories", e);
            }
        }
    }

    private static void cleanupAbandonedEntry(Path path) {
        try {
            LinkRejectingFiles.validatePathNoFollow(path);
            try (FileChannel channel = FileChannel.open(path, READ, WRITE, NOFOLLOW_LINKS);
                 FileLock lock = channel.tryLock()) {
                if (lock == null) return; // A running IDE still owns this directory.
                Path directory = readDirectory(path, channel);
                LinkRejectingFiles.deleteTreeNoFollow(directory);
            }
            // Windows requires the entry channel to be closed before deleting its file.
            LinkRejectingFiles.deleteIfExistsNoFollow(path);
        } catch (OverlappingFileLockException e) {
            conditionallyLog(e);
        } catch (Exception e) {
            conditionallyLog(e);
            log.warn("Failed to clean up temporary directory recorded in {}", path, e);
        }
    }

    private static Path readDirectory(Path entry, FileChannel channel) throws IOException {
        long size = channel.size();
        if (size <= HEADER.length() || size > MAX_ENTRY_BYTES) throw new IOException("Invalid temporary directory journal entry");
        ByteBuffer contents = ByteBuffer.allocate((int) size);
        while (contents.hasRemaining()) {
            if (channel.read(contents) < 0) throw new IOException("Incomplete temporary directory journal entry");
        }
        contents.flip();
        String value = UTF_8.decode(contents).toString();
        if (!value.startsWith(HEADER)) throw new IOException("Invalid temporary directory journal header");

        Path directory = Path.of(value.substring(HEADER.length()));
        if (!directory.isAbsolute() || !directory.equals(directory.normalize()) || directory.getFileName() == null ||
                !directory.getFileName().toString().startsWith(DIRECTORY_PREFIX) ||
                !entry.getFileName().toString().equals(directory.getFileName() + ENTRY_SUFFIX)) {
            throw new IOException("Invalid temporary directory in journal");
        }
        LinkRejectingFiles.validatePathNoFollow(directory);
        return directory;
    }

    private static Path getJournalDirectory() throws IOException {
        Path systemDirectory = new File(PathManager.getSystemPath()).getCanonicalFile().toPath();
        Path journal = systemDirectory.resolve("dbn-temp-directory-journal-v1");
        LinkRejectingFiles.createDirectoriesNoFollow(journal);
        FilePermissions.restrictToOwner(journal);
        return journal;
    }

    private static FileChannel openJournalLock(Path journal) throws IOException {
        Path path = journal.resolve("journal.lock");
        LinkRejectingFiles.validatePathNoFollow(path);
        return FileChannel.open(path, CREATE, WRITE, NOFOLLOW_LINKS);
    }

    /** Owns a temporary directory and its live lock; disposal schedules best-effort cleanup in background. */
    public static final class Directory implements Disposable {
        private final Path directory;
        private final Path journalEntry;
        private final FileLock lock;
        private boolean closed;

        private Directory(Path directory, Path journalEntry, FileLock lock) {
            this.directory = directory;
            this.journalEntry = journalEntry;
            this.lock = lock;
        }

        public Path getPath() {
            return directory;
        }

        @Override
        public void dispose() {
            Background.run(() -> cleanup());
        }

        private synchronized void cleanup() {
            if (closed) return;
            boolean deleted = false;
            try {
                LinkRejectingFiles.deleteTreeNoFollow(directory);
                deleted = true;
            } catch (Exception e) {
                conditionallyLog(e);
                log.warn("Failed to remove temporary directory {}", directory, e);
            } finally {
                try {
                    lock.channel().close(); // Closing the channel also releases its lock.
                } catch (IOException e) {
                    conditionallyLog(e);
                    log.warn("Failed to release temporary directory lock {}", journalEntry, e);
                }
                ACTIVE_ENTRIES.remove(journalEntry);
                closed = true;
            }
            if (deleted) {
                try {
                    LinkRejectingFiles.deleteIfExistsNoFollow(journalEntry);
                } catch (IOException e) {
                    conditionallyLog(e);
                    log.warn("Failed to remove temporary directory journal entry {}", journalEntry, e);
                }
            }
        }
    }
}
