package cn.panda.inventoryoptimizer.data;

import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.Mode;
import cn.panda.inventoryoptimizer.data.PlayerData.Snapshot;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

import static cn.panda.inventoryoptimizer.data.PlayerData.SLOT_COUNT;
import static cn.panda.inventoryoptimizer.data.PlayerData.validMaterial;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

public final class DataManager implements AutoCloseable {
    private final Path directory;
    private final Logger logger;
    private final Map<UUID, PlayerData> online = new HashMap<>();
    private final Map<UUID, Snapshot> pending = new ConcurrentHashMap<>();
    private final ExecutorService writer = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("InventoryOptimizer-save").factory());

    public DataManager(JavaPlugin plugin) {
        this(plugin.getDataFolder().toPath().resolve("playerdata"), plugin.getLogger());
    }

    DataManager(Path directory, Logger logger) {
        this.directory = directory;
        this.logger = logger;
    }

    public PlayerData get(UUID id) {
        return online.computeIfAbsent(id, this::load);
    }

    private PlayerData load(UUID id) {
        // 玩家快速重连时，退出前的数据可能仍在等待写入。
        Snapshot queued = pending.get(id);
        if (queued != null) return new PlayerData(queued);
        Path path = directory.resolve(id + ".yml");
        if (Files.notExists(path)) return new PlayerData(id);
        try {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.load(path.toFile());
            return new PlayerData(decode(id, yaml));
        } catch (IOException | InvalidConfigurationException | RuntimeException ex) {
            logger.log(Level.SEVERE, "无法读取玩家数据，已暂停该玩家的背包优化，修复文件后重新登录：" + path, ex);
            return PlayerData.unavailable(id);
        }
    }

    public void unload(UUID id) {
        PlayerData data = online.remove(id);
        if (data != null) stage(data);
        if (pending.containsKey(id)) writer.execute(() -> save(id));
    }

    private void stage(PlayerData data) {
        Snapshot snapshot = data.takeChanges();
        if (snapshot != null) pending.put(snapshot.id(), snapshot);
    }

    public void flush() {
        online.values().forEach(this::stage);
        if (!pending.isEmpty()) writer.execute(() -> pending.keySet().forEach(this::save));
    }

    @Override
    public void close() {
        flush();
        writer.close(); // 插件类加载器关闭前，等待已提交的写入完成。
        online.clear();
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
                Files.writeString(tmp, encode(snapshot));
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

    private static String encode(Snapshot snapshot) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("samples", snapshot.samples());
        yaml.set("learningComplete", snapshot.complete());
        yaml.set("automatic", snapshot.automatic());
        yaml.set("lockedSlots", List.copyOf(snapshot.locks()));
        yaml.set("mode", snapshot.mode().name());
        snapshot.pins().forEach((slot, type) -> yaml.set("pins." + type, slot));
        snapshot.usage().forEach((type, count) -> yaml.set("itemUsage." + type, count));
        snapshot.preferences().forEach((type, counts) -> {
            for (int i = 0; i < counts.length; i++) {
                if (counts[i] > 0) yaml.set("slotPreference." + type + "." + i, counts[i]);
            }
        });
        return yaml.saveToString();
    }

    private static Snapshot decode(UUID id, YamlConfiguration yaml) throws InvalidConfigurationException {
        if ((yaml.contains("lockedSlots") && !yaml.isList("lockedSlots"))
                || (yaml.contains("automatic") && !yaml.isBoolean("automatic"))
                || (yaml.contains("pins") && !yaml.isConfigurationSection("pins"))
                || (yaml.contains("mode") && !yaml.isString("mode"))
                || (yaml.contains("itemUsage") && !yaml.isConfigurationSection("itemUsage"))
                || (yaml.contains("slotPreference") && !yaml.isConfigurationSection("slotPreference"))) {
            throw new InvalidConfigurationException("玩家数据格式无效");
        }

        Map<String, Integer> usage = new HashMap<>();
        ConfigurationSection items = yaml.getConfigurationSection("itemUsage");
        if (items != null) {
            for (String type : items.getKeys(false)) {
                int count = items.getInt(type);
                if (validMaterial(type) && count > 0) usage.put(type, count);
            }
        }

        Map<String, int[]> preferences = new HashMap<>();
        ConfigurationSection slots = yaml.getConfigurationSection("slotPreference");
        if (slots != null) {
            for (String type : slots.getKeys(false)) {
                ConfigurationSection scores = slots.getConfigurationSection(type);
                if (!validMaterial(type) || scores == null) continue;
                for (int i = 0; i < SLOT_COUNT; i++) {
                    int count = scores.getInt(Integer.toString(i));
                    if (count > 0) preferences.computeIfAbsent(type, key -> new int[SLOT_COUNT])[i] = count;
                }
            }
        }

        Set<Integer> locks = new HashSet<>();
        // 锁定信息不完整时暂停整理，避免误动玩家指定的物品。
        for (Object entry : yaml.getList("lockedSlots", List.of())) {
            if (!(entry instanceof Integer slot) || slot < 0 || slot >= SLOT_COUNT) {
                throw new InvalidConfigurationException("锁定槽位无效");
            }
            locks.add(slot);
        }

        Mode mode;
        try {
            mode = Mode.valueOf(yaml.getString("mode", Mode.SMART.name()));
        } catch (IllegalArgumentException ex) {
            throw new InvalidConfigurationException("未知的整理模式", ex);
        }
        Map<Integer, String> pins = new HashMap<>();
        ConfigurationSection bindings = yaml.getConfigurationSection("pins");
        if (bindings != null) {
            for (String type : bindings.getKeys(false)) {
                int slot = bindings.getInt(type);
                if (!validMaterial(type) || !bindings.isInt(type) || slot < 0 || slot >= SLOT_COUNT
                        || pins.containsKey(slot)) {
                    throw new InvalidConfigurationException("物品绑定的槽位无效或重复");
                }
                pins.put(slot, type);
            }
        }
        // 旧版没有独立的学习进度，按原使用次数恢复。
        long oldTotal = usage.values().stream().mapToLong(Integer::longValue).sum();
        long samples = Math.max(0, yaml.getLong("samples", oldTotal));
        Boolean automatic = yaml.contains("automatic") ? yaml.getBoolean("automatic") : null;
        return new Snapshot(id, usage, preferences, samples, yaml.getBoolean("learningComplete"), automatic,
                locks, mode, pins);
    }
}
