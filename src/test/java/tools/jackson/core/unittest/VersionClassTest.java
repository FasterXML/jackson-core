package tools.jackson.core.unittest;

import java.io.ByteArrayOutputStream;

import org.junit.jupiter.api.Test;

import tools.jackson.core.*;
import tools.jackson.core.json.PackageVersion;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for class {@link Version}.
 */
class VersionClassTest
        extends JacksonCoreTestBase
{
    @Test
    void coreVersions() throws Exception
    {
        assertEquals(PackageVersion.VERSION, JSON_FACTORY.version());
        try (JsonParser p = JSON_FACTORY.createParser(ObjectReadContext.empty(), "true")) {
            assertEquals(PackageVersion.VERSION, p.version());
        }
        try (JsonGenerator g = JSON_FACTORY.createGenerator(ObjectWriteContext.empty(),
                new ByteArrayOutputStream())) {
            assertEquals(PackageVersion.VERSION, g.version());
        }
    }

    @Test
    void unknownVersion() {
        Version unk = Version.unknownVersion();
        assertEquals("0.0.0", unk.toString());
        assertEquals("//0.0.0", unk.toFullString());
        assertEquals(unk, unk);
        // Happens to be 0 at this point (Jackson 2.16)
        assertEquals(0, unk.hashCode());

        // [core#1141]: Avoid NPE for snapshot-info
        assertEquals(unk, new Version(0, 0, 0, null, null, null));

        Version other = new Version(2, 8, 4, "", "groupId", "artifactId");
        assertEquals("2.8.4", other.toString());
        assertEquals("groupId/artifactId/2.8.4", other.toFullString());
    }

    @Test
    void equalsAndHashCode() {
        Version version1 = new Version(1, 2, 3, "", "", "");
        Version version2 = new Version(1, 2, 3, "", "", "");

        assertEquals(version1, version2);
        assertEquals(version2, version1);
        assertEquals(version1.hashCode(), version2.hashCode());
    }

    @Test
    void compareTo() {
        Version unk = Version.unknownVersion();

        assertEquals(0, unk.compareTo(new Version(0, 0, 0, "", "", "")));
        assertEquals(263, unk.compareTo(new Version(0, -263, -1820, "", "", "")));
        int diff = unk.compareTo(new Version(-1, 0, 0, "SNAPSHOT", "groupId", "artifactId"));
        assertTrue(diff < 0, "Diff should be negative, was: "+diff);
        assertTrue(unk.compareTo(new Version(0, 0, 0, "SNAPSHOT", "groupId", "artifactId")) < 0);
        assertTrue(new Version(0, 0, 0, null, null, "")
                .compareTo(new Version(0, 0, 0, "", "", "//0.0.0")) < 0);
    }

    @Test
    void compareToWithSnapshot() {
        Version alpha = new Version(0, 0, 0, "alpha", "com.fasterxml", "bogus");
        Version beta = new Version(0, 0, 0, "beta", "com.fasterxml", "bogus");

        assertEquals(0, alpha.compareTo(new Version(0, 0, 0, "alpha", "com.fasterxml", "bogus")));
        _assertLessThan(alpha, beta);
        // Snapshot version sorts before release, whether snapshot is null or empty
        _assertLessThan(beta, new Version(0, 0, 0, null, "com.fasterxml", "bogus"));
        _assertLessThan(beta, new Version(0, 0, 0, "", "com.fasterxml", "bogus"));
    }

    private void _assertLessThan(Version smaller, Version larger) {
        assertTrue(smaller.compareTo(larger) < 0);
        assertTrue(larger.compareTo(smaller) > 0);
    }
}
