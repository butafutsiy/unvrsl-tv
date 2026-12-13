package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class MigrationPolicyTest {
 @Test public void filenames(){assertTrue(MigrationBackup.imageName("unvrsl-phone-1.jpg"));assertTrue(MigrationBackup.imageName("x.PNG"));assertFalse(MigrationBackup.imageName("../x.jpg"));assertFalse(MigrationBackup.imageName("a/b.jpg"));assertFalse(MigrationBackup.imageName("x.apk"));}
 @Test public void crashes(){assertEquals(1,StartupGuard.next(1,1000,700000));assertEquals(2,StartupGuard.next(1,1000,2000));assertEquals(1,StartupGuard.next(2,3000,2000));}
}