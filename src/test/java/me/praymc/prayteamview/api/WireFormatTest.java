package me.praymc.prayteamview.api;

import me.praymc.prayteamview.api.PrayTeamViewAPI.Member;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

// 모드의 SnapshotPayload/ResetPayload/RallyStatePayload.read 와 같은 순서로 읽어 본다
class WireFormatTest {

    @Test
    void snapshot() throws IOException {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        DataInputStream in = in(PrayTeamViewAPI.snapshot(7, 99, "minecraft:overworld", List.of(
                new Member(first, 0xFF112233, new Location(null, 1.5, 64, -3.25), "팀원"),
                new Member(second, 0xFF000000, null, null))));

        assertEquals(1, in.readUnsignedShort());
        assertEquals(7, in.readLong());
        assertEquals(99, in.readLong());
        assertEquals("minecraft:overworld", readUtf(in));
        assertEquals(2, readVarInt(in));

        assertEquals(first, new UUID(in.readLong(), in.readLong()));
        assertEquals(0xFF112233, in.readInt());
        assertEquals(3, in.readUnsignedByte());
        assertEquals(1.5, in.readDouble());
        assertEquals(64, in.readDouble());
        assertEquals(-3.25, in.readDouble());
        assertEquals("{\"text\":\"팀원\"}", readUtf(in));

        assertEquals(second, new UUID(in.readLong(), in.readLong()));
        assertEquals(0xFF000000, in.readInt());
        assertEquals(0, in.readUnsignedByte());
        assertEquals(0, in.available());
    }

    @Test
    void reset() throws IOException {
        DataInputStream in = in(PrayTeamViewAPI.reset(8));
        assertEquals(1, in.readUnsignedShort());
        assertEquals(8, in.readLong());
        assertEquals(0, in.available());
    }

    @Test
    void rally() throws IOException {
        // 512자 경계에 걸친 서로게이트 쌍은 통째로 잘려야 한다
        String name = "a".repeat(511) + "😀";
        DataInputStream in = in(PrayTeamViewAPI.rally(3, 4, new Location(null, 10, 70, -20), 0x00FF00, name));
        assertEquals(2, in.readUnsignedShort());
        assertEquals(3, in.readLong());
        assertEquals(4, in.readLong());
        assertTrue(in.readBoolean());
        assertEquals(10, in.readDouble());
        assertEquals(70, in.readDouble());
        assertEquals(-20, in.readDouble());
        assertEquals(0x00FF00, in.readInt());
        assertEquals("a".repeat(511), readUtf(in));
        assertEquals(0, in.available());

        // 지점 없음과 유한하지 않은 좌표는 둘 다 "지점 없음"으로 나간다
        for (Location point : new Location[]{null, new Location(null, Double.NaN, 70, 0)}) {
            in = in(PrayTeamViewAPI.rally(3, 5, point, 0, null));
            in.skipBytes(18);
            assertFalse(in.readBoolean());
            assertEquals(0, in.available());
        }

        in = in(PrayTeamViewAPI.rally(3, 6, new Location(null, 0, 0, 0), 0, null));
        in.skipBytes(18 + 1 + 24 + 4);
        assertEquals("", readUtf(in));
        assertEquals(0, in.available());
    }

    private static DataInputStream in(byte[] bytes) {
        return new DataInputStream(new ByteArrayInputStream(bytes));
    }

    private static String readUtf(DataInputStream in) throws IOException {
        return new String(in.readNBytes(readVarInt(in)), StandardCharsets.UTF_8);
    }

    private static int readVarInt(DataInputStream in) throws IOException {
        int value = 0;
        for (int shift = 0; ; shift += 7) {
            int next = in.readUnsignedByte();
            value |= (next & 0x7F) << shift;
            if ((next & 0x80) == 0) return value;
        }
    }
}
