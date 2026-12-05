package net.renan.photonplugin.backup;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BackupNamingTest {
    @TempDir java.nio.file.Path temp;

    @Test
    void recognizesAutomaticManualCollisionAndZipNamesCaseInsensitively() {
        assertTrue(BackupNaming.matches("backup_2026-12-04"));
        assertTrue(BackupNaming.matches("backup_2026-12-04_13-45-02-123-2.zip"));
        assertTrue(BackupNaming.matches("BACKUP_2026-12-04.ZIP"));
        assertFalse(BackupNaming.matches("backup_2026-13-04"));
        assertFalse(BackupNaming.matches("prefix_backup_2026-12-04"));
        assertFalse(BackupNaming.matches("backup_2026-12-04.zip.tmp"));
    }

    @Test
    void formatsDayAndTimestampDeterministically() {
        assertEquals("backup_2026-12-04", BackupNaming.dayFolderName(LocalDate.of(2026, 12, 4)));
        assertEquals("backup_2026-12-04_13-05-09-007",
                BackupNaming.timeFolderName(LocalDateTime.of(2026, 12, 4, 13, 5, 9, 7_000_000)));
    }

    @Test
    void parsesDateAndTimestampAndFallsBackForUnrecognizedName() throws Exception {
        assertEquals(LocalDateTime.of(2026, 12, 4, 0, 0),
                BackupNaming.getBackupCreationDate(temp.resolve("backup_2026-12-04").toFile()));
        assertEquals(LocalDateTime.of(2026, 12, 4, 13, 5, 9, 7_000_000),
                BackupNaming.getBackupCreationDate(temp.resolve("backup_2026-12-04_13-05-09-007-2.zip").toFile()));

        File ordinary = temp.resolve("ordinary.zip").toFile();
        assertEquals(LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(ordinary.lastModified()), java.time.ZoneId.systemDefault()),
                BackupNaming.getBackupCreationDate(ordinary));
        assertNotNull(BackupNaming.getBackupCreationDate(null));
    }

    @Test
    void zipHelpersHandleExtensionAndPreserveOtherNames() {
        assertTrue(BackupNaming.isZip("backup.ZIP"));
        assertFalse(BackupNaming.isZip("backup.zip.tmp"));
        assertEquals("backup", BackupNaming.baseName("backup.zip"));
        assertEquals("backup-folder", BackupNaming.baseName("backup-folder"));
    }
}
