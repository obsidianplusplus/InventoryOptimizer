package cn.panda.inventoryoptimizer.data;

import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.Mode;
import cn.panda.inventoryoptimizer.data.PlayerData.Snapshot;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

public final class DataManager implements AutoCloseable {
    // 主线程独占会话表。后台只完成本次登录的读取，不能按 UUID 回写其他会话。
    private record Session(PlayerData data, CompletableFuture<Snapshot> read) {}

    private final Path directory;
    private final Logger logger;
    private final int learningThreshold;
    private final Map<UUID, Session> online = new HashMap<>();
    private final Map<UUID, Snapshot> pending = new ConcurrentHashMap<>();
    private final ExecutorService io;

    public DataManager(JavaPlugin plugin, int learningThreshold) {
        this(plugin.getDataFolder().toPath().resolve("playerdata"), plugin.getLogger(), learningThreshold,
                Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("InventoryOptimizer-io").factory()));
    }

    DataManager(Path directory, Logger logger, int learningThreshold, ExecutorService io) {
        this.directory = directory;
        this.logger = logger;
        this.learningThreshold = learningThreshold;
        this.io = io;
    }

    public void join(UUID id) {
        if (online.containsKey(id) || io.isShutdown()) return;
        // 重连优先接管退出前的最新快照。其余读写共用单一线程，确保先写后读。
        Snapshot queued = pending.get(id);
        if (queued != null) {
            online.put(id, new Session(new PlayerData(queued, learningThreshold), null));
        } else {
            online.put(id, new Session(PlayerData.unavailable(id), CompletableFuture.supplyAsync(() -> load(id), io)));
        }
    }

    public boolean loading(UUID id) {
        Session session = online.get(id);
        return session != null && session.read() != null;
    }

    /** 只接管当前会话已完成的结果，绝不等待磁盘。尚未载入以及加载失败时均禁用整理和学习。 */
    public PlayerData get(UUID id) {
        Session session = online.get(id);
        if (session == null) return PlayerData.unavailable(id);
        if (session.read() == null || !session.read().isDone()) return session.data();
        Snapshot snapshot = session.read().getNow(null);
        PlayerData data = snapshot == null ? session.data() : new PlayerData(snapshot, learningThreshold);
        online.put(id, new Session(data, null));
        return data;
    }

    private Snapshot load(UUID id) {
        Path path = directory.resolve(id + ".yml");
        try (var reader = Files.newBufferedReader(path)) {
            return ProfileCodec.decode(id, reader);
        } catch (NoSuchFileException missing) {
            return new Snapshot(id, Map.of(), Map.of(), 0, false, null, Set.of(), Mode.SMART, Map.of());
        } catch (IOException | RuntimeException ex) {
            logger.log(Level.SEVERE, "无法读取玩家数据，已暂停该玩家的背包优化，修复文件后重新登录：" + path, ex);
            return null;
        }
    }

    public void unload(UUID id) {
        if (!online.containsKey(id)) return;
        stage(get(id));
        cancelRead(online.remove(id));
        if (pending.containsKey(id)) io.execute(() -> save(id));
    }

    private static void cancelRead(Session session) {
        if (session.read() != null) session.read().cancel(false);
    }

    private void stage(PlayerData data) {
        Snapshot snapshot = data.takeChanges();
        if (snapshot != null) pending.put(snapshot.id(), snapshot);
    }

    public void flush() {
        for (UUID id : online.keySet()) stage(get(id));
        if (!pending.isEmpty()) io.execute(() -> pending.keySet().forEach(this::save));
    }

    @Override
    public void close() {
        flush();
        online.values().forEach(DataManager::cancelRead);
        online.clear();
        io.close(); // 插件类加载器关闭前等待在途读写结束。没有依赖主线程的回调。
        if (!pending.isEmpty()) logger.severe("玩家数据未能写入磁盘：" + pending.keySet());
    }

    private void save(UUID id) {
        Snapshot snapshot = pending.get(id);
        if (snapshot == null) return;
        try {
            Files.createDirectories(directory);
            Path file = directory.resolve(id + ".yml");
            Path tmp = Files.createTempFile(directory, id.toString(), ".tmp");
            try {
                Files.writeString(tmp, ProfileCodec.encode(snapshot));
                try {
                    Files.move(tmp, file, ATOMIC_MOVE, REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ex) {
                    Files.move(tmp, file, REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
            // 保存期间可能已经提交更新的快照，只移除本次保存的版本。
            pending.remove(id, snapshot);
        } catch (IOException | RuntimeException ex) {
            // 即使玩家已退出也保留快照，下次 flush 时重试。
            logger.log(Level.SEVERE, "无法保存玩家数据：" + id, ex);
        }
    }
}
