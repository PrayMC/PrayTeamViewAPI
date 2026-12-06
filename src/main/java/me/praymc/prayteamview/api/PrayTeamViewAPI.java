package me.praymc.prayteamview.api;

import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import com.google.gson.JsonObject;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.Messenger;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * PrayTeamView 패브릭 모드의 서버측 프로토콜 구현. 서버에 하나만 떠서 여러 플러그인이 같이 쓴다 —
 * 모드는 sequence 가 이전보다 큰 패킷만 받으므로 플러그인마다 따로 세면 서로의 패킷이 버려진다.
 * 와이어 형식의 정본은 모드의 network 패키지(SnapshotPayload 등)다 — 여기 인코딩과 짝이 맞아야 한다.
 * 모든 메서드는 서버 메인 스레드에서 호출한다.
 */
public final class PrayTeamViewAPI extends JavaPlugin implements PluginMessageListener, Listener {

    /** location 이 null 이면 위치 없이, name 이 null 이면 이름 없이 보낸다. */
    public record Member(UUID uniqueId, int argb, Location location, String name) {
    }

    static final int PROTOCOL_VERSION = 1;
    static final int RALLY_PROTOCOL_VERSION = 2;
    static final int MAX_MEMBERS = 30; // 모드가 30명을 넘는 스냅샷을 거부한다
    static final int MAX_TEXT = 512;
    private static final int SNAPSHOT_TTL_TICKS = 60; // 모드의 snapshotTtlMillis 기본값(3초)

    private static final String HELLO = "prayteamview:hello";
    private static final String SNAPSHOT = "prayteamview:snapshot";
    private static final String RESET = "prayteamview:reset";
    private static final String RALLY_HELLO = "prayteamview:rally_hello";
    private static final String RALLY_STATE = "prayteamview:rally_state";

    private final Set<UUID> viewers = new HashSet<>();
    // 뷰어 → 보낸 플러그인 이름 → 그 플러그인의 마커. 스냅샷은 전체 교체라 합쳐서 한 번에 보내야 한다
    private final Map<UUID, Map<String, Source>> snapshots = new HashMap<>();
    private final Map<UUID, RallySession> rallies = new HashMap<>();
    private long sequence;

    public static PrayTeamViewAPI get() {
        return getPlugin(PrayTeamViewAPI.class);
    }

    @Override
    public void onEnable() {
        // Paper 는 클라이언트가 minecraft:register 로 등록하지 않은 채널로는 페이로드를 내보내지 않는다 — 모드 미설치 유저는 자동으로 걸러진다
        Messenger messenger = getServer().getMessenger();
        messenger.registerIncomingPluginChannel(this, HELLO, this);
        messenger.registerIncomingPluginChannel(this, RALLY_HELLO, this);
        messenger.registerOutgoingPluginChannel(this, SNAPSHOT);
        messenger.registerOutgoingPluginChannel(this, RESET);
        messenger.registerOutgoingPluginChannel(this, RALLY_STATE);
        getServer().getPluginManager().registerEvents(this, this);
    }

    public boolean hasTeamView(Player player) {
        return viewers.contains(player.getUniqueId());
    }

    public boolean hasRally(Player player) {
        return rallies.containsKey(player.getUniqueId());
    }

    /**
     * 뷰어에게 보이는 source 플러그인의 마커 전체를 교체한다. 다른 플러그인이 보낸 마커와 합쳐서 전송된다.
     * 3초간 다시 보내지 않으면 지워지므로 주기적으로(예: 20틱) 호출한다.
     */
    public void sendSnapshot(Plugin source, Player viewer, Collection<Member> members) {
        if (!hasTeamView(viewer)) return;
        snapshots.computeIfAbsent(viewer.getUniqueId(), ignored -> new LinkedHashMap<>())
                .put(source.getName(), new Source(List.copyOf(members), Bukkit.getCurrentTick()));
        flush(viewer);
    }

    /** 뷰어에게 보이는 source 플러그인의 마커를 지운다. 다른 플러그인의 마커는 남는다. */
    public void clearSnapshot(Plugin source, Player viewer) {
        Map<String, Source> sources = snapshots.get(viewer.getUniqueId());
        if (sources != null && sources.remove(source.getName()) != null) flush(viewer);
    }

    private void flush(Player viewer) {
        Map<String, Source> sources = snapshots.getOrDefault(viewer.getUniqueId(), new HashMap<>());
        // 보내기를 멈춘 플러그인의 마커가 다른 플러그인의 재전송에 실려 계속 살아남지 않게 한다
        sources.values().removeIf(source -> Bukkit.getCurrentTick() - source.tick > SNAPSHOT_TTL_TICKS);
        if (sources.isEmpty()) {
            snapshots.remove(viewer.getUniqueId());
            viewer.sendPluginMessage(this, RESET, reset(++sequence));
            return;
        }
        List<Member> visible = sources.values().stream()
                .flatMap(source -> source.members.stream())
                .filter(member -> !member.uniqueId().equals(viewer.getUniqueId())) // 모드는 본인을 걸러내지 않는다
                // 다른 월드 좌표는 그릴 수 없다 — 모드는 월드를 대조하지 않으므로 서버가 걸러야 한다
                .filter(member -> member.location() == null || viewer.getWorld().equals(member.location().getWorld()))
                .limit(MAX_MEMBERS)
                .toList();
        viewer.sendPluginMessage(this, SNAPSHOT, snapshot(++sequence, Bukkit.getCurrentTick(),
                viewer.getWorld().getKey().toString(), visible));
    }

    /**
     * 랠리 지점은 지우거나 월드가 바뀔 때까지 모드가 유지하므로 재전송이 필요 없다.
     * point 가 null·다른 월드·유한하지 않은 좌표면 지점을 지운다. name 이 null 이면 이름 없이 보낸다.
     * 모드가 지점을 하나만 표시하므로 여러 플러그인이 보내면 마지막 것이 남는다.
     */
    public void sendRally(Player player, Location point, int argb, String name) {
        RallySession session = rallies.get(player.getUniqueId());
        if (session == null) return;
        if (point != null && !player.getWorld().equals(point.getWorld())) point = null;
        player.sendPluginMessage(this, RALLY_STATE, rally(session.epoch, ++session.sequence, point, argb, name));
    }

    public void clearRally(Player player) {
        sendRally(player, null, 0, null);
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        ByteBuffer buffer = ByteBuffer.wrap(message);
        if (RALLY_HELLO.equals(channel)) {
            if (message.length == 10 && buffer.getShort() == RALLY_PROTOCOL_VERSION) rallyHello(player, buffer.getLong());
            return;
        }
        // 버전 unsigned short + capabilities int — capabilities 는 버전 1 에선 전부 예약이라 읽지 않는다
        if (!HELLO.equals(channel) || message.length != 6 || buffer.getShort() != PROTOCOL_VERSION) return;
        // 한 세션에 한 번만 응답한다 — 6바이트 hello 로 스냅샷 인코딩을 무한히 유발할 수 있다
        if (viewers.add(player.getUniqueId())) Bukkit.getPluginManager().callEvent(new TeamViewHelloEvent(player));
    }

    private void rallyHello(Player player, long epoch) {
        if (epoch <= 0) return;
        RallySession session = rallies.computeIfAbsent(player.getUniqueId(), ignored -> new RallySession());
        if (epoch <= session.epoch) return;
        session.epoch = epoch;
        session.sequence = 0;
        if (session.pending) return;
        session.pending = true;
        // 같은 틱의 hello 는 합치고 최신 상태를 한 번만 전송한다
        Bukkit.getScheduler().runTask(this, () -> {
            session.pending = false;
            if (rallies.get(player.getUniqueId()) == session && player.isOnline()) {
                Bukkit.getPluginManager().callEvent(new RallyHelloEvent(player));
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        viewers.remove(event.getPlayer().getUniqueId());
        snapshots.remove(event.getPlayer().getUniqueId());
        rallies.remove(event.getPlayer().getUniqueId());
    }

    // 월드를 넘어가면 이전 월드의 마커가 다음 스냅샷까지 남는다 — 즉시 지운다
    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        snapshots.remove(player.getUniqueId());
        if (hasTeamView(player)) player.sendPluginMessage(this, RESET, reset(++sequence));
        clearRally(player);
    }

    // onDisable() 시점에는 이미 비활성 상태라 플러그인 메시지를 보낼 수 없다
    @EventHandler
    public void onDisable(PluginDisableEvent event) {
        if (event.getPlugin() != this) return;
        for (UUID id : rallies.keySet()) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) clearRally(player);
        }
        rallies.clear();
    }

    static byte[] snapshot(long sequence, long serverTick, String worldKey, List<Member> members) {
        ByteArrayDataOutput out = ByteStreams.newDataOutput();
        out.writeShort(PROTOCOL_VERSION);
        out.writeLong(sequence);
        out.writeLong(serverTick);
        writeUtf(out, worldKey);
        writeVarInt(out, members.size());
        for (Member member : members) {
            Location location = member.location();
            String json = null;
            if (member.name() != null) {
                // 모드는 {"text": ...} 객체만 읽는다 — 평문 컴포넌트를 직렬화하면 "이름" 문자열이 되어 파싱에서 버려진다
                JsonObject displayName = new JsonObject();
                displayName.addProperty("text", member.name());
                json = displayName.toString();
                if (json.length() > MAX_TEXT) json = null; // 모드가 512자를 넘는 문자열에서 연결을 끊는다
            }
            out.writeLong(member.uniqueId().getMostSignificantBits());
            out.writeLong(member.uniqueId().getLeastSignificantBits());
            out.writeInt(member.argb());
            out.writeByte((location != null ? 1 : 0) | (json != null ? 2 : 0));
            if (location != null) {
                out.writeDouble(location.getX());
                out.writeDouble(location.getY());
                out.writeDouble(location.getZ());
            }
            if (json != null) writeUtf(out, json);
        }
        return out.toByteArray();
    }

    static byte[] reset(long sequence) {
        ByteArrayDataOutput out = ByteStreams.newDataOutput();
        out.writeShort(PROTOCOL_VERSION);
        out.writeLong(sequence);
        return out.toByteArray();
    }

    static byte[] rally(long epoch, long sequence, Location point, int argb, String name) {
        // 모드는 유한하지 않은 좌표를 받으면 디코딩 중에 예외를 던진다
        if (point != null && !(Double.isFinite(point.getX()) && Double.isFinite(point.getY())
                && Double.isFinite(point.getZ()))) point = null;
        if (name == null) name = "";
        ByteArrayDataOutput out = ByteStreams.newDataOutput();
        out.writeShort(RALLY_PROTOCOL_VERSION);
        out.writeLong(epoch);
        out.writeLong(sequence);
        out.writeBoolean(point != null);
        if (point != null) {
            if (name.length() > MAX_TEXT) {
                // UTF-16 서로게이트 쌍을 끊지 않고 모드의 문자열 길이 제한에 맞춘다
                name = name.substring(0, Character.isHighSurrogate(name.charAt(MAX_TEXT - 1)) ? MAX_TEXT - 1 : MAX_TEXT);
            }
            out.writeDouble(point.getX());
            out.writeDouble(point.getY());
            out.writeDouble(point.getZ());
            out.writeInt(argb);
            writeUtf(out, name);
        }
        return out.toByteArray();
    }

    // FriendlyByteBuf.writeUtf 와 같은 형식: UTF-8 바이트 길이 VarInt + 바이트
    private static void writeUtf(ByteArrayDataOutput out, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        writeVarInt(out, bytes.length);
        out.write(bytes);
    }

    private static void writeVarInt(ByteArrayDataOutput out, int value) {
        while ((value & ~0x7F) != 0) {
            out.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.writeByte(value);
    }

    private record Source(List<Member> members, int tick) {
    }

    private static final class RallySession {
        private long epoch;
        private long sequence;
        private boolean pending;
    }
}
